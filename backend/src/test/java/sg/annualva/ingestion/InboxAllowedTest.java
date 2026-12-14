package sg.annualva.ingestion;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import sg.annualva.harness.ApiClient;
import tools.jackson.databind.JsonNode;

/**
 * Ticket 73 (ADR 0062 items 2, 6 and 7): each item of the SMO inbox answers {@code allowed.start} and
 * {@code allowed.requestExemption}, and a conditional Exemption {@code allowed.recordVa}, by the rule its command refuses
 * by. Each key has a pair: the key is false and the command is refused with its code, or the key is true and the command
 * is accepted. Q3 of VA Cycle 2027 ends on 31 October 2027, so a scheduled VA's lapse date is 31 January 2028.
 */
class InboxAllowedTest extends ExemptionSeam1 {

    private static JsonNode keys(ApiClient smo, String systemCode, String query) {
        var response = smo.get("/api/dashboards/smo-inbox" + query);
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        for (JsonNode system : ApiClient.json(response).get("systems")) {
            if (system.get("systemId").asString().equals(systemCode)) {
                JsonNode allowed = system.get("allowed");
                assertThat(allowed.propertyNames()).as("every key is always present")
                        .containsExactlyInAnyOrder("start", "requestExemption");
                return allowed;
            }
        }
        throw new AssertionError("no " + systemCode + " in the inbox");
    }

    private static JsonNode keys(ApiClient smo, String systemCode) {
        return keys(smo, systemCode, "");
    }

    private static boolean mayStart(JsonNode allowed) {
        return allowed.get("start").asBoolean();
    }

    private static boolean mayRequest(JsonNode allowed) {
        return allowed.get("requestExemption").asBoolean();
    }

    private String reasonOf(String action, String systemId) {
        return entries(action, systemId).get(0).get("detail").get("reason").asString();
    }

    private static JsonNode conditionalOf(ApiClient client, String submissionId) {
        JsonNode conditional = submission(client, submissionId).get("conditionalExemption");
        assertThat(conditional.isNull()).isFalse();
        assertThat(conditional.get("allowed").propertyNames()).containsExactly("recordVa");
        return conditional;
    }

    @Test
    void aSystemWithNoVaSubmissionIsStartableAndOnceStartedIsNotAndTheStartIsRefused() {
        Draft draft = draft();
        ApiClient smoB = signedInAs(SMO_B);
        String other = idOf("SYS-F2");

        JsonNode notStarted = keys(smoB, "SYS-F2");
        assertThat(mayStart(notStarted)).isTrue();
        assertThat(mayRequest(notStarted)).isTrue();
        assertThat(start(smoB, other).status()).as("the key was true").isEqualTo(201);

        JsonNode started = keys(smoB, "SYS-F2");
        assertThat(mayStart(started)).isFalse();
        assertThat(mayRequest(started)).as("a Draft takes a request").isTrue();
        assertConflict(start(smoB, other), "invalid-transition");
        assertThat(reasonOf("SUBMISSION_STARTED", other)).isEqualTo("already-started");
        assertThat(mayStart(keys(draft.smo(), "SYS-F1"))).isFalse();
        assertConflict(start(draft.smo(), draft.systemId()), "invalid-transition");
    }

    @Test
    void anExemptionMayBeRequestedWhileNothingIsPendingAndBeforeEndorsedAndTheRequestAgreesInEveryState() {
        Draft draft = draft();
        assertThat(mayRequest(keys(draft.smo(), "SYS-F1"))).isTrue();

        String id = requested(draft.smo(), draft.systemId(), priorVa()).get("id").asString();

        assertThat(mayRequest(keys(draft.smo(), "SYS-F1"))).as("Exemption Requested").isFalse();
        assertConflict(request(draft.smo(), draft.systemId(), priorVa()), "invalid-transition");
        assertThat(reasonOf("EXEMPTION_REQUESTED", draft.systemId())).isEqualTo("state-not-exemptible");
        approved(vaPoc(), id);
        assertThat(mayRequest(keys(draft.smo(), "SYS-F1"))).as("Exempted").isFalse();
        assertConflict(request(draft.smo(), draft.systemId(), priorVa()), "invalid-transition");
    }

    @Test
    void aRejectedRequestLeavesANotStartedVaSubmissionThatTheSmoMayStartAgain() {
        draft();
        ApiClient smoB = signedInAs(SMO_B);
        String other = idOf("SYS-F2");
        rejected(vaPoc(), requested(smoB, other, priorVa()).get("id").asString());

        JsonNode allowed = keys(smoB, "SYS-F2");

        assertThat(mayStart(allowed)).as("the VA Submission the request made is Not Started").isTrue();
        assertThat(mayRequest(allowed)).isTrue();
        assertThat(start(smoB, other).status()).isEqualTo(201);
    }

    @Test
    void aCyberManagerOfTheSystemMayNeitherStartNorRequestAnExemptionAndTheCommandsRefuseIt() {
        draft();
        ApiClient smoB = signedInAs(SMO_B);
        String other = idOf("SYS-F2");
        arrange.grant("CYBER_MANAGER", SMO_B, other);

        JsonNode allowed = keys(smoB, "SYS-F2");

        assertThat(mayStart(allowed)).isFalse();
        assertThat(mayRequest(allowed)).isFalse();
        assertSodConflict(start(smoB, other));
        assertSodConflict(request(smoB, other, priorVa()));
        assertThat(mayRequest(keys(signedInAs(SMO_A), "SYS-F1"))).as("another System, unaffected").isTrue();
    }

    @Test
    void aNotStartedVaSubmissionThatARejectionLeftIsRefusedByTheSameRule() {
        draft();
        ApiClient smoB = signedInAs(SMO_B);
        String other = idOf("SYS-F2");
        rejected(vaPoc(), requested(smoB, other, priorVa()).get("id").asString());
        arrange.grant("CYBER_MANAGER", SMO_B, other);

        JsonNode allowed = keys(smoB, "SYS-F2");

        assertThat(mayStart(allowed)).isFalse();
        assertThat(mayRequest(allowed)).isFalse();
        assertSodConflict(start(smoB, other));
        assertSodConflict(request(smoB, other, priorVa()));
    }

    @Test
    void anSmoWhoActedAtAnotherStepOfTheNotStartedRowMayNeitherStartNorRequestAndTheCommandsRefuseIt() {
        draft();
        String other = idOf("SYS-F2");
        rejected(vaPoc(), requested(signedInAs(SMO_B), other, priorVa()).get("id").asString());
        // The VA POC who decided (acted at the endorsing step) is now the System's SMO/Tech Lead.
        registeredMidCycle(listed("SYS-F1", "File one", SMO_A, CM, "Q3"),
                listed("SYS-F2", "File two", POC_ONE, CM_OTHER, "Q3"));
        ApiClient smo = vaPoc();

        JsonNode allowed = keys(smo, "SYS-F2");

        assertThat(mayStart(allowed)).isFalse();
        assertThat(mayRequest(allowed)).isFalse();
        assertSodConflict(start(smo, other));
        assertSodConflict(request(smo, other, priorVa()));
    }

    @Test
    void inAClosedVaCycleNeitherKeyIsTrueAndBothCommandsAreRefused() {
        Draft draft = draft();
        today("2028-03-06");
        ApiClient smoB = signedInAs(SMO_B);
        ApiClient smoA = signedInAs(SMO_A);
        String other = idOf("SYS-F2");

        JsonNode notStarted = keys(smoB, "SYS-F2", "?cycle=2027");
        JsonNode drafted = keys(smoA, "SYS-F1", "?cycle=2027");

        assertThat(mayStart(notStarted)).isFalse();
        assertThat(mayRequest(notStarted)).isFalse();
        assertThat(mayRequest(drafted)).isFalse();
        assertConflict(start(smoB, other, 2027), "invalid-transition");
        assertThat(reasonOf("SUBMISSION_STARTED", other)).isEqualTo("cycle-closed");
        assertConflict(request(smoA, draft.systemId(), priorVa().replace("}", ",\"cycle\":2027}")), "invalid-transition");
        assertThat(reasonOf("EXEMPTION_REQUESTED", draft.systemId())).isEqualTo("cycle-closed");
    }

    private static List<String> listedCodes(ApiClient smo, String query, String heading) {
        var response = smo.get("/api/dashboards/smo-inbox" + query);
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        List<String> codes = new java.util.ArrayList<>();
        ApiClient.json(response).get(heading).forEach(system -> codes.add(system.get("systemId").asString()));
        return codes;
    }

    private String startRefusal(String systemId) {
        return reasonOf("SUBMISSION_STARTED", systemId);
    }

    /**
     * The inbox's rows are the Systems the start command can place: active, in the VA Cycle with a Quarter the app runs
     * (the one reader {@code RegisterSystems.active} for the Cycle, which {@code Submissions.quarterIn} asks too, and the
     * Quarters Handled outside the app listed apart). So a System the command refuses on that ground has no item to carry
     * a key, and the command refuses it.
     */
    @Test
    void aSystemInAQuarterHandledOutsideTheAppHasNoItemAndTheStartIsRefused() {
        registered(listed("SYS-H1", "Handled", SMO_A, CM, "Q1"), listed("SYS-H3", "Live", SMO_A, CM, "Q3"));
        ApiClient smo = signedInAs(SMO_A);

        assertThat(listedCodes(smo, "", "systems")).containsExactly("SYS-H3");
        assertThat(listedCodes(smo, "", "handledOutsideApp")).containsExactly("SYS-H1");
        assertThat(mayStart(keys(smo, "SYS-H3"))).isTrue();
        assertConflict(start(smo, idOf("SYS-H1")), "invalid-transition");
        assertThat(startRefusal(idOf("SYS-H1"))).isEqualTo("quarter-handled-outside-app");
        assertThat(start(smo, idOf("SYS-H3")).status()).isEqualTo(201);
    }

    @Test
    void aRetiredSystemHasNoItemAndTheStartIsNotFound() {
        registered(List.of(listed("SYS-R3", "Active", SMO_A, CM, "Q3")),
                List.of(listed("SYS-R4", "Retired", SMO_A, CM, "Q3")));
        ApiClient smo = signedInAs(SMO_A);

        assertThat(listedCodes(smo, "", "systems")).containsExactly("SYS-R3");
        assertThat(mayStart(keys(smo, "SYS-R3"))).isTrue();
        assertNotFound(start(smo, idOf("SYS-R4")));
        assertThat(start(smo, idOf("SYS-R3")).status()).isEqualTo(201);
    }

    @Test
    void aSystemAddedAfterANewerCycleOpenedHasNoItemInTheOlderCycleAndTheStartThereIsRefused() {
        registered(listed("SYS-O3", "Old", SMO_A, CM, "Q3"));
        today("2028-02-10");
        registered(listed("SYS-O3", "Old", SMO_A, CM, "Q3"), listed("SYS-O9", "New", SMO_A, CM, "Q4"));
        ApiClient smo = signedInAs(SMO_A);

        assertThat(listedCodes(smo, "?cycle=2027", "systems")).containsExactly("SYS-O3");
        assertThat(listedCodes(smo, "?cycle=2028", "systems")).contains("SYS-O9");
        assertThat(mayStart(keys(smo, "SYS-O9", "?cycle=2028"))).isTrue();
        assertConflict(start(smo, idOf("SYS-O9"), 2027), "invalid-transition");
        assertThat(startRefusal(idOf("SYS-O9"))).isEqualTo("not-in-cycle");
        assertThat(start(smo, idOf("SYS-O9"), 2028).status()).isEqualTo(201);
    }

    @Test
    void theScheduledVaMayBeRecordedUpToItsLapseDateAndOnceRecordedNoMore() {
        Draft draft = draft();
        String id = requested(draft.smo(), draft.systemId(), scheduledVa()).get("id").asString();
        approved(vaPoc(), id);
        today("2028-01-31");
        ApiClient smo = signedInAs(SMO_A);

        JsonNode conditional = conditionalOf(smo, draft.submissionId());
        assertThat(conditional.get("lapsesOn").asString()).isEqualTo("2028-01-31");
        assertThat(conditional.get("allowed").get("recordVa").asBoolean()).as("on the lapse date itself").isTrue();
        recordedVa(smo, id, vaHappened("2027-11-16", "Acme report AC-2027-11 received."));

        assertThat(conditionalOf(smo, draft.submissionId()).get("allowed").get("recordVa").asBoolean()).isFalse();
        assertConflict(recordVa(smo, id, vaHappened("2027-11-16", "Acme again.")), "invalid-transition");
        assertThat(reasonOf("EXEMPTION_VA_RECORDED", draft.systemId())).isEqualTo("already-recorded");
    }

    @Test
    void theDayAfterTheLapseDateTheVaCannotBeRecordedBeforeTheLapseJobHasRun() {
        Draft draft = draft();
        String id = requested(draft.smo(), draft.systemId(), scheduledVa()).get("id").asString();
        approved(vaPoc(), id);
        today("2028-02-01");
        ApiClient smo = signedInAs(SMO_A);

        JsonNode conditional = conditionalOf(smo, draft.submissionId());

        assertThat(conditional.get("lapsedAt").isNull()).as("the lapse job has not run").isTrue();
        assertThat(conditional.get("allowed").get("recordVa").asBoolean()).isFalse();
        assertConflict(recordVa(smo, id, vaHappened("2028-01-30", "Acme report AC-2028-01.")), "invalid-transition");
        assertThat(reasonOf("EXEMPTION_VA_RECORDED", draft.systemId())).isEqualTo("exemption-lapsed");
        lapse();
        JsonNode lapsed = conditionalOf(signedInAs(SMO_A), draft.submissionId());
        assertThat(lapsed.get("lapsedAt").isNull()).isFalse();
        assertThat(lapsed.get("allowed").get("recordVa").asBoolean()).isFalse();
    }

    @Test
    void onlyTheSystemsSmoWithoutAConflictMayRecordTheVa() {
        Draft draft = draft();
        String id = requested(draft.smo(), draft.systemId(), scheduledVa()).get("id").asString();
        approved(vaPoc(), id);
        today("2027-11-20");
        String happened = vaHappened("2027-11-16", "Acme report AC-2027-11 received.");

        for (ApiClient reader : List.of(signedInAs(CM), vaPoc())) {
            assertThat(conditionalOf(reader, draft.submissionId()).get("allowed").get("recordVa").asBoolean())
                    .as("not an SMO/Tech Lead").isFalse();
            assertThat(recordVa(reader, id, happened).status()).isEqualTo(403);
        }
        arrange.grant("CYBER_MANAGER", SMO_A, draft.systemId());
        ApiClient conflicted = signedInAs(SMO_A);

        assertThat(conditionalOf(conflicted, draft.submissionId()).get("allowed").get("recordVa").asBoolean()).isFalse();
        assertSodConflict(recordVa(conflicted, id, happened));
        assertThat(reasonOf("EXEMPTION_VA_RECORDED", draft.systemId())).isEqualTo("sod-conflict");
    }
}
