package dev.metering.ledger;

import dev.metering.Amounts;
import dev.metering.Ids;
import dev.metering.web.ConflictException;
import dev.metering.web.InvalidRequestException;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.PessimisticLockingFailureException;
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

    public ChargeResult report(UsageReport incoming) {
        validate(incoming);
        UsageReport report = withTimeInMicros(incoming);

        // The repeat rule (decision D15): look for an earlier report with this event ID first.
        Optional<ChargeResult> earlier = findEarlier(report);
        if (earlier.isPresent()) {
            return earlier.get();
        }
        try {
            return recordNew(report);
        } catch (DuplicateKeyException | PessimisticLockingFailureException e) {
            // Another report with the same event ID was recorded first (design review R6).
            return findEarlier(report).orElseThrow(() -> e);
        }
    }

    private ChargeResult recordNew(UsageReport report) {
        return transaction.execute(status -> {
            Optional<Rate> found = rates.current(report.model());
            if (found.isEmpty()) {
                // Usage for a model with no rate is rejected and records nothing (decision D27).
                throw new InvalidRequestException("No rate is set for model '" + report.model()
                        + "'. Set a rate, then report the event again.");
            }
            Rate rate = found.get();
            OffsetDateTime now = Clock.now();

            BigDecimal inputPart = Amounts.chargePart(report.inputTokens(), rate.inputPer1000());
            BigDecimal outputPart = Amounts.chargePart(report.outputTokens(), rate.outputPer1000());
            // Checked before anything is written, so a rejected report records nothing (invariant 5).
            Amounts.requireFits(inputPart.add(outputPart), "The charge for event '" + report.eventId() + "'");
            accounts.createIfAbsent(report.accountId(), now);
            usageEvents.insert(report, now);
            ledger.insertCharge(report.accountId(), report.eventId(), rate, inputPart, outputPart, now);
            BigDecimal balance = ledger.balance(report.accountId());

            return new ChargeResult(report.eventId(), report.accountId(), report.executionId(), report.model(),
                    report.inputTokens(), report.outputTokens(), rate.id(),
                    Amounts.clean(rate.inputPer1000()), Amounts.clean(rate.outputPer1000()),
                    Amounts.clean(inputPart), Amounts.clean(outputPart),
                    Amounts.clean(inputPart.add(outputPart)), Amounts.clean(balance), false);
        });
    }

    /** The earlier report with this event ID as a repeat, or a conflict if its details differ. */
    private Optional<ChargeResult> findEarlier(UsageReport report) {
        Optional<UsageReport> found = usageEvents.find(report.eventId());
        if (found.isEmpty()) {
            return Optional.empty();
        }
        UsageReport original = found.get();
        Map<String, Object> was = details(original);
        List<String> differing = Repeats.differences(was, details(report));
        if (!differing.isEmpty()) {
            throw new ConflictException("Event '" + report.eventId() + "' was already reported with different "
                    + "details. The first report stands; check the Agent Runtime for a bug.", was, differing);
        }
        ChargeEntry charge = ledger.findCharge(original.eventId()).orElseThrow();
        BigDecimal balance = ledger.balance(original.accountId());
        return Optional.of(new ChargeResult(original.eventId(), original.accountId(), original.executionId(),
                original.model(), original.inputTokens(), original.outputTokens(), charge.rateId(),
                Amounts.clean(charge.inputPer1000()), Amounts.clean(charge.outputPer1000()),
                Amounts.clean(charge.inputPart()), Amounts.clean(charge.outputPart()),
                Amounts.clean(charge.charge()), Amounts.clean(balance), true));
    }

    private static Map<String, Object> details(UsageReport report) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("accountId", report.accountId());
        details.put("executionId", report.executionId());
        details.put("model", report.model());
        details.put("inputTokens", report.inputTokens());
        details.put("outputTokens", report.outputTokens());
        details.put("occurredAt", report.occurredAt());
        return details;
    }

    /** The database keeps times to the microsecond, so compare and store at that precision. */
    private static UsageReport withTimeInMicros(UsageReport report) {
        if (report.occurredAt() == null) {
            return report;
        }
        return new UsageReport(report.eventId(), report.accountId(), report.executionId(), report.model(),
                report.inputTokens(), report.outputTokens(), report.occurredAt().truncatedTo(ChronoUnit.MICROS));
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
