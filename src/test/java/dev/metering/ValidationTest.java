package dev.metering;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Every rejected request is a 400 with an explanation and records nothing (invariant 5). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ValidationTest {

    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    Http http;
    String before;

    @BeforeEach
    void seed() {
        TestDatabase.clear(jdbc);
        http = new Http(port);
        http.post("/accounts/acme/grants", "{\"grantId\":\"grant-1\",\"amount\":1000}");
        http.post("/models/model-a/rates", "{\"inputPer1000\":2,\"outputPer1000\":6}");
        before = TestDatabase.rowCounts(jdbc);
    }

    private void assertRejected(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(400);
        assertThat(response.body()).contains("\"detail\"");
        assertThat(TestDatabase.rowCounts(jdbc)).isEqualTo(before);
    }

    private HttpResponse<String> usage(String json) {
        return http.post("/usage-events", json);
    }

    @Test
    void grantAmountMissingZeroNegativeOrTooPrecise() {
        assertRejected(http.post("/accounts/acme/grants", "{\"grantId\":\"g-2\"}"));
        assertRejected(http.post("/accounts/acme/grants", "{\"grantId\":\"g-2\",\"amount\":0}"));
        assertRejected(http.post("/accounts/acme/grants", "{\"grantId\":\"g-2\",\"amount\":-5}"));
        assertRejected(http.post("/accounts/acme/grants", "{\"grantId\":\"g-2\",\"amount\":0.1234567891}"));
        assertRejected(http.post("/accounts/acme/grants", "{\"amount\":10}"));
        assertRejected(http.post("/accounts/acme/grants", "{\"grantId\":\"g-2\",\"amount\":\"10\"}"));
    }

    @Test
    void rateIncompleteNegativeOrTooPrecise() {
        assertRejected(http.post("/models/model-b/rates", "{\"inputPer1000\":2}"));
        assertRejected(http.post("/models/model-b/rates", "{\"inputPer1000\":-1,\"outputPer1000\":6}"));
        assertRejected(http.post("/models/model-b/rates", "{\"inputPer1000\":0.1234567,\"outputPer1000\":6}"));
        assertRejected(http.post("/models/bad%20name/rates", "{\"inputPer1000\":1,\"outputPer1000\":6}"));
    }

    @Test
    void malformedUsageReportsRecordNothing() {
        assertRejected(usage("""
                {"accountId":"acme","executionId":"run-1","model":"model-a","inputTokens":1,"outputTokens":1}"""));
        assertRejected(usage("""
                {"eventId":"e","accountId":"acme","executionId":"run-1","model":"model-a","inputTokens":-1,"outputTokens":1}"""));
        assertRejected(usage("""
                {"eventId":"e","accountId":"acme","executionId":"run-1","model":"model-a","inputTokens":"12500","outputTokens":1}"""));
        assertRejected(usage("""
                {"eventId":"e","accountId":"acme","executionId":"run-1","model":"model-a","inputTokens":12.5,"outputTokens":1}"""));
        assertRejected(usage("""
                {"eventId":"e","accountId":"acme","executionId":"run-1","model":"model-a","inputTokens":1}"""));
        assertRejected(usage("""
                {"eventId":"e v","accountId":"acme","executionId":"run-1","model":"model-a","inputTokens":1,"outputTokens":1}"""));
        assertRejected(usage("""
                {"eventId":"e","accountId":"acme","executionId":"run-1","model":"model-a","inputTokens":1,"outputTokens":1,
                 "occurredAt":"2026-12-12T10:00:00"}"""));
        assertRejected(usage("not json"));
    }

    @Test
    void usageForModelWithNoRateIsRejectedAndCreatesNoAccount() {
        HttpResponse<String> response = usage("""
                {"eventId":"e","accountId":"newco","executionId":"run-1","model":"model-x","inputTokens":1,"outputTokens":1}""");
        assertRejected(response);
        assertThat(response.body()).contains("No rate is set for model 'model-x'");
        assertThat(http.get("/accounts/newco/balance").statusCode()).isEqualTo(404);
    }

    @Test
    void numbersTooLargeForTheLedgerAreRejectedWithAnExplanation() {
        HttpResponse<String> grant = http.post("/accounts/acme/grants", "{\"grantId\":\"g-big\",\"amount\":1e40}");
        assertRejected(grant);
        assertThat(grant.body()).contains("too large");
        assertRejected(http.post("/models/model-b/rates", "{\"inputPer1000\":1e30,\"outputPer1000\":6}"));
        // Largest allowed rate (29 digits) times a large token count gives a charge too large for the ledger.
        String largestRate = "99999999999999999999999999999";
        assertThat(http.post("/models/model-big/rates",
                "{\"inputPer1000\":" + largestRate + ",\"outputPer1000\":0}").statusCode()).isEqualTo(201);
        before = TestDatabase.rowCounts(jdbc);
        HttpResponse<String> usage = usage("""
                {"eventId":"e-big","accountId":"acme","executionId":"run-1","model":"model-big",
                 "inputTokens":9000000000,"outputTokens":0}""");
        assertRejected(usage);
        assertThat(usage.body()).contains("too large");
    }

    @Test
    void unknownAccountIs404() {
        assertThat(http.get("/accounts/nobody/balance").statusCode()).isEqualTo(404);
        assertThat(http.get("/accounts/nobody/statement").statusCode()).isEqualTo(404);
    }

    @Test
    void zeroRateIsAllowedAndChargesZero() {
        assertThat(http.post("/models/free/rates", "{\"inputPer1000\":0,\"outputPer1000\":0}").statusCode())
                .isEqualTo(201);
        HttpResponse<String> response = usage("""
                {"eventId":"e0","accountId":"acme","executionId":"run-1","model":"free","inputTokens":500,"outputTokens":500}""");
        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(response.body()).contains("\"charge\":0");
    }
}
