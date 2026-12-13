package dev.metering;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The worked example through the REST API, checking the JSON text itself. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WorkedExampleHttpTest {

    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    Http http;

    @BeforeEach
    void freshDatabase() {
        TestDatabase.clear(jdbc);
        http = new Http(port);
    }

    @Test
    void workedExampleOverHttpPrintsPlainNumbers() {
        HttpResponse<String> grant = http.post("/accounts/acme/grants", "{\"grantId\":\"grant-1\",\"amount\":1000}");
        assertThat(grant.statusCode()).isEqualTo(201);
        assertThat(http.get("/accounts/acme/balance").body()).contains("\"balance\":1000").doesNotContain("E+");

        assertThat(http.post("/models/model-a/rates", "{\"inputPer1000\":2,\"outputPer1000\":6}").statusCode())
                .isEqualTo(201);

        HttpResponse<String> usage = http.post("/usage-events", """
                {"eventId":"evt-1","accountId":"acme","executionId":"run-17","model":"model-a",
                 "inputTokens":12500,"outputTokens":3000}""");
        assertThat(usage.statusCode()).isEqualTo(201);
        assertThat(usage.body()).contains("\"inputPart\":25", "\"outputPart\":18", "\"charge\":43");
        assertThat(http.get("/accounts/acme/balance").body()).contains("\"balance\":957");

        String statement = http.get("/accounts/acme/statement").body();
        assertThat(statement).contains("\"amount\":1000", "\"amount\":-43", "evt-1", "run-17", "model-a")
                .doesNotContain("E+");

        HttpResponse<String> correction = http.post("/usage-events/evt-1/corrections",
                "{\"correctionId\":\"corr-1\",\"amount\":40,\"reason\":\"wrong rate applied\"}");
        assertThat(correction.statusCode()).isEqualTo(201);
        assertThat(http.get("/accounts/acme/balance").body()).contains("\"balance\":960");
        assertThat(http.get("/accounts/acme/statement").body())
                .contains("\"amount\":-43", "\"amount\":3", "wrong rate applied");
    }

    @Test
    void rateHistoryKeepsEveryRate() {
        http.post("/models/model-a/rates", "{\"inputPer1000\":2,\"outputPer1000\":6}");
        http.post("/models/model-a/rates", "{\"inputPer1000\":4,\"outputPer1000\":6}");
        String history = http.get("/models/model-a/rates").body();
        assertThat(history).contains("\"inputPer1000\":2", "\"inputPer1000\":4");
    }
}
