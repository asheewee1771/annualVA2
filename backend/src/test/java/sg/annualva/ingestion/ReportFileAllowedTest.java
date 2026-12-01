package sg.annualva.ingestion;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import sg.annualva.boundary.FileStore;
import sg.annualva.harness.ApiClient;
import sg.annualva.harness.Samples;
import tools.jackson.databind.JsonNode;

/**
 * Ticket 70 (ADR 0062 items 2, 3 and 6): every report file the API returns says what its caller may do to it now,
 * {@code allowed: { replace, delete, download, confirm, useAsEvidence }}, and the file a proposal names as replaced says
 * whether it can be downloaded. Each key is pinned against its command, as {@code SupersededByLiveRescanTest} pins
 * {@code supersededByLiveRescan}: where the key is false the command is refused with its code, and where it is true the
 * command succeeds. The default clock is 09:00 on Monday 2 August 2027 in Singapore.
 */
class ReportFileAllowedTest extends DisposalSeam1 {

    private static final List<String> KEYS = List.of("replace", "delete", "download", "confirm", "useAsEvidence");
    private static final List<String> WRITE_KEYS = List.of("replace", "delete", "confirm");
    private static final String ALPHA = "CVE-2027-0001";
    private static final String BRAVO = "CVE-2027-0002";
    private static final String CHARLIE = "CVE-2027-0003";
    private static final String DELTA = "CVE-2027-0004";

    /** The Allowed Actions a file was answered with, every key present. */
    private static JsonNode fileAllowedOf(JsonNode file) {
        JsonNode allowed = file.get("allowed");
        assertThat(allowed).as("a report file answers allowed").isNotNull();
        assertThat(allowed.propertyNames()).as("every key is always present").containsExactlyInAnyOrderElementsOf(KEYS);
        return allowed;
    }

    /** Whether this person may take the action on the file now, as the file's own read and the list both answer. */
    private static boolean may(ApiClient client, String submissionId, String fileId, String key) {
        JsonNode one = fileAllowedOf(status(client, submissionId, fileId));
        assertThat(fileAllowedOf(listed(client, submissionId, fileId))).as("the list says the same").isEqualTo(one);
        return one.get(key).asBoolean();
    }

    /** The file as the VA Submission's list gives it to this person. */
    private static JsonNode listed(ApiClient client, String submissionId, String fileId) {
        for (JsonNode file : ApiClient.json(client.get(filesOf(submissionId)))) {
            if (file.get("id").asString().equals(fileId)) {
                return file;
            }
        }
        throw new AssertionError("not listed: " + fileId);
    }

    /** The status a download of the file's content answers this person with. */
    private static int downloadOf(ApiClient client, String submissionId, String fileId) {
        return client.download(fileAt(submissionId, fileId) + "/content").status();
    }

    /** The file the Finding's current proposal names as replaced, with its one key present. */
    private static JsonNode replacedFile(ApiClient client, String submissionId, String identifier) {
        return withDownloadKey(finding(client, submissionId, identifier).get("currentProposal").get("replacedFile"));
    }

    /** The file the queued Finding's current proposal names as replaced, as the rework queue gives it. */
    private static JsonNode queuedReplacedFile(ApiClient client, String submissionId, String identifier) {
        var response = client.get(SUBMISSIONS + "/" + submissionId + "/rework-queue");
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        for (JsonNode item : ApiClient.json(response).get("items")) {
            JsonNode finding = item.get("finding");
            if (finding.get("identifier").asString().equals(identifier)) {
                return withDownloadKey(finding.get("currentProposal").get("replacedFile"));
            }
        }
        throw new AssertionError("not queued: " + identifier);
    }

    private static JsonNode withDownloadKey(JsonNode replacedFile) {
        assertThat(replacedFile.get("allowed").propertyNames()).as("a replaced file answers download")
                .containsExactly("download");
        return replacedFile;
    }

    /** A Dependency-Check report made when the others here were, that reads into alpha only. */
    private static byte[] alphaOnly() {
        return jsonReportOf("{\"name\":\"throwaway-project\",\"reportDate\":\"" + SCANNED + "\"}",
                dependency(PKG_A, "/srv/alpha.js", ALPHA, "9.8"));
    }

    @Test
    void replaceIsAllowedForAParsedFileThatIsNotReplacedAndHasNoRescanOnItsWay() {
        Draft draft = draft();
        ApiClient smo = draft.smo();
        String sub = draft.submissionId();
        JsonNode sent = uploaded(smo, sub, DEPENDENCY_CHECK, "first.json", firstScan());
        String first = sent.get("id").asString();

        assertThat(fileAllowedOf(sent).get("replace").asBoolean()).as("the upload's answer: not read yet").isFalse();
        assertConflict(replace(smo, sub, first, "early.json", rescan()), "file-not-replaceable");
        pass();
        pass();
        assertThat(may(smo, sub, first, "replace")).as("its Findings were read").isTrue();

        JsonNode page = replaced(draft, first, "page.html", Samples.html());
        assertThat(fileAllowedOf(page).get("replace").asBoolean()).as("the rescan's own answer").isFalse();
        assertThat(may(smo, sub, first, "replace")).as("a rescan is on its way").isFalse();
        List<String> quarantined = new ArrayList<>();
        fileStore.beforeNextQuarantine(() -> quarantined.add("second.json"));
        assertConflict(replace(smo, sub, first, "second.json", rescan()), "replace-in-progress");
        assertThat(quarantined).as("refused by the rule the key reads, before its bytes are quarantined").isEmpty();
        assertConflict(replace(smo, sub, first, "empty.json", new byte[0]), "replace-in-progress");
        fileStore.beforeNextQuarantine(() -> { });
        pass();
        pass();
        assertThat(status(smo, sub, page.get("id").asString()).get("status").asString()).startsWith("REJECTED");
        assertThat(may(smo, sub, first, "replace")).as("the rescan was rejected").isTrue();

        String inFlight = replaced(draft, first, "rescan.json", rescan()).get("id").asString();
        assertThat(may(smo, sub, first, "replace")).as("another rescan is on its way").isFalse();
        assertThat(may(smo, sub, inFlight, "delete")).as("a file still being checked can be deleted").isTrue();
        DeleteSeam1.fileDeleted(smo, sub, inFlight);
        assertThat(may(smo, sub, first, "replace")).as("the rescan was deleted").isTrue();

        String rescan = replacedAndSettled(draft, first, "rescan-2.json", rescan()).get("id").asString();
        assertThat(may(smo, sub, first, "replace")).as("a rescan replaced it").isFalse();
        assertConflict(replace(smo, sub, first, "again.json", rescan()), "file-not-replaceable");
        assertThat(may(smo, sub, rescan, "replace")).as("the rescan is the file to replace now").isTrue();
    }

    /**
     * The replace reads "no rescan on its way" before it quarantines the bytes, and the one-active-rescan index still
     * settles two requests that both passed that check: the loser gets the same refusal and keeps nothing.
     */
    @Test
    void twoRescansOfOneFileThatRaceAreSettledByTheIndexWithTheSameRefusal() {
        Draft draft = draft();
        ApiClient smo = draft.smo();
        String sub = draft.submissionId();
        String first = firstScanOf(draft);
        // After the losing replace's first checks and before the transaction that keeps it, the winner is kept.
        fileStore.beforeNextQuarantine(() -> replaced(draft, first, "winner.json", rescan()));

        assertConflict(replace(smo, sub, first, "loser.json", rescan()), "replace-in-progress");

        assertThat(ApiClient.json(smo.get(filesOf(sub)))).as("the file and the one rescan").hasSize(2);
        assertThat(may(smo, sub, first, "replace")).isFalse();
        assertThat(fileStore.count(FileStore.Zone.QUARANTINE)).as("the loser's bytes are discarded; the winner's wait")
                .isEqualTo(1);
        List<String> refusals = new ArrayList<>();
        entries("FILE_UPLOADED", draft.systemId()).forEach(entry -> {
            if (entry.get("outcome").asString().equals("REFUSED")) {
                refusals.add(entry.get("detail").get("reason").asString());
            }
        });
        assertThat(refusals).as("the loser's refusal is audited as the early check's is")
                .containsExactly("replace-in-progress");
    }

    @Test
    void deleteIsAllowedForAReportFileThatNoLiveRescanSupersedes() {
        Draft draft = draft();
        ApiClient smo = draft.smo();
        String sub = draft.submissionId();
        String first = firstScanOf(draft);
        String evidence = settledEvidence(draft, DEPENDENCY_CHECK, "memo.pdf", Samples.pdf()).get("id").asString();

        assertThat(may(smo, sub, evidence, "delete")).as("supporting evidence is kept").isFalse();
        assertConflict(DeleteSeam1.deleteFile(smo, sub, evidence), "file-not-deletable");
        assertThat(may(smo, sub, first, "delete")).isTrue();

        String rescan = replacedAndSettled(draft, first, "rescan.json", rescan()).get("id").asString();

        assertThat(may(smo, sub, first, "delete")).as("a live rescan supersedes it").isFalse();
        assertConflict(DeleteSeam1.deleteFile(smo, sub, first), "file-not-deletable");
        assertThat(may(smo, sub, rescan, "delete")).isTrue();
        DeleteSeam1.fileDeleted(smo, sub, rescan);
        assertThat(may(smo, sub, first, "delete")).as("its rescan was deleted").isTrue();
        DeleteSeam1.fileDeleted(smo, sub, first);
    }

    @Test
    void downloadIsAllowedOnceAFileHasPassedEveryCheckForEveryoneWhoMaySeeIt() {
        Draft draft = draft();
        ApiClient smo = draft.smo();
        String sub = draft.submissionId();
        JsonNode sent = uploaded(smo, sub, DEPENDENCY_CHECK, "first.json", firstScan());
        String first = sent.get("id").asString();

        assertThat(fileAllowedOf(sent).get("download").asBoolean()).as("the upload's answer: not checked yet").isFalse();
        assertThat(may(smo, sub, first, "download")).isFalse();
        assertThat(downloadOf(smo, sub, first)).isEqualTo(404);
        pass();
        pass();
        String rejected = settled(draft, DEPENDENCY_CHECK, "page.html", Samples.html()).get("id").asString();

        assertThat(may(smo, sub, rejected, "download")).as("a rejected file is never served").isFalse();
        assertThat(downloadOf(smo, sub, rejected)).isEqualTo(404);
        for (ApiClient reader : List.of(smo, signedInAs(CM), vaPoc())) {
            assertThat(may(reader, sub, first, "download")).isTrue();
            assertThat(downloadOf(reader, sub, first)).isEqualTo(200);
        }
    }

    /** The drift the ticket fixes: Download was offered on a replaced file whose content was disposed of (410). */
    @Test
    void downloadIsNotAllowedOnceAReplacedFilesContentIsDisposedOf() {
        Draft draft = draft();
        ApiClient smo = draft.smo();
        String sub = draft.submissionId();
        String first = parsedDc(draft, "first.json", twoFindings(SCANNED));
        String rescan = replacedAndSettled(draft, first, "rescan.json", alphaOnly()).get("id").asString();
        enteredByHandAndNotApplicable(draft);
        proposeEvery(draft);
        submitted(smo, sub);
        ApiClient cm = signedInAs(CM);
        confirmEverything(cm, sub);
        passed(cm, sub);
        endorsed(vaPoc(), sub);

        assertThat(may(smo, sub, first, "download")).as("replaced, its content still held").isTrue();
        assertThat(replacedFile(cm, sub, BRAVO).get("id").asString()).isEqualTo(first);
        assertThat(replacedFile(cm, sub, BRAVO).get("allowed").get("download").asBoolean()).isTrue();
        assertThat(downloadOf(cm, sub, first)).isEqualTo(200);

        retention();
        String listId = listIn(vaPoc(), "DRAFT").get("id").asString();
        approved(vaPoc(), listId);
        retention();

        assertThat(status(smo, sub, first).get("contentDisposedAt").isNull()).as("its content was disposed of").isFalse();
        for (ApiClient reader : List.of(smo, cm, vaPoc())) {
            assertThat(may(reader, sub, first, "download")).isFalse();
            assertThat(replacedFile(reader, sub, BRAVO).get("allowed").get("download").asBoolean()).isFalse();
            assertThat(downloadOf(reader, sub, first)).isEqualTo(410);
        }
        assertThat(may(smo, sub, rescan, "download")).as("the rescan's content is kept").isTrue();
        assertThat(downloadOf(smo, sub, rescan)).isEqualTo(200);
    }

    @Test
    void confirmIsAllowedForAParsedFileThatNoRescanHasReplaced() {
        Draft draft = draft();
        ApiClient smo = draft.smo();
        String sub = draft.submissionId();
        String first = firstScanOf(draft);
        String evidence = settledEvidence(draft, DEPENDENCY_CHECK, "memo.pdf", Samples.pdf()).get("id").asString();

        assertThat(may(smo, sub, evidence, "confirm")).as("supporting evidence names no scan").isFalse();
        assertNotFound(confirm(smo, sub, evidence, confirmation("2027-07-20", "app.example")));
        assertThat(may(smo, sub, first, "confirm")).isTrue();
        confirmed(smo, sub, first, "2027-07-20", "app.example");

        String rescan = replacedAndSettled(draft, first, "rescan.json", rescan()).get("id").asString();

        assertThat(may(smo, sub, first, "confirm")).as("a rescan replaced it").isFalse();
        assertConflict(confirm(smo, sub, first, confirmation("2027-07-21", "app.example")), "file-superseded");
        assertThat(may(smo, sub, rescan, "confirm")).isTrue();
        confirmed(smo, sub, rescan, "2027-07-21", "app.example");
    }

    @Test
    void useAsEvidenceIsAllowedToTheSmoTechLeadForSupportingEvidenceThatPassedEveryCheck() {
        Draft draft = draft();
        ApiClient smo = draft.smo();
        String sub = draft.submissionId();
        String report = firstScanOf(draft);
        String alpha = findingId(draft, ALPHA);
        String rejected = settledEvidence(draft, BURP_SUITE, "fake.pdf", Samples.png()).get("id").asString();

        for (String file : List.of(report, rejected)) {
            assertThat(may(smo, sub, file, "useAsEvidence")).isFalse();
            assertInvalidField(propose(smo, alpha, riskAcceptedWithMemo("r", "n", "r", file)), "approvalMemoFileId");
            assertInvalidField(ExemptionSeam1.request(smo, draft.systemId(),
                    ExemptionSeam1.exemption(ExemptionSeam1.PRIOR_VA, "2027-07-15", "See file.", file)), "evidenceFileId");
        }
        String memo = uploadedEvidence(smo, sub, BURP_SUITE, "memo.pdf", Samples.pdf()).get("id").asString();
        assertThat(may(smo, sub, memo, "useAsEvidence")).as("still being checked").isFalse();
        assertInvalidField(propose(smo, alpha, riskAcceptedWithMemo("r", "n", "r", memo)), "approvalMemoFileId");
        pass();
        pass();

        assertThat(may(smo, sub, memo, "useAsEvidence")).isTrue();
        proposed(smo, alpha, riskAcceptedWithMemo("r", "n", "r", memo));
        ApiClient cm = signedInAs(CM);
        assertThat(may(cm, sub, memo, "useAsEvidence")).as("only the SMO/Tech Lead names evidence").isFalse();
        assertThat(ExemptionSeam1.request(cm, draft.systemId(),
                ExemptionSeam1.exemption(ExemptionSeam1.PRIOR_VA, "2027-07-15", "See file.", memo)).status()).isEqualTo(403);

        // The key is the file's and the caller's; whether the proposal or the request that names the file may be made is
        // that action's own: In Review a proposal is refused by the VA Submission's edit, an Exemption request is not.
        // The state is set directly: this Draft is not ready to submit, and only its state matters here.
        arrange.submissionState(sub, "IN_REVIEW");
        assertThat(may(smo, sub, memo, "useAsEvidence")).isTrue();
        assertConflict(propose(smo, alpha, riskAcceptedWithMemo("r", "n", "r", memo)), "invalid-transition");
        assertThat(ExemptionSeam1.requested(smo, draft.systemId(),
                ExemptionSeam1.exemption(ExemptionSeam1.PRIOR_VA, "2027-07-15", "See file.", memo))
                .get("evidenceFileId").asString()).isEqualTo(memo);
    }

    /** ADR 0062 item 3: a file includes its VA Submission's answer, so In Review nothing of it can be changed. */
    @Test
    void aFileOfAVaSubmissionInReviewHasEveryWriteKeyFalseUntilItIsReturnedForRework() {
        Draft draft = readyDraft();
        ApiClient smo = draft.smo();
        String sub = draft.submissionId();
        String file = ApiClient.json(smo.get(filesOf(sub))).get(0).get("id").asString();
        for (String key : WRITE_KEYS) {
            assertThat(may(smo, sub, file, key)).as(key + " in Draft").isTrue();
        }

        submitted(smo, sub);

        ApiClient cm = signedInAs(CM);
        for (ApiClient reader : List.of(smo, cm, vaPoc())) {
            for (String key : WRITE_KEYS) {
                assertThat(may(reader, sub, file, key)).as(key + " In Review").isFalse();
            }
            assertThat(may(reader, sub, file, "download")).isTrue();
        }
        assertConflict(replace(smo, sub, file, "rescan.json", rescan()), "invalid-transition");
        assertConflict(DeleteSeam1.deleteFile(smo, sub, file), "invalid-transition");
        assertConflict(confirm(smo, sub, file, confirmation("2027-07-20", "app.example")), "invalid-transition");
        assertThat(downloadOf(smo, sub, file)).isEqualTo(200);
        assertThat(replace(cm, sub, file, "rescan.json", rescan()).status()).as("the Cyber Manager's replace")
                .isEqualTo(403);
        assertThat(DeleteSeam1.deleteFile(cm, sub, file).status()).as("the Cyber Manager's delete").isEqualTo(403);
        assertThat(confirm(cm, sub, file, confirmation("2027-07-20", "app.example")).status())
                .as("the Cyber Manager's confirmation").isEqualTo(403);

        reviewed(cm, sub, findingIds(cm, sub).get(0), DISPUTED, "Show the upgrade.");
        returned(cm, sub, "One item needs another look.");

        for (String key : WRITE_KEYS) {
            assertThat(may(smo, sub, file, key)).as(key + " once Returned for Rework").isTrue();
            assertThat(may(cm, sub, file, key)).as(key + " for the Cyber Manager").isFalse();
        }
        confirmed(smo, sub, file, "2027-07-20", "app.example");
    }

    /** The rework queue asks the rule through a read of its own, so its answer is pinned too. */
    @Test
    void theReworkQueueSaysWhetherAProposalsReplacedFileCanBeDownloaded() {
        Draft draft = draft();
        ApiClient smo = draft.smo();
        String sub = draft.submissionId();
        String first = parsedDc(draft, "first.json", twoFindings(SCANNED));
        String rescan = replacedAndSettled(draft, first, "rescan.json", alphaOnly()).get("id").asString();
        String bravo = findingId(draft, BRAVO);
        enteredByHandAndNotApplicable(draft);
        proposeEvery(draft);
        submitted(smo, sub);
        ApiClient cm = signedInAs(CM);
        reviewed(cm, sub, bravo, DISPUTED, "Show that it is gone.");
        returned(cm, sub, "One item needs another look.");

        JsonNode queued = queuedReplacedFile(smo, sub, BRAVO);
        assertThat(queued.get("id").asString()).as("the rescan no longer reported it").isEqualTo(first);
        assertThat(queued.get("allowed").get("download").asBoolean()).as("the replaced file is kept").isTrue();

        DeleteSeam1.fileDeleted(smo, sub, rescan);
        DeleteSeam1.fileDeleted(smo, sub, first);

        assertThat(queuedReplacedFile(smo, sub, BRAVO).get("allowed").get("download").asBoolean())
                .as("the replaced file was deleted since").isFalse();
        assertThat(downloadOf(smo, sub, first)).isEqualTo(404);
    }

    @Test
    void aProposalsReplacedFileIsAllowedForDownloadOnlyWhileItIsThere() {
        Draft draft = draft();
        ApiClient smo = draft.smo();
        String sub = draft.submissionId();
        String first = firstScanOf(draft);
        String rescan = replacedAndSettled(draft, first, "rescan.json", rescan()).get("id").asString();
        String delta = findingId(draft, DELTA);
        proposed(smo, delta, falsePositive("Not reachable in this System."));

        JsonNode byRescan = replacedFile(smo, sub, CHARLIE);
        assertThat(byRescan.get("id").asString()).as("the rescan no longer reported it").isEqualTo(first);
        assertThat(byRescan.get("allowed").get("download").asBoolean()).as("the replaced file is kept").isTrue();
        assertThat(downloadOf(smo, sub, first)).isEqualTo(200);

        DeleteSeam1.fileDeleted(smo, sub, rescan);

        JsonNode byDeletion = replacedFile(smo, sub, DELTA);
        assertThat(byDeletion.get("id").asString()).as("the deleted file last reported it").isEqualTo(rescan);
        assertThat(byDeletion.get("allowed").get("download").asBoolean()).as("a deleted file is not served").isFalse();
        assertThat(downloadOf(smo, sub, rescan)).isEqualTo(404);
        JsonNode history = ApiClient.json(smo.get(proposalsOf(delta)));
        assertThat(withDownloadKey(history.get(0).get("replacedFile")).get("allowed").get("download").asBoolean())
                .as("the history says the same").isFalse();
        assertThat(history.get(1).get("replacedFile").isNull()).as("the SMO/Tech Lead's own names none").isTrue();
        assertThat(replacedFile(smo, sub, CHARLIE).get("allowed").get("download").asBoolean()).isTrue();

        DeleteSeam1.fileDeleted(smo, sub, first);

        assertThat(replacedFile(smo, sub, CHARLIE).get("allowed").get("download").asBoolean())
                .as("the replaced file was deleted since").isFalse();
        assertThat(downloadOf(smo, sub, first)).isEqualTo(404);
    }
}
