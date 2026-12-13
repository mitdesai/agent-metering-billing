package dev.metering;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.metering.ledger.AccountQueryService;
import dev.metering.ledger.CorrectionResult;
import dev.metering.ledger.CorrectionService;
import dev.metering.ledger.GrantService;
import dev.metering.ledger.RateService;
import dev.metering.ledger.UsageReport;
import dev.metering.ledger.UsageService;
import dev.metering.web.ConflictException;
import dev.metering.web.InvalidRequestException;
import dev.metering.web.NotFoundException;
import java.math.BigDecimal;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

/** FR-05 and decisions D20, D21: a correction is a new entry with a reason; the original stays. */
@SpringBootTest
class CorrectionTest {

    @Autowired JdbcClient jdbc;
    @Autowired GrantService grants;
    @Autowired RateService rates;
    @Autowired UsageService usage;
    @Autowired AccountQueryService accounts;
    @Autowired CorrectionService corrections;

    @BeforeEach
    void workedExampleUpToTheCharge() {
        TestDatabase.clear(jdbc);
        grants.grant("acme", "grant-1", new BigDecimal("1000"));
        rates.setRate("model-a", new BigDecimal("2"), new BigDecimal("6"));
        usage.report(new UsageReport("evt-1", "acme", "run-17", "model-a", 12500L, 3000L, null));
    }

    private CorrectionResult correct(String correctionId, String target, String reason) {
        return corrections.correctCharge("evt-1", correctionId, new BigDecimal(target), reason);
    }

    private void assertRejectedWith(Class<? extends RuntimeException> type, Runnable request) {
        String before = TestDatabase.rowCounts(jdbc);
        assertThatThrownBy(request::run).isInstanceOf(type);
        assertThat(TestDatabase.rowCounts(jdbc)).isEqualTo(before);
    }

    @Test
    void secondCorrectionIsTheDifferenceFromTheCurrentAmount() {
        correct("corr-1", "40", "wrong rate applied");
        CorrectionResult second = correct("corr-2", "38", "volume discount");
        assertThat(second.previousAmount()).isEqualByComparingTo("40");
        assertThat(second.entryAmount()).isEqualByComparingTo("2");
        assertThat(accounts.balance("acme")).isEqualByComparingTo("962");
    }

    @Test
    void grantCorrectionLowersTheBalance() {
        CorrectionResult result = corrections.correctGrant("acme", "grant-1", "corr-g", new BigDecimal("900"),
                "granted too much");
        assertThat(result.entryAmount()).isEqualByComparingTo("-100");
        assertThat(accounts.balance("acme")).isEqualByComparingTo("857");
    }

    @Test
    void correctionToZeroVoidsTheCharge() {
        assertThat(correct("corr-1", "0", "should not have been charged").entryAmount())
                .isEqualByComparingTo("43");
        assertThat(accounts.balance("acme")).isEqualByComparingTo("1000");
    }

    @Test
    void correctionAboveTheOriginalIsAllowed() {
        assertThat(correct("corr-1", "50", "undercharged").entryAmount()).isEqualByComparingTo("-7");
        assertThat(accounts.balance("acme")).isEqualByComparingTo("950");
    }

    @Test
    void identicalRetryIsRepeatEvenAfterALaterCorrection() {
        correct("corr-1", "40", "wrong rate applied");
        correct("corr-2", "38", "volume discount");
        CorrectionResult retry = correct("corr-1", "40.000", "wrong rate applied");
        assertThat(retry.repeat()).isTrue();
        assertThat(accounts.balance("acme")).isEqualByComparingTo("962");
    }

    @Test
    void sameCorrectionIdWithDifferentTargetIs409() {
        correct("corr-1", "40", "wrong rate applied");
        assertRejectedWith(ConflictException.class, () -> correct("corr-1", "39", "wrong rate applied"));
    }

    @Test
    void invalidCorrectionsAreRejected() {
        assertRejectedWith(InvalidRequestException.class, () -> correct("corr-1", "-1", "negative"));
        assertRejectedWith(InvalidRequestException.class, () -> correct("corr-1", "43", "nothing to change"));
        assertRejectedWith(InvalidRequestException.class, () -> correct("corr-1", "40", " "));
        assertRejectedWith(InvalidRequestException.class, () -> correct("corr-1", "40.1234567891", "too precise"));
        assertRejectedWith(NotFoundException.class,
                () -> corrections.correctCharge("evt-x", "corr-1", new BigDecimal("1"), "unknown event"));
        assertRejectedWith(NotFoundException.class,
                () -> corrections.correctGrant("acme", "grant-x", "corr-1", new BigDecimal("1"), "unknown grant"));
        assertRejectedWith(NotFoundException.class,
                () -> corrections.correctGrant("globex", "grant-1", "corr-1", new BigDecimal("1"), "wrong account"));
    }

    @Test
    void reasonLongerThan500CharactersIsRejectedWithAnExplanation() {
        String tooLong = "x".repeat(501);
        assertRejectedWith(InvalidRequestException.class, () -> correct("corr-1", "40", tooLong));
        assertThatThrownBy(() -> correct("corr-1", "40", tooLong))
                .hasMessageContaining("reason is too long");
        assertThat(accounts.balance("acme")).isEqualByComparingTo("957");

        String longestAllowed = "y".repeat(500);
        correct("corr-1", "40", longestAllowed);
        assertThat(accounts.balance("acme")).isEqualByComparingTo("960");
    }

    @Test
    void sameAsCurrentSaysNothingToCorrect() {
        assertThatThrownBy(() -> correct("corr-1", "43", "no change"))
                .hasMessageContaining("nothing to correct");
    }

    @Test
    void parallelCorrectionsEndRight() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        Future<CorrectionResult> a = pool.submit(() -> {
            start.await();
            return correct("corr-a", "40", "first");
        });
        Future<CorrectionResult> b = pool.submit(() -> {
            start.await();
            return correct("corr-b", "38", "second");
        });
        start.countDown();
        CorrectionResult ra = a.get();
        CorrectionResult rb = b.get();
        pool.shutdown();
        // Whichever committed last set the final amount; each entry moved from the amount the other left.
        BigDecimal finalCharge = new BigDecimal("43").subtract(ra.entryAmount()).subtract(rb.entryAmount());
        assertThat(finalCharge.compareTo(new BigDecimal("40")) == 0 || finalCharge.compareTo(new BigDecimal("38")) == 0)
                .as("final charge " + finalCharge).isTrue();
        LedgerInvariantsTest.assertBalanceEqualsStatementSum(accounts, "acme");
    }
}
