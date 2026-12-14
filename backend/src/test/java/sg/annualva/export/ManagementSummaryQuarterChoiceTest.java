package sg.annualva.export;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import sg.annualva.harness.ApiClient;
import tools.jackson.databind.JsonNode;

/**
 * Ticket 74 (ADR 0062): the Cycle matrix says, for each Quarter, whether a management summary may be made for it, by
 * the rule the summary refuses by: a Quarter Handled outside the app is not allowed and asking for its summary is a 400,
 * any other Quarter is allowed and its summary is queued. The default clock is the first day of Q3 of VA Cycle 2027, its
 * first live Quarter.
 */
class ManagementSummaryQuarterChoiceTest extends ExportSeam1 {

    private static boolean allowed(JsonNode matrix, int quarter) {
        JsonNode strip = matrix.get("quarters").get(quarter - 1);
        assertThat(strip.get("quarter").asInt()).isEqualTo(quarter);
        return strip.get("allowed").get("managementSummary").asBoolean();
    }

    @Test
    void aQuarterHandledOutsideTheAppReadsAsNotAllowedAndItsSummaryIsRefused() {
        registered(listed("SYS-Q1", "Outside", SMO_A, CM, "Q1"), listed("SYS-Q3", "Live", SMO_A, CM, "Q3"));
        ApiClient poc = vaPoc();

        JsonNode matrix = ok(poc, "/api/dashboards/cycle-matrix");

        assertThat(allowed(matrix, 1)).isFalse();
        assertThat(allowed(matrix, 2)).isFalse();
        var response = poc.postJson(EXPORTS, "{\"type\":\"MGMT_SUMMARY\",\"format\":\"XLSX\",\"quarter\":1}");
        assertThat(response.status()).as(response.body()).isEqualTo(400);
        assertThat(ApiClient.json(response).get("field").asString()).isEqualTo("quarter");
    }

    @Test
    void aQuarterTheAppRunsReadsAsAllowedAndItsSummaryIsQueued() {
        registered(listed("SYS-Q1", "Outside", SMO_A, CM, "Q1"), listed("SYS-Q3", "Live", SMO_A, CM, "Q3"));
        ApiClient poc = vaPoc();

        JsonNode matrix = ok(poc, "/api/dashboards/cycle-matrix");

        assertThat(allowed(matrix, 3)).isTrue();
        assertThat(allowed(matrix, 4)).isTrue();
        JsonNode queued = requested(poc, "{\"type\":\"MGMT_SUMMARY\",\"format\":\"XLSX\",\"quarter\":3}");
        assertThat(queued.get("quarter").asInt()).isEqualTo(3);
    }
}
