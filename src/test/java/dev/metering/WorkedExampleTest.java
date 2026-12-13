package dev.metering;

import static org.assertj.core.api.Assertions.assertThat;

import dev.metering.ledger.AccountQueryService;
import dev.metering.ledger.ChargeResult;
import dev.metering.ledger.CorrectionResult;
import dev.metering.ledger.CorrectionService;
import dev.metering.ledger.GrantResult;
import dev.metering.ledger.GrantService;
import dev.metering.ledger.RateService;
import dev.metering.ledger.Statement;
import dev.metering.ledger.UsageReport;
import dev.metering.ledger.UsageService;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The PRD's worked example, the first acceptance test (CLAUDE.md). */
@SpringBootTest
class WorkedExampleTest {

    @Autowired JdbcClient jdbc;
    @Autowired GrantService grants;
    @Autowired RateService rates;
    @Autowired UsageService usage;
    @Autowired AccountQueryService accounts;
    @Autowired CorrectionService corrections;

    @BeforeEach
    void freshDatabase() {
        TestDatabase.clear(jdbc);
    }

    @Test
    void workedExample() {
        GrantResult grant = grants.grant("acme", "grant-1", new BigDecimal("1000"));
        assertThat(grant.balance()).isEqualByComparingTo("1000");

        rates.setRate("model-a", new BigDecimal("2"), new BigDecimal("6"));

        ChargeResult charge = usage.report(
                new UsageReport("evt-1", "acme", "run-17", "model-a", 12500L, 3000L, null));
        assertThat(charge.inputPart()).isEqualByComparingTo("25");
        assertThat(charge.outputPart()).isEqualByComparingTo("18");
        assertThat(charge.charge()).isEqualByComparingTo("43");
        assertThat(charge.balance()).isEqualByComparingTo("957");
        assertThat(accounts.balance("acme")).isEqualByComparingTo("957");

        Statement statement = accounts.statement("acme");
        assertThat(statement.lines()).hasSize(2);
        assertThat(statement.lines().get(0).type()).isEqualTo("GRANT");
        assertThat(statement.lines().get(0).amount()).isEqualByComparingTo("1000");
        assertThat(statement.lines().get(1).type()).isEqualTo("CHARGE");
        assertThat(statement.lines().get(1).amount()).isEqualByComparingTo("-43");
        assertThat(statement.lines().get(1).eventId()).isEqualTo("evt-1");
        assertThat(statement.lines().get(1).executionId()).isEqualTo("run-17");
        assertThat(statement.lines().get(1).model()).isEqualTo("model-a");
        assertThat(statement.lines().get(1).runningBalance()).isEqualByComparingTo("957");
        assertThat(statement.balance()).isEqualByComparingTo("957");

        CorrectionResult correction = corrections.correctCharge("evt-1", "corr-1", new BigDecimal("40"),
                "wrong rate applied");
        assertThat(correction.entryAmount()).isEqualByComparingTo("3");
        assertThat(correction.balance()).isEqualByComparingTo("960");
        assertThat(accounts.balance("acme")).isEqualByComparingTo("960");

        // Invariant 6: the original charge is still on the statement, unchanged, with the correction beside it.
        Statement corrected = accounts.statement("acme");
        assertThat(corrected.lines()).hasSize(3);
        assertThat(corrected.lines().get(1).amount()).isEqualByComparingTo("-43");
        assertThat(corrected.lines().get(2).type()).isEqualTo("CORRECTION");
        assertThat(corrected.lines().get(2).amount()).isEqualByComparingTo("3");
        assertThat(corrected.lines().get(2).corrects()).isEqualTo("evt-1");
        assertThat(corrected.lines().get(2).reason()).isEqualTo("wrong rate applied");
        assertThat(corrected.balance()).isEqualByComparingTo("960");
    }
}
