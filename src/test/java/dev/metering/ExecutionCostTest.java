package dev.metering;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.metering.ledger.AccountQueryService;
import dev.metering.ledger.CorrectionService;
import dev.metering.ledger.ExecutionCost;
import dev.metering.ledger.ExecutionEvent;
import dev.metering.ledger.GrantService;
import dev.metering.ledger.RateService;
import dev.metering.ledger.UsageReport;
import dev.metering.ledger.UsageService;
import dev.metering.web.NotFoundException;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

/** FR-06 and decision D22: what a run cost and why, with original charges, corrections and the net. */
@SpringBootTest
class ExecutionCostTest {

    @Autowired JdbcClient jdbc;
    @Autowired GrantService grants;
    @Autowired RateService rates;
    @Autowired UsageService usage;
    @Autowired CorrectionService corrections;
    @Autowired AccountQueryService accounts;

    @BeforeEach
    void workedExampleWithCorrection() {
        TestDatabase.clear(jdbc);
        grants.grant("acme", "grant-1", new BigDecimal("1000"));
        rates.setRate("model-a", new BigDecimal("2"), new BigDecimal("6"));
        usage.report(new UsageReport("evt-1", "acme", "run-17", "model-a", 12500L, 3000L, null));
        corrections.correctCharge("evt-1", "corr-1", new BigDecimal("40"), "wrong rate applied");
    }

    @Test
    void executionCostShowsTokensRateChargeCorrectionAndNet() {
        ExecutionCost cost = accounts.executionCost("acme", "run-17");
        assertThat(cost.events()).hasSize(1);
        ExecutionEvent event = cost.events().get(0);
        assertThat(event.eventId()).isEqualTo("evt-1");
        assertThat(event.model()).isEqualTo("model-a");
        assertThat(event.inputTokens()).isEqualTo(12500);
        assertThat(event.outputTokens()).isEqualTo(3000);
        assertThat(event.inputPer1000()).isEqualByComparingTo("2");
        assertThat(event.outputPer1000()).isEqualByComparingTo("6");
        assertThat(event.inputPart()).isEqualByComparingTo("25");
        assertThat(event.outputPart()).isEqualByComparingTo("18");
        assertThat(event.charge()).isEqualByComparingTo("43");
        assertThat(event.arithmetic()).contains("12500 input × 2 / 1000 = 25", "3000 output × 6 / 1000 = 18");
        assertThat(cost.corrections()).hasSize(1);
        assertThat(cost.corrections().get(0).amount()).isEqualByComparingTo("3");
        assertThat(cost.corrections().get(0).reason()).isEqualTo("wrong rate applied");
        assertThat(cost.originalTotal()).isEqualByComparingTo("43");
        assertThat(cost.netCost()).isEqualByComparingTo("40");
    }

    @Test
    void unknownExecutionIsNotFound() {
        assertThatThrownBy(() -> accounts.executionCost("acme", "run-99"))
                .isInstanceOf(NotFoundException.class)
                .hasMessageContaining("No execution 'run-99'");
    }

    @Test
    void sameExecutionIdInAnotherAccountIsADifferentExecution() {
        usage.report(new UsageReport("evt-g", "globex", "run-17", "model-a", 1000L, 0L, null));
        assertThat(accounts.executionCost("globex", "run-17").netCost()).isEqualByComparingTo("2");
        assertThat(accounts.executionCost("acme", "run-17").netCost()).isEqualByComparingTo("40");
    }
}
