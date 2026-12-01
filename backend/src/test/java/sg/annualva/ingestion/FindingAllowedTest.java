package sg.annualva.ingestion;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import sg.annualva.harness.ApiClient;
import tools.jackson.databind.JsonNode;

/**
 * Ticket 71 (ADR 0062 items 2, 3 and 6): every Finding the API returns says what its caller may do to it now,
 * {@code allowed: { delete, review }}, and every Bulk-set batch says whether the caller may review it,
 * {@code allowed: { review }}. Each key is pinned against its command, as {@code ReportFileAllowedTest} pins a report
 * file's: where the key is false the command is refused with its code, and where it is true the command is accepted.
 */
class FindingAllowedTest extends BatchReviewSeam1 {

    private static final List<String> FINDING_KEYS = List.of("delete", "review");
    private static final String PROPOSED = "Not reachable in this System.";

    @Autowired
    private JdbcClient application;

    /** The Allowed Actions a Finding was answered with, every key present. */
    private static JsonNode keysOf(JsonNode finding) {
        JsonNode allowed = finding.get("allowed");
        assertThat(allowed).as("a Finding answers allowed").isNotNull();
        assertThat(allowed.propertyNames()).as("every key is always present")
                .containsExactlyInAnyOrderElementsOf(FINDING_KEYS);
        return allowed;
    }

    /** Whether this person may take the action on the Finding now, as the list answers it. */
    private static boolean may(ApiClient client, String submissionId, String findingId, String key) {
        return keysOf(findingById(client, submissionId, findingId)).get(key).asBoolean();
    }

    /** Whether this person may review the batch now, as the batch list answers it. */
    private static boolean mayReviewBatch(ApiClient client, String submissionId, String batchId) {
        JsonNode batch = batchOf(client, submissionId, batchId);
        assertThat(batch.get("allowed").propertyNames()).as("a batch answers review only").containsExactly("review");
        return batch.get("allowed").get("review").asBoolean();
    }

    private static JsonNode batchOf(ApiClient client, String submissionId, String batchId) {
        for (JsonNode batch : batches(client, submissionId)) {
            if (batch.get("batchId").asString().equals(batchId)) {
                return batch;
            }
        }
        throw new AssertionError("no batch " + batchId);
    }

    private static JsonNode queued(ApiClient smo, String submissionId, String findingId) {
        var response = smo.get(SUBMISSIONS + "/" + submissionId + "/rework-queue");
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        for (JsonNode item : ApiClient.json(response).get("items")) {
            if (item.get("finding").get("id").asString().equals(findingId)) {
                return item.get("finding");
            }
        }
        throw new AssertionError("not queued: " + findingId);
    }

    private static String manual(String identifier) {
        return manualFinding(DEPENDENCY_CHECK, "Entered by hand " + identifier, identifier, "pkg-" + identifier, "HIGH");
    }

    /** A VA Submission In Review whose Dependency-Check report was read into its Findings, none of them proposed yet. */
    private Draft unproposedInReview() {
        Draft draft = draft();
        parsedDc(draft, "dc.json", dcReportAt(SCANNED));
        arrange.submissionState(draft.submissionId(), "IN_REVIEW");
        return draft;
    }

    @Test
    void deleteIsAllowedForAManuallyEnteredFindingThatNeverHadAProposalWhileTheVaSubmissionIsEdited() {
        Draft draft = manualDraft();
        ApiClient smo = draft.smo();
        String sub = draft.submissionId();
        JsonNode answered = entered(smo, sub, manual("CVE-2027-1001"));
        String id = answered.get("id").asString();

        assertThat(keysOf(answered).get("delete").asBoolean()).as("the entry's own answer").isTrue();
        assertThat(keysOf(answered).get("review").asBoolean()).isFalse();
        assertThat(keysOf(answered)).as("the entry answers what the list answers right after")
                .isEqualTo(keysOf(findingById(smo, sub, id)));
        assertThat(may(smo, sub, id, "delete")).isTrue();
        assertThat(may(signedInAs(CM), sub, id, "delete")).as("the Cyber Manager does not prepare").isFalse();
        assertThat(DeleteSeam1.deleteFinding(signedInAs(CM), id).status()).isEqualTo(403);
        assertThat(may(vaPoc(), sub, id, "delete")).as("nor does a VA POC").isFalse();
        assertThat(DeleteSeam1.deleteFinding(vaPoc(), id).status()).isEqualTo(403);
        assertNotFound(signedInAs(SMO_B).get("/api/submissions/" + sub + "/findings"));
        assertNotFound(DeleteSeam1.deleteFinding(signedInAs(SMO_B), id));

        arrange.submissionState(sub, "IN_REVIEW");
        assertThat(may(smo, sub, id, "delete")).as("the VA Submission takes no changes").isFalse();
        assertConflict(DeleteSeam1.deleteFinding(smo, id), "invalid-transition");
        arrange.submissionState(sub, "RETURNED_FOR_REWORK");
        assertThat(may(smo, sub, id, "delete")).as("Returned for Rework takes them").isTrue();
        JsonNode again = entered(smo, sub, manual("CVE-2027-1005"));
        assertThat(keysOf(again)).as("the same in the other state a Finding is entered in")
                .isEqualTo(keysOf(findingById(smo, sub, again.get("id").asString())));

        DeleteSeam1.findingDeleted(smo, id);
        assertThat(findingIds(smo, sub)).containsExactly(again.get("id").asString());
    }

    @Test
    void deleteIsFalseForAFindingThatHasHadAProposalWhetherOrNotItIsStillCurrent() {
        Draft draft = manualDraft();
        ApiClient smo = draft.smo();
        String sub = draft.submissionId();
        String current = entered(smo, sub, manual("CVE-2027-1002")).get("id").asString();
        String withdrawn = entered(smo, sub, manual("CVE-2027-1003")).get("id").asString();
        proposed(smo, current, remediated("Upgraded."));
        proposed(smo, withdrawn, remediated("Upgraded."));

        assertThat(may(smo, sub, current, "delete")).isFalse();
        assertConflict(DeleteSeam1.deleteFinding(smo, current), "finding-has-history");

        // No command takes a proposal away from a Finding entered by hand today (a rescan or a deleted file does it for a
        // Finding a file reports), so the state is arranged: the proposal stays in the history, and is not the current one.
        application.sql("UPDATE finding SET current_proposal_id = NULL, review_state = NULL WHERE id = CAST(:id AS uuid)")
                .param("id", withdrawn).update();
        JsonNode finding = findingById(smo, sub, withdrawn);
        assertThat(finding.get("currentProposal").isNull()).as("no current proposal").isTrue();
        assertThat(keysOf(finding).get("delete").asBoolean()).as("the server reads any proposal ever").isFalse();
        assertConflict(DeleteSeam1.deleteFinding(smo, withdrawn), "finding-has-history");
        assertThat(ApiClient.json(smo.get(proposalsOf(withdrawn)))).as("its history is kept").hasSize(1);
    }

    @Test
    void deleteIsFalseForAParsedFindingWhichGoesWithItsFile() {
        Draft draft = draft();
        ApiClient smo = draft.smo();
        String sub = draft.submissionId();
        parsedDc(draft, "dc.json", dcReportAt(SCANNED));
        String id = findingIds(smo, sub).getFirst();

        assertThat(may(smo, sub, id, "delete")).isFalse();
        assertConflict(DeleteSeam1.deleteFinding(smo, id), "not-manually-entered");

        // A file's deletion removes a Finding left with no place and no proposal at once, so no command leaves one to be
        // read; the state is arranged, to pin that the source decides, whatever places and proposals it has.
        application.sql("DELETE FROM finding_occurrence WHERE finding_id = CAST(:id AS uuid)").param("id", id).update();
        assertThat(may(smo, sub, id, "delete")).as("a parsed Finding with no place and no proposal").isFalse();
        assertConflict(DeleteSeam1.deleteFinding(smo, id), "not-manually-entered");
    }

    @Test
    void reviewIsAllowedForTheCyberManagerWhileTheVaSubmissionIsInReviewAndTheFindingHasAProposal() {
        Draft draft = draft();
        ApiClient smo = draft.smo();
        String sub = draft.submissionId();
        parsedDc(draft, "dc.json", dcReportAt(SCANNED));
        String id = findingIds(smo, sub).getFirst();
        proposed(smo, id, falsePositive(PROPOSED));
        String proposal = currentProposalId(smo, sub, id);
        ApiClient cm = signedInAs(CM);

        assertThat(may(cm, sub, id, "review")).as("Draft: not In Review").isFalse();
        assertConflict(reviewFinding(cm, id, review(CONFIRMED, null, proposal)), "invalid-transition");

        arrange.submissionState(sub, "IN_REVIEW");
        assertThat(may(cm, sub, id, "review")).isTrue();
        assertThat(may(smo, sub, id, "review")).as("the SMO/Tech Lead does not review").isFalse();
        assertThat(reviewFinding(smo, id, review(CONFIRMED, null, proposal)).status()).isEqualTo(403);
        assertThat(may(vaPoc(), sub, id, "review")).as("nor does a VA POC").isFalse();
        assertThat(reviewFinding(vaPoc(), id, review(CONFIRMED, null, proposal)).status()).isEqualTo(403);
        assertNotFound(reviewFinding(signedInAs(CM_OTHER), id, review(CONFIRMED, null, proposal)));

        reviewed(cm, sub, id, CONFIRMED, null);
        assertThat(may(cm, sub, id, "review")).as("a reviewed Finding can be reviewed again").isTrue();
        reviewed(cm, sub, id, DISPUTED, "Show the fix.");
    }

    @Test
    void reviewIsFalseForACyberManagerWhomSegregationOfDutiesRefuses() {
        Draft draft = inReview();
        String sub = draft.submissionId();
        String id = findingIds(draft.smo(), sub).getFirst();
        String proposal = currentProposalId(draft.smo(), sub, id);
        ApiClient cm = signedInAs(CM);
        assertThat(may(cm, sub, id, "review")).isTrue();

        arrange.grant("SMO", CM, draft.systemId());

        assertThat(may(cm, sub, id, "review")).isFalse();
        assertSodConflict(reviewFinding(cm, id, review(CONFIRMED, null, proposal)));
    }

    @Test
    void reviewIsFalseForAFindingWithNoCurrentProposalAndTrueOnceItHasOne() {
        Draft draft = unproposedInReview();
        String sub = draft.submissionId();
        ApiClient cm = signedInAs(CM);
        String id = findingIds(cm, sub).getFirst();

        assertThat(may(cm, sub, id, "review")).as("nothing to review").isFalse();
        assertConflict(reviewFinding(cm, id, review(CONFIRMED, null, UUID.randomUUID().toString())), "proposal-changed");

        arrange.submissionState(sub, "DRAFT");
        proposed(draft.smo(), id, falsePositive(PROPOSED));
        arrange.submissionState(sub, "IN_REVIEW");

        assertThat(may(cm, sub, id, "review")).isTrue();
        reviewed(cm, sub, id, CONFIRMED, null);
    }

    @Test
    void aFindingOfTheReworkQueueCarriesTheSameKeys() {
        Draft draft = manualDraft();
        ApiClient smo = draft.smo();
        String sub = draft.submissionId();
        String id = entered(smo, sub, manual("CVE-2027-1004")).get("id").asString();
        arrange.submissionState(sub, "RETURNED_FOR_REWORK");

        assertThat(keysOf(queued(smo, sub, id)).get("delete").asBoolean()).isTrue();
        assertThat(keysOf(queued(smo, sub, id))).isEqualTo(keysOf(findingById(smo, sub, id)));

        arrange.submissionState(sub, "IN_REVIEW");
        assertThat(keysOf(queued(smo, sub, id)).get("delete").asBoolean()).isFalse();
        assertThat(keysOf(queued(smo, sub, id))).isEqualTo(keysOf(findingById(smo, sub, id)));
    }

    @Test
    void aBatchIsReviewableByTheCyberManagerWhileTheVaSubmissionIsInReviewAndAMemberAwaitsReview() {
        Batched batched = batchInReview();
        String sub = batched.submissionId();
        String batch = batched.batchId();
        ApiClient cm = signedInAs(CM);

        assertThat(mayReviewBatch(cm, sub, batch)).isTrue();
        assertThat(mayReviewBatch(batched.draft().smo(), sub, batch)).as("the SMO/Tech Lead does not review").isFalse();
        assertThat(reviewBatch(batched.draft().smo(), batch, review(CONFIRMED, null, null)).status()).isEqualTo(403);
        assertThat(mayReviewBatch(vaPoc(), sub, batch)).isFalse();
        assertThat(reviewBatch(vaPoc(), batch, review(CONFIRMED, null, null)).status()).isEqualTo(403);
        assertNotFound(reviewBatch(signedInAs(CM_OTHER), batch, review(CONFIRMED, null, null)));
        for (String member : batched.members()) {
            assertThat(may(cm, sub, member, "review")).as("each member too").isTrue();
        }

        arrange.submissionState(sub, "RETURNED_FOR_REWORK");
        assertThat(batchOf(cm, sub, batch).get("awaitingReview").asInt()).isEqualTo(3);
        assertThat(mayReviewBatch(cm, sub, batch)).as("members await, but the VA Submission is not In Review").isFalse();
        assertConflict(reviewBatch(cm, batch, review(CONFIRMED, null, null)), "invalid-transition");
        for (String member : batched.members()) {
            assertThat(may(cm, sub, member, "review")).isFalse();
        }

        arrange.submissionState(sub, "IN_REVIEW");
        assertThat(mayReviewBatch(cm, sub, batch)).isTrue();
        assertThat(batchReviewed(cm, batch, CONFIRMED, null).get("reviewed")).hasSize(3);
    }

    @Test
    void aBatchIsNotReviewableForACyberManagerWhomSegregationOfDutiesRefuses() {
        Batched batched = batchInReview();
        String sub = batched.submissionId();
        ApiClient cm = signedInAs(CM);
        assertThat(mayReviewBatch(cm, sub, batched.batchId())).isTrue();

        arrange.grant("SMO", CM, batched.draft().systemId());

        assertThat(mayReviewBatch(cm, sub, batched.batchId())).isFalse();
        assertSodConflict(reviewBatch(cm, batched.batchId(), review(CONFIRMED, null, null)));
    }

    @Test
    void aBatchWithNothingAwaitingReviewIsNotReviewableAndIsRefusedForIt() {
        Batched batched = batchInReview();
        String sub = batched.submissionId();
        String batch = batched.batchId();
        ApiClient cm = signedInAs(CM);

        batchReviewed(cm, batch, CONFIRMED, null);

        JsonNode summary = batchOf(cm, sub, batch);
        assertThat(summary.get("awaitingReview").asInt()).isZero();
        assertThat(summary.get("confirmed").asInt()).isEqualTo(3);
        assertThat(mayReviewBatch(cm, sub, batch)).as("every member was decided").isFalse();
        assertConflict(reviewBatch(cm, batch, review(CONFIRMED, null, null)), "nothing-to-review");
    }

    @Test
    void aBatchWhoseMembersWereReviewedOneByOneOrProposedAgainHasNothingToReviewExactlyWhenNoneAwaits() {
        Batched batched = batchInReview();
        String sub = batched.submissionId();
        String batch = batched.batchId();
        ApiClient cm = signedInAs(CM);
        List<String> members = batched.members();

        reviewed(cm, sub, members.get(0), CONFIRMED, null);
        reviewed(cm, sub, members.get(1), DISPUTED, "Show the fix.");
        assertThat(batchOf(cm, sub, batch).get("awaitingReview").asInt()).isEqualTo(1);
        assertThat(mayReviewBatch(cm, sub, batch)).as("one member still awaits").isTrue();

        arrange.submissionState(sub, "RETURNED_FOR_REWORK");
        proposed(batched.draft().smo(), members.get(2), remediated("Upgraded charlie alone."));
        arrange.submissionState(sub, "IN_REVIEW");

        JsonNode summary = batchOf(cm, sub, batch);
        assertThat(summary.get("awaitingReview").asInt()).isZero();
        assertThat(summary.get("changedSince").asInt()).isEqualTo(1);
        assertThat(mayReviewBatch(cm, sub, batch)).as("the last member was proposed again").isFalse();
        assertConflict(reviewBatch(cm, batch, review(CONFIRMED, null, null)), "nothing-to-review");
    }

    @Test
    void aBatchReviewDecidesExactlyTheMembersTheListCountsAsAwaitingReview() {
        Batched batched = batchInReview();
        String sub = batched.submissionId();
        String batch = batched.batchId();
        ApiClient cm = signedInAs(CM);
        List<String> members = batched.members();
        reviewed(cm, sub, members.get(0), CONFIRMED, null);
        arrange.submissionState(sub, "RETURNED_FOR_REWORK");
        proposed(batched.draft().smo(), members.get(1), remediated("Upgraded bravo alone."));
        arrange.submissionState(sub, "IN_REVIEW");
        assertThat(batchOf(cm, sub, batch).get("awaitingReview").asInt()).isEqualTo(1);

        JsonNode review = batchReviewed(cm, batch, CONFIRMED, null);

        assertThat(review.get("reviewed")).as("the one the list counted").hasSize(1);
        assertThat(review.get("reviewed").get(0).asString()).isEqualTo(members.get(2));
        assertThat(review.get("leftOut")).hasSize(2);
        assertThat(mayReviewBatch(cm, sub, batch)).isFalse();
    }

    @Test
    void aMemberWhoseProposalWasWithdrawnIsNotStillInTheBatchAndIsLeftOutByItsReview() {
        Batched batched = batchInReview();
        String sub = batched.submissionId();
        String batch = batched.batchId();
        ApiClient cm = signedInAs(CM);
        String withdrawn = batched.members().getFirst();

        // A rescan or a deleted file withdraws the proposal of a Finding a file reports again; the state is arranged as
        // that does it: no current proposal, no review state, the batch's proposal still in the history.
        application.sql("UPDATE finding SET current_proposal_id = NULL, review_state = NULL WHERE id = CAST(:id AS uuid)")
                .param("id", withdrawn).update();

        JsonNode summary = batchOf(cm, sub, batch);
        assertThat(summary.get("count").asInt()).isEqualTo(3);
        assertThat(summary.get("awaitingReview").asInt()).isEqualTo(2);
        assertThat(summary.get("changedSince").asInt()).as("not still in the batch").isEqualTo(1);
        assertThat(mayReviewBatch(cm, sub, batch)).isTrue();

        JsonNode review = batchReviewed(cm, batch, CONFIRMED, null);

        assertThat(review.get("reviewed")).hasSize(2);
        assertThat(review.get("leftOut")).hasSize(1);
        assertThat(review.get("leftOut").get(0).get("findingId").asString()).isEqualTo(withdrawn);
        assertThat(review.get("leftOut").get(0).get("reason").asString()).isEqualTo("PROPOSAL_CHANGED");
        assertThat(mayReviewBatch(cm, sub, batch)).as("none awaits now").isFalse();
        assertConflict(reviewBatch(cm, batch, review(CONFIRMED, null, null)), "nothing-to-review");
    }
}
