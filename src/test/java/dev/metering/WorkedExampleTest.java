package dev.metering;

import static org.assertj.core.api.Assertions.assertThat;

import dev.metering.ledger.AccountQueryService;
import dev.metering.ledger.ChargeResult;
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
    }
}
