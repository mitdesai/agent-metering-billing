package dev.metering;

import static org.assertj.core.api.Assertions.assertThat;

import dev.metering.ledger.AccountQueryService;
import dev.metering.ledger.CorrectionService;
import dev.metering.ledger.GrantService;
import dev.metering.ledger.RateService;
import dev.metering.ledger.Statement;
import dev.metering.ledger.StatementLine;
import dev.metering.ledger.UsageReport;
import dev.metering.ledger.UsageService;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The invariants in CLAUDE.md, each checked against the recorded data. */
@SpringBootTest
class LedgerInvariantsTest {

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

    private void report(String eventId, String executionId, long input, long output) {
        usage.report(new UsageReport(eventId, "acme", executionId, "model-a", input, output, null));
    }

    /** Invariant 4: the balance equals what the statement adds up to. */
    static void assertBalanceEqualsStatementSum(AccountQueryService accounts, String accountId) {
        Statement statement = accounts.statement(accountId);
        BigDecimal sum = BigDecimal.ZERO;
        for (StatementLine line : statement.lines()) {
            sum = sum.add(line.amount());
        }
        assertThat(accounts.balance(accountId)).isEqualByComparingTo(sum);
    }

    @Test
    void balanceEqualsStatementSum() {
        grants.grant("acme", "grant-1", new BigDecimal("1000"));
        rates.setRate("model-a", new BigDecimal("2"), new BigDecimal("6"));
        report("evt-1", "run-17", 12500, 3000);
        report("evt-2", "run-18", 777, 333);
        assertBalanceEqualsStatementSum(accounts, "acme");
    }

    @Test
    void manySmallEventsMatchHandCalculation() {
        grants.grant("acme", "grant-1", new BigDecimal("1000"));
        rates.setRate("model-a", new BigDecimal("2"), new BigDecimal("6"));
        for (int i = 0; i < 1000; i++) {
            report("small-" + i, "run-small", 100, 0);
        }
        // 1,000 events of 100 input model tokens at 2 per 1,000: 1,000 x 0.2 = 200 exactly.
        assertThat(accounts.balance("acme")).isEqualByComparingTo("800");
        assertBalanceEqualsStatementSum(accounts, "acme");
    }

    @Test
    void nineDecimalAmountRoundTripsExactly() {
        grants.grant("acme", "grant-1", new BigDecimal("0.123456789"));
        assertThat(accounts.balance("acme")).isEqualByComparingTo("0.123456789");
    }

    @Test
    void chargeCanTakeTheBalanceNegative() {
        grants.grant("acme", "grant-1", new BigDecimal("10"));
        rates.setRate("model-a", new BigDecimal("2"), new BigDecimal("6"));
        report("evt-1", "run-17", 12500, 3000);
        assertThat(accounts.balance("acme")).isEqualByComparingTo("-33");
    }

    @Test
    void rateChangeKeepsEarlierRateAndCharges() {
        grants.grant("acme", "grant-1", new BigDecimal("1000"));
        rates.setRate("model-a", new BigDecimal("2"), new BigDecimal("6"));
        report("evt-a", "run-1", 1000, 0);
        rates.setRate("model-a", new BigDecimal("4"), new BigDecimal("6"));
        report("evt-b", "run-2", 1000, 0);

        assertThat(rates.history("model-a")).hasSize(2);
        assertThat(rates.history("model-a").get(0).inputPer1000()).isEqualByComparingTo("2");
        BigDecimal firstRate = jdbc.sql("select input_per_1000 from ledger_entry where event_id = 'evt-a'")
                .query(BigDecimal.class).single();
        assertThat(firstRate).isEqualByComparingTo("2");
        List<StatementLine> lines = accounts.statement("acme").lines();
        assertThat(lines.get(1).amount()).isEqualByComparingTo("-2");
        assertThat(lines.get(2).amount()).isEqualByComparingTo("-4");
    }

    @Test
    void everyChargeRecomputesFromItsRecordedRate() {
        grants.grant("acme", "grant-1", new BigDecimal("1000"));
        rates.setRate("model-a", new BigDecimal("2.5"), new BigDecimal("6.125"));
        report("evt-1", "run-17", 12500, 3000);
        report("evt-2", "run-18", 1, 7);

        List<Map<String, Object>> charges = jdbc.sql("""
                select l.amount, l.input_per_1000, l.output_per_1000, u.input_tokens, u.output_tokens
                from ledger_entry l join usage_event u on u.event_id = l.event_id
                where l.entry_type = 'CHARGE'
                """).query().listOfRows();
        assertThat(charges).hasSize(2);
        for (Map<String, Object> charge : charges) {
            BigDecimal input = Amounts.chargePart((Long) charge.get("INPUT_TOKENS"), (BigDecimal) charge.get("INPUT_PER_1000"));
            BigDecimal output = Amounts.chargePart((Long) charge.get("OUTPUT_TOKENS"), (BigDecimal) charge.get("OUTPUT_PER_1000"));
            assertThat(((BigDecimal) charge.get("AMOUNT")).negate()).isEqualByComparingTo(input.add(output));
        }
    }

    @Test
    void earlierLedgerRowsNeverChange() {
        grants.grant("acme", "grant-1", new BigDecimal("1000"));
        rates.setRate("model-a", new BigDecimal("2"), new BigDecimal("6"));
        report("evt-1", "run-17", 12500, 3000);
        List<Map<String, Object>> before = jdbc.sql("select * from ledger_entry order by seq").query().listOfRows();

        grants.grant("acme", "grant-2", new BigDecimal("50"));
        rates.setRate("model-a", new BigDecimal("3"), new BigDecimal("6"));
        report("evt-2", "run-18", 1000, 1000);
        LedgerScenarios.moreChanges(corrections);

        List<Map<String, Object>> after = jdbc.sql("select * from ledger_entry order by seq").query().listOfRows();
        assertThat(after.size()).isGreaterThan(before.size());
        assertThat(after.subList(0, before.size())).isEqualTo(before);
        assertBalanceEqualsStatementSum(accounts, "acme");
    }
}
