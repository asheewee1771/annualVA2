package sg.annualva.ingestion;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import sg.annualva.harness.ApiClient;
import sg.annualva.harness.Samples;
import tools.jackson.databind.JsonNode;

/**
 * Ticket 72 (ADR 0062 items 2, 3, 5 and 6): every Scan Report the API returns says what its caller may do to it now,
 * {@code allowed: { changeMode, uploadReportFiles, enterFindings, reviewJustification }}, and the modes it may be set to,
 * {@code allowedModes}. Each key is pinned against its command, as {@code FindingAllowedTest} pins a Finding's: where the
 * key is false the command is refused with its code, and where it is true the command is accepted.
 */
class ScanReportAllowedTest extends ReviewSeam1 {

    private static final List<String> KEYS =
            List.of("changeMode", "uploadReportFiles", "enterFindings", "reviewJustification");
    private static final List<String> EVERY_MODE = List.of(UPLOAD, NOT_APPLICABLE, MANUAL);
    private static final List<String> WITHOUT_NOT_APPLICABLE = List.of(UPLOAD, MANUAL);
    private static final String BY_HAND = "The tool exports PDF only.";

    /** The Allowed Actions a Scan Report was answered with, every key present. */
    private static JsonNode keysOf(JsonNode report) {
        JsonNode allowed = report.get("allowed");
        assertThat(allowed).as("a Scan Report answers allowed").isNotNull();
        assertThat(allowed.propertyNames()).as("every key is always present").containsExactlyInAnyOrderElementsOf(KEYS);
        return allowed;
    }

    /** Whether this person may take the action on the Scan Report now, as the list answers it. */
    private static boolean may(ApiClient client, String submissionId, String reportType, String key) {
        return keysOf(report(client, submissionId, reportType)).get(key).asBoolean();
    }

    private static List<String> modesOf(JsonNode report) {
        List<String> modes = new ArrayList<>();
        report.get("allowedModes").forEach(mode -> modes.add(mode.asString()));
        return modes;
    }

    private static String entry(String identifier) {
        return manualFinding(SECURE_CONFIGURATION, "Entered by hand " + identifier, identifier, "rule-" + identifier,
                "HIGH");
    }

    @Test
    void everyScanReportAnswersTheFourKeysAndItsAllowedModesToEveryReader() {
        Draft draft = draft();
        String sub = draft.submissionId();

        for (ApiClient reader : List.of(draft.smo(), signedInAs(CM), vaPoc())) {
            for (JsonNode report : reports(reader, sub)) {
                keysOf(report);
                boolean secureConfiguration = report.get("reportType").asString().equals(SECURE_CONFIGURATION);
                assertThat(modesOf(report)).as("allowedModes of " + report.get("reportType").asString())
                        .isEqualTo(secureConfiguration ? WITHOUT_NOT_APPLICABLE : EVERY_MODE);
            }
        }
        JsonNode owner = report(draft.smo(), sub, DEPENDENCY_CHECK).get("allowed");
        assertThat(owner.get("changeMode").asBoolean()).isTrue();
        assertThat(owner.get("uploadReportFiles").asBoolean()).as("uploaded until its mode is set").isTrue();
        assertThat(owner.get("enterFindings").asBoolean()).isFalse();
        assertThat(owner.get("reviewJustification").asBoolean()).isFalse();
        for (ApiClient other : List.of(signedInAs(CM), vaPoc())) {
            for (String type : List.of(DEPENDENCY_CHECK, SECURE_CONFIGURATION, BURP_SUITE)) {
                for (String key : KEYS) {
                    assertThat(may(other, sub, type, key)).as(type + " " + key + " for one who does not prepare").isFalse();
                }
            }
        }
    }

    @Test
    void changeModeIsFalseWhileTheScanReportHoldsAReportFileAndTheModeCommandIsRefused() {
        Draft draft = draft();
        ApiClient smo = draft.smo();
        String sub = draft.submissionId();
        assertThat(may(smo, sub, DEPENDENCY_CHECK, "changeMode")).as("nothing held").isTrue();

        String file = parsedDc(draft, "dc.json", dcReportAt(SCANNED));

        assertThat(may(smo, sub, DEPENDENCY_CHECK, "changeMode")).as("holds a parsed file and its Findings").isFalse();
        assertConflict(setMode(smo, sub, DEPENDENCY_CHECK, mode(NOT_APPLICABLE, "Not a Java system.")),
                "report-not-empty");
        assertConflict(setMode(smo, sub, DEPENDENCY_CHECK, mode(MANUAL, BY_HAND)), "report-not-empty");
        assertThat(may(smo, sub, SECURE_CONFIGURATION, "changeMode")).as("another Scan Report holds nothing").isTrue();
        JsonNode same = modeSet(smo, sub, DEPENDENCY_CHECK, mode(UPLOAD, null));
        assertThat(keysOf(same).get("changeMode").asBoolean()).as("the mode it already has is accepted").isFalse();
        assertThat(keysOf(same)).as("the write answers what the list answers").isEqualTo(keysOf(report(smo, sub,
                DEPENDENCY_CHECK)));

        DeleteSeam1.fileDeleted(smo, sub, file);

        assertThat(may(smo, sub, DEPENDENCY_CHECK, "changeMode")).as("the file and its Findings went").isTrue();
        JsonNode changed = modeSet(smo, sub, DEPENDENCY_CHECK, mode(NOT_APPLICABLE, "Not a Java system."));
        assertThat(keysOf(changed).get("changeMode").asBoolean()).isTrue();
        assertThat(keysOf(changed)).isEqualTo(keysOf(report(smo, sub, DEPENDENCY_CHECK)));
    }

    @Test
    void aFileOnItsWayCountsButARejectedFileAndSupportingEvidenceDoNot() {
        Draft draft = draft();
        ApiClient smo = draft.smo();
        String sub = draft.submissionId();

        uploadedEvidence(smo, sub, BURP_SUITE, "memo.pdf", Samples.pdf());
        assertThat(may(smo, sub, BURP_SUITE, "changeMode")).as("supporting evidence is no report").isTrue();

        String scanning = uploaded(smo, sub, BURP_SUITE, "burp.xml", Samples.burpSample()).get("id").asString();
        assertThat(may(smo, sub, BURP_SUITE, "changeMode")).as("a file on its way").isFalse();
        assertConflict(setMode(smo, sub, BURP_SUITE, mode(NOT_APPLICABLE, "No web front end.")), "report-not-empty");

        arrange.rejectFile(scanning);
        assertThat(may(smo, sub, BURP_SUITE, "changeMode")).as("a rejected file is left behind by no change").isTrue();
        assertThat(modeSet(smo, sub, BURP_SUITE, mode(NOT_APPLICABLE, "No web front end.")).get("mode").asString())
                .isEqualTo(NOT_APPLICABLE);
    }

    @Test
    void changeModeIsFalseWhileTheScanReportHoldsAFindingEnteredByHand() {
        Draft draft = manualDraft();
        ApiClient smo = draft.smo();
        String sub = draft.submissionId();
        assertThat(may(smo, sub, DEPENDENCY_CHECK, "changeMode")).isTrue();

        String id = entered(smo, sub, manualFinding(DEPENDENCY_CHECK, "Entered", "CVE-2027-2001", "pkg", "HIGH"))
                .get("id").asString();

        assertThat(may(smo, sub, DEPENDENCY_CHECK, "changeMode")).isFalse();
        assertConflict(setMode(smo, sub, DEPENDENCY_CHECK, mode(UPLOAD, null)), "report-not-empty");
        JsonNode rewritten = modeSet(smo, sub, DEPENDENCY_CHECK, mode(MANUAL, "Exports PDF only, as of now."));
        assertThat(keysOf(rewritten)).as("a justification rewritten, the mode as it was")
                .isEqualTo(keysOf(report(smo, sub, DEPENDENCY_CHECK)));

        DeleteSeam1.findingDeleted(smo, id);

        assertThat(may(smo, sub, DEPENDENCY_CHECK, "changeMode")).isTrue();
        assertThat(modeSet(smo, sub, DEPENDENCY_CHECK, mode(UPLOAD, null)).get("mode").asString()).isEqualTo(UPLOAD);
    }

    @Test
    void everyKeyThatChangesTheVaSubmissionFollowsItsState() {
        Draft draft = manualDraft();
        ApiClient smo = draft.smo();
        String sub = draft.submissionId();

        arrange.submissionState(sub, "IN_REVIEW");
        for (String key : List.of("changeMode", "uploadReportFiles", "enterFindings")) {
            assertThat(may(smo, sub, DEPENDENCY_CHECK, key)).as(key + " in review").isFalse();
            assertThat(may(smo, sub, SECURE_CONFIGURATION, key)).as(key + " in review").isFalse();
        }
        assertConflict(setMode(smo, sub, SECURE_CONFIGURATION, mode(MANUAL, BY_HAND)), "invalid-transition");
        assertConflict(upload(smo, sub, SECURE_CONFIGURATION, MACHINE_READABLE, "burp.xml", Samples.burpSample()),
                "invalid-transition");
        assertConflict(enter(smo, sub, manualFinding(DEPENDENCY_CHECK, "Late", "CVE-2027-2002", "pkg", "LOW")),
                "invalid-transition");

        arrange.submissionState(sub, "RETURNED_FOR_REWORK");
        assertThat(may(smo, sub, DEPENDENCY_CHECK, "changeMode")).isTrue();
        assertThat(may(smo, sub, SECURE_CONFIGURATION, "uploadReportFiles")).isTrue();
        assertThat(may(smo, sub, DEPENDENCY_CHECK, "enterFindings")).isTrue();
        modeSet(smo, sub, SECURE_CONFIGURATION, mode(MANUAL, BY_HAND));
        entered(smo, sub, manualFinding(DEPENDENCY_CHECK, "Back", "CVE-2027-2003", "pkg", "LOW"));
    }

    @Test
    void onlyTheSmoOfTheSystemPreparesTheScanReports() {
        Draft draft = manualDraft();
        String sub = draft.submissionId();

        for (ApiClient other : List.of(signedInAs(CM), vaPoc())) {
            assertThat(setMode(other, sub, DEPENDENCY_CHECK, mode(MANUAL, BY_HAND)).status()).isEqualTo(403);
            assertThat(upload(other, sub, DEPENDENCY_CHECK, MACHINE_READABLE, "dc.json", dcReportAt(SCANNED)).status())
                    .isEqualTo(403);
            assertThat(enter(other, sub, manualFinding(DEPENDENCY_CHECK, "Not mine", "CVE-2027-2004", "pkg", "LOW"))
                    .status()).isEqualTo(403);
        }
        assertNotFound(signedInAs(SMO_B).get(reportsOf(sub)));
        assertNotFound(setMode(signedInAs(SMO_B), sub, DEPENDENCY_CHECK, mode(MANUAL, BY_HAND)));
    }

    @Test
    void secureConfigurationOffersNoNotApplicableAndChoosingItIsRefused() {
        Draft draft = draft();
        ApiClient smo = draft.smo();
        String sub = draft.submissionId();

        assertThat(modesOf(report(smo, sub, SECURE_CONFIGURATION))).doesNotContain(NOT_APPLICABLE)
                .containsExactly(UPLOAD, MANUAL);
        var refused = setMode(smo, sub, SECURE_CONFIGURATION, mode(NOT_APPLICABLE, "We have no servers."));
        assertInvalidField(refused, "mode");
        assertThat(report(smo, sub, SECURE_CONFIGURATION).get("mode").asString()).isEqualTo(UPLOAD);

        for (String type : List.of(DEPENDENCY_CHECK, BURP_SUITE)) {
            assertThat(modesOf(report(smo, sub, type))).as(type).containsExactly(UPLOAD, NOT_APPLICABLE, MANUAL);
            assertThat(modeSet(smo, sub, type, mode(NOT_APPLICABLE, "Does not apply.")).get("mode").asString())
                    .isEqualTo(NOT_APPLICABLE);
        }
        for (String mode : modesOf(report(smo, sub, SECURE_CONFIGURATION))) {
            String justification = mode.equals(UPLOAD) ? null : BY_HAND;
            assertThat(modeSet(smo, sub, SECURE_CONFIGURATION, mode(mode, justification)).get("mode").asString())
                    .as("every mode offered is accepted").isEqualTo(mode);
        }
    }

    @Test
    void uploadReportFilesIsTrueOnlyForAnUploadedScanReportButEvidenceIsTakenInEveryMode() {
        Draft draft = draft();
        ApiClient smo = draft.smo();
        String sub = draft.submissionId();

        for (String type : List.of(BURP_SUITE, SECURE_CONFIGURATION)) {
            assertThat(may(smo, sub, type, "uploadReportFiles")).as(type + " uploaded").isTrue();
            String other = type.equals(BURP_SUITE) ? NOT_APPLICABLE : MANUAL;
            modeSet(smo, sub, type, mode(other, "Marked " + other + "."));

            assertThat(may(smo, sub, type, "uploadReportFiles")).as(type + " marked " + other).isFalse();
            assertConflict(upload(smo, sub, type, MACHINE_READABLE, "report.xml", Samples.burpSample()),
                    "wrong-report-mode");
            uploadedEvidence(smo, sub, type, "memo-" + type + ".pdf", Samples.pdf());
            assertThat(may(smo, sub, type, "uploadReportFiles")).as("evidence changes nothing").isFalse();

            modeSet(smo, sub, type, mode(UPLOAD, null));
            assertThat(may(smo, sub, type, "uploadReportFiles")).as(type + " uploaded again").isTrue();
            assertThat(upload(smo, sub, type, MACHINE_READABLE, "report.xml", Samples.burpSample()).status())
                    .isEqualTo(202);
        }
    }

    @Test
    void enterFindingsIsTrueOnlyForAScanReportMarkedForFindingsEnteredByHand() {
        Draft draft = draft();
        ApiClient smo = draft.smo();
        String sub = draft.submissionId();

        for (String type : List.of(DEPENDENCY_CHECK, SECURE_CONFIGURATION, BURP_SUITE)) {
            assertThat(may(smo, sub, type, "enterFindings")).as(type + " uploaded").isFalse();
        }
        assertConflict(enter(smo, sub, entry("CVE-2027-3001")), "wrong-report-mode");
        modeSet(smo, sub, BURP_SUITE, mode(NOT_APPLICABLE, "No web front end."));
        assertThat(may(smo, sub, BURP_SUITE, "enterFindings")).as("not applicable").isFalse();
        assertConflict(enter(smo, sub, manualFinding(BURP_SUITE, "Nope", "BURP-1", "path", "LOW")), "wrong-report-mode");

        modeSet(smo, sub, SECURE_CONFIGURATION, mode(MANUAL, BY_HAND));

        assertThat(may(smo, sub, SECURE_CONFIGURATION, "enterFindings")).isTrue();
        assertThat(may(smo, sub, DEPENDENCY_CHECK, "enterFindings")).as("one Scan Report's mode, not another's").isFalse();
        entered(smo, sub, entry("CVE-2027-3001"));
        assertThat(may(smo, sub, SECURE_CONFIGURATION, "enterFindings")).as("still, with a Finding").isTrue();
    }

    @Test
    void reviewJustificationIsTrueOnlyForTheCyberManagerInReviewOfANotApplicableScanReport() {
        Draft draft = readyDraft();
        String sub = draft.submissionId();
        ApiClient cm = signedInAs(CM);

        for (String type : List.of(DEPENDENCY_CHECK, SECURE_CONFIGURATION, BURP_SUITE)) {
            assertThat(may(cm, sub, type, "reviewJustification")).as(type + " before the submit").isFalse();
        }
        int version = justificationVersion(cm, sub, BURP_SUITE);
        assertConflict(reviewReport(cm, sub, BURP_SUITE, justificationReview(CONFIRMED, null, version)),
                "invalid-transition");

        submitted(draft.smo(), sub);

        assertThat(may(cm, sub, BURP_SUITE, "reviewJustification")).isTrue();
        for (String type : List.of(DEPENDENCY_CHECK, SECURE_CONFIGURATION)) {
            assertThat(may(cm, sub, type, "reviewJustification")).as(type + " is not marked not applicable").isFalse();
            assertConflict(reviewReport(cm, sub, type, justificationReview(CONFIRMED, null, 0)), "not-reviewable");
        }
        for (ApiClient other : List.of(draft.smo(), vaPoc())) {
            assertThat(may(other, sub, BURP_SUITE, "reviewJustification")).as("not the Cyber Manager").isFalse();
            assertThat(reviewReport(other, sub, BURP_SUITE, justificationReview(CONFIRMED, null, version)).status())
                    .isEqualTo(403);
        }
        assertNotFound(reviewReport(signedInAs(CM_OTHER), sub, BURP_SUITE, justificationReview(CONFIRMED, null, version)));

        JsonNode review = reportReviewed(cm, sub, BURP_SUITE, CONFIRMED, "Agreed.");

        assertThat(review.get("decision").asString()).isEqualTo(CONFIRMED);
        arrange.submissionState(sub, "AWAITING_ENDORSEMENT");
        assertThat(may(cm, sub, BURP_SUITE, "reviewJustification")).as("past the reviewing step").isFalse();
        assertConflict(reviewReport(cm, sub, BURP_SUITE, justificationReview(CONFIRMED, null, version)),
                "invalid-transition");
    }
}
