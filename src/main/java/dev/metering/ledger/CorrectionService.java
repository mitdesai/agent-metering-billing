package dev.metering.ledger;

import dev.metering.Amounts;
import dev.metering.Ids;
import dev.metering.web.ConflictException;
import dev.metering.web.InvalidRequestException;
import dev.metering.web.NotFoundException;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * FR-05: correct a charge or a grant to a target amount, with a reason (decisions D20, D21).
 * A correction is a new ledger entry; the original entry is never changed (invariant 6).
 */
@Service
public class CorrectionService {

    /** The length of the ledger's reason column in schema.sql. */
    static final int REASON_MAX_LENGTH = 500;

    private final UsageEventRepository usageEvents;
    private final LedgerRepository ledger;
    private final TransactionTemplate transaction;

    public CorrectionService(UsageEventRepository usageEvents, LedgerRepository ledger,
            TransactionTemplate transaction) {
        this.usageEvents = usageEvents;
        this.ledger = ledger;
        this.transaction = transaction;
    }

    /** Corrects the charge for a usage event to target. "Correct evt-1 to 40" records +3 on a charge of 43. */
    public CorrectionResult correctCharge(String eventId, String correctionId, BigDecimal target, String reason) {
        Ids.require(eventId, "eventId");
        validate(correctionId, target, reason);
        Optional<CorrectionResult> earlier = findEarlier(correctionId, eventId, null, target, reason);
        if (earlier.isPresent()) {
            return earlier.get();
        }
        try {
            return transaction.execute(status -> {
                String accountId = usageEvents.lockAndGetAccount(eventId)
                        .orElseThrow(() -> new NotFoundException("No usage event '" + eventId + "'."));
                ChargeEntry charge = ledger.findCharge(eventId).orElseThrow();
                // A correction entry of +3 lowers a charge by 3, so the current charge is the original minus them.
                BigDecimal current = charge.charge().subtract(ledger.sumCorrections(eventId, null));
                requireChange(current, target, "The charge for '" + eventId + "'");
                BigDecimal entry = current.subtract(target);
                return record(accountId, correctionId, eventId, null, current, target, reason, entry);
            });
        } catch (DuplicateKeyException | PessimisticLockingFailureException e) {
            return findEarlier(correctionId, eventId, null, target, reason).orElseThrow(() -> e);
        }
    }

    /** Corrects a grant to target. "Correct grant-1 to 900" records -100 on a grant of 1,000. */
    public CorrectionResult correctGrant(String accountId, String grantId, String correctionId, BigDecimal target,
            String reason) {
        Ids.require(accountId, "accountId");
        Ids.require(grantId, "grantId");
        validate(correctionId, target, reason);
        Optional<CorrectionResult> earlier = findEarlier(correctionId, null, grantId, target, reason);
        if (earlier.isPresent()) {
            return earlier.get();
        }
        try {
            return transaction.execute(status -> {
                Optional<GrantEntry> found = ledger.lockGrant(grantId);
                if (found.isEmpty() || !found.get().accountId().equals(accountId)) {
                    throw new NotFoundException("No grant '" + grantId + "' for account '" + accountId + "'.");
                }
                BigDecimal current = found.get().amount().add(ledger.sumCorrections(null, grantId));
                requireChange(current, target, "Grant '" + grantId + "'");
                BigDecimal entry = target.subtract(current);
                return record(accountId, correctionId, null, grantId, current, target, reason, entry);
            });
        } catch (DuplicateKeyException | PessimisticLockingFailureException e) {
            return findEarlier(correctionId, null, grantId, target, reason).orElseThrow(() -> e);
        }
    }

    private CorrectionResult record(String accountId, String correctionId, String eventId, String grantId,
            BigDecimal current, BigDecimal target, String reason, BigDecimal entry) {
        OffsetDateTime now = Clock.now();
        ledger.insertCorrection(accountId, correctionId, eventId, grantId, target, reason, entry, now);
        BigDecimal balance = ledger.balance(accountId);
        String corrects = eventId != null ? eventId : grantId;
        return new CorrectionResult(correctionId, accountId, corrects, Amounts.clean(current),
                Amounts.clean(target), Amounts.clean(entry), reason, Amounts.clean(balance), false);
    }

    /** The earlier correction with this ID as a repeat, or a conflict if its details differ. */
    private Optional<CorrectionResult> findEarlier(String correctionId, String eventId, String grantId,
            BigDecimal target, String reason) {
        Optional<CorrectionEntry> found = ledger.findCorrection(correctionId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        CorrectionEntry original = found.get();
        String originalCorrects = original.correctsEventId() != null
                ? "event " + original.correctsEventId() : "grant " + original.correctsGrantId();
        Map<String, Object> was = new LinkedHashMap<>();
        was.put("corrects", originalCorrects);
        was.put("amount", Amounts.clean(original.targetAmount()));
        was.put("reason", original.reason());
        Map<String, Object> now = new LinkedHashMap<>();
        now.put("corrects", eventId != null ? "event " + eventId : "grant " + grantId);
        now.put("amount", target);
        now.put("reason", reason);
        List<String> differing = Repeats.differences(was, now);
        if (!differing.isEmpty()) {
            throw new ConflictException("Correction '" + correctionId + "' was already recorded with different "
                    + "details. A correction ID can only be used once.", was, differing);
        }
        // For a charge the entry is previous - target; for a grant it is target - previous.
        BigDecimal previous = original.correctsEventId() != null
                ? original.targetAmount().add(original.amount())
                : original.targetAmount().subtract(original.amount());
        String corrects = original.correctsEventId() != null ? original.correctsEventId() : original.correctsGrantId();
        BigDecimal balance = ledger.balance(original.accountId());
        return Optional.of(new CorrectionResult(correctionId, original.accountId(), corrects,
                Amounts.clean(previous), Amounts.clean(original.targetAmount()), Amounts.clean(original.amount()),
                original.reason(), Amounts.clean(balance), true));
    }

    private static void validate(String correctionId, BigDecimal target, String reason) {
        Ids.require(correctionId, "correctionId");
        Amounts.requirePlaces(target, Amounts.AMOUNT_PLACES, "amount");
        if (target.signum() < 0) {
            throw new InvalidRequestException("amount cannot be negative. Correct to 0 to cancel a charge or grant.");
        }
        if (reason == null || reason.isBlank()) {
            throw new InvalidRequestException("reason is required: say why the correction is made.");
        }
        // The reason column holds 500 characters; refuse a longer one here, before the database does (D37).
        if (reason.length() > REASON_MAX_LENGTH) {
            throw new InvalidRequestException("reason is too long: " + reason.length()
                    + " characters, and at most " + REASON_MAX_LENGTH + " are allowed.");
        }
    }

    private static void requireChange(BigDecimal current, BigDecimal target, String what) {
        if (Amounts.same(current, target)) {
            throw new InvalidRequestException(what + " is already " + Amounts.clean(current).toPlainString()
                    + "; nothing to correct.");
        }
    }
}
