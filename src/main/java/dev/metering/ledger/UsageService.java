package dev.metering.ledger;

import dev.metering.Amounts;
import dev.metering.Ids;
import dev.metering.web.InvalidRequestException;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * FR-03: record a usage event and charge the account for it, at the rate in force when the report
 * arrives (decision D13). The charge is recorded even if the balance goes negative (D12), and the
 * first report for an unknown account creates it (D14).
 */
@Service
public class UsageService {

    private final AccountRepository accounts;
    private final UsageEventRepository usageEvents;
    private final RateRepository rates;
    private final LedgerRepository ledger;
    private final TransactionTemplate transaction;

    public UsageService(AccountRepository accounts, UsageEventRepository usageEvents, RateRepository rates,
            LedgerRepository ledger, TransactionTemplate transaction) {
        this.accounts = accounts;
        this.usageEvents = usageEvents;
        this.rates = rates;
        this.ledger = ledger;
        this.transaction = transaction;
    }

    public ChargeResult report(UsageReport report) {
        validate(report);

        return transaction.execute(status -> {
            Optional<Rate> found = rates.current(report.model());
            if (found.isEmpty()) {
                // Usage for a model with no rate is rejected and records nothing (decision D27).
                throw new InvalidRequestException("No rate is set for model '" + report.model()
                        + "'. Set a rate, then report the event again.");
            }
            Rate rate = found.get();
            OffsetDateTime now = Clock.now();

            accounts.createIfAbsent(report.accountId(), now);
            usageEvents.insert(report, now);
            BigDecimal inputPart = Amounts.chargePart(report.inputTokens(), rate.inputPer1000());
            BigDecimal outputPart = Amounts.chargePart(report.outputTokens(), rate.outputPer1000());
            ledger.insertCharge(report.accountId(), report.eventId(), rate, inputPart, outputPart, now);
            BigDecimal balance = ledger.balance(report.accountId());

            return new ChargeResult(report.eventId(), report.accountId(), report.executionId(), report.model(),
                    report.inputTokens(), report.outputTokens(), rate.id(),
                    Amounts.clean(rate.inputPer1000()), Amounts.clean(rate.outputPer1000()),
                    Amounts.clean(inputPart), Amounts.clean(outputPart),
                    Amounts.clean(inputPart.add(outputPart)), Amounts.clean(balance), false);
        });
    }

    private static void validate(UsageReport report) {
        Ids.require(report.eventId(), "eventId");
        Ids.require(report.accountId(), "accountId");
        Ids.require(report.executionId(), "executionId");
        Ids.require(report.model(), "model");
        requireTokens(report.inputTokens(), "inputTokens");
        requireTokens(report.outputTokens(), "outputTokens");
    }

    private static void requireTokens(Long tokens, String field) {
        if (tokens == null) {
            throw new InvalidRequestException(field + " is required.");
        }
        if (tokens < 0) {
            throw new InvalidRequestException(field + " cannot be negative.");
        }
    }
}
