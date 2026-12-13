package dev.metering;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.metering.ledger.AccountQueryService;
import dev.metering.ledger.ChargeResult;
import dev.metering.ledger.GrantResult;
import dev.metering.ledger.GrantService;
import dev.metering.ledger.RateService;
import dev.metering.ledger.UsageReport;
import dev.metering.ledger.UsageService;
import dev.metering.web.ConflictException;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;

/** One charge per event ID (invariant 3), and the same rule for grant IDs (decisions D15, D16, D19). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RepeatTest {

    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    @Autowired GrantService grants;
    @Autowired RateService rates;
    @Autowired UsageService usage;
    @Autowired AccountQueryService accounts;

    static final UsageReport EVT_1 = new UsageReport("evt-1", "acme", "run-17", "model-a", 12500L, 3000L, null);

    @BeforeEach
    void seed() {
        TestDatabase.clear(jdbc);
        grants.grant("acme", "grant-1", new BigDecimal("1000"));
        rates.setRate("model-a", new BigDecimal("2"), new BigDecimal("6"));
    }

    private long chargeRows(String eventId) {
        return jdbc.sql("select count(*) from ledger_entry where event_id = :e").param("e", eventId)
                .query(Long.class).single();
    }

    @Test
    void identicalUsageRetryIsRepeat() {
        ChargeResult first = usage.report(EVT_1);
        ChargeResult second = usage.report(EVT_1);
        assertThat(first.repeat()).isFalse();
        assertThat(second.repeat()).isTrue();
        assertThat(second.charge()).isEqualByComparingTo("43");
        assertThat(accounts.balance("acme")).isEqualByComparingTo("957");
        assertThat(chargeRows("evt-1")).isEqualTo(1);
    }

    @Test
    void identicalRetryAfterReadBackIsRepeatNotConflict() {
        GrantResult again = grants.grant("acme", "grant-1", new BigDecimal("1000.000000000"));
        assertThat(again.repeat()).isTrue();
        assertThat(accounts.balance("acme")).isEqualByComparingTo("1000");
    }

    @Test
    void retryWithSameOccurredAtInAnotherOffsetIsRepeat() {
        usage.report(new UsageReport("evt-t", "acme", "run-1", "model-a", 1L, 1L,
                OffsetDateTime.parse("2026-12-12T10:00:00+02:00")));
        ChargeResult again = usage.report(new UsageReport("evt-t", "acme", "run-1", "model-a", 1L, 1L,
                OffsetDateTime.parse("2026-12-12T08:00:00Z")));
        assertThat(again.repeat()).isTrue();
    }

    @Test
    void usageRetryWithDifferentTokensIs409() {
        usage.report(EVT_1);
        String before = TestDatabase.rowCounts(jdbc);
        assertThatThrownBy(() -> usage.report(
                new UsageReport("evt-1", "acme", "run-17", "model-a", 13000L, 3000L, null)))
                .isInstanceOfSatisfying(ConflictException.class,
                        e -> assertThat(e.differingFields()).containsExactly("inputTokens"));
        assertThat(TestDatabase.rowCounts(jdbc)).isEqualTo(before);
    }

    @Test
    void sameEventIdOnAnotherAccountIs409() {
        usage.report(EVT_1);
        assertThatThrownBy(() -> usage.report(
                new UsageReport("evt-1", "globex", "run-17", "model-a", 12500L, 3000L, null)))
                .isInstanceOfSatisfying(ConflictException.class,
                        e -> assertThat(e.differingFields()).contains("accountId"));
    }

    @Test
    void grantRetryWithDifferentAmountIs409() {
        assertThatThrownBy(() -> grants.grant("acme", "grant-1", new BigDecimal("900")))
                .isInstanceOfSatisfying(ConflictException.class,
                        e -> assertThat(e.differingFields()).containsExactly("amount"));
        assertThat(accounts.balance("acme")).isEqualByComparingTo("1000");
    }

    @Test
    void parallelRetriesOnNewAccountChargeOnce() throws Exception {
        UsageReport report = new UsageReport("evt-p", "newco", "run-1", "model-a", 12500L, 3000L, null);
        int threads = 8;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<ChargeResult>> results = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            results.add(pool.submit(() -> {
                start.await();
                return usage.report(report);
            }));
        }
        start.countDown();
        int repeats = 0;
        for (Future<ChargeResult> result : results) {
            if (result.get().repeat()) {
                repeats++;
            }
        }
        pool.shutdown();
        assertThat(repeats).isEqualTo(threads - 1);
        assertThat(chargeRows("evt-p")).isEqualTo(1);
        assertThat(accounts.balance("newco")).isEqualByComparingTo("-43");
    }

    @Test
    void retryReturns200AndConflictReturns409() {
        Http http = new Http(port);
        String body = """
                {"eventId":"evt-h","accountId":"acme","executionId":"run-1","model":"model-a",
                 "inputTokens":1000,"outputTokens":0}""";
        assertThat(http.post("/usage-events", body).statusCode()).isEqualTo(201);
        assertThat(http.post("/usage-events", body).statusCode()).isEqualTo(200);
        var conflict = http.post("/usage-events", body.replace("1000", "2000"));
        assertThat(conflict.statusCode()).isEqualTo(409);
        assertThat(conflict.body()).contains("inputTokens", "\"original\"");
        assertThat(http.post("/accounts/acme/grants", "{\"grantId\":\"grant-1\",\"amount\":1000}").statusCode())
                .isEqualTo(200);
    }
}
