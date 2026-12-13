package dev.metering.ledger;

import dev.metering.Amounts;
import dev.metering.Ids;
import dev.metering.web.ConflictException;
import dev.metering.web.InvalidRequestException;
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

/** FR-01: grant credit to an account. The first grant creates the account (UC-01). */
@Service
public class GrantService {

    private final AccountRepository accounts;
    private final LedgerRepository ledger;
    private final TransactionTemplate transaction;

    public GrantService(AccountRepository accounts, LedgerRepository ledger, TransactionTemplate transaction) {
        this.accounts = accounts;
        this.ledger = ledger;
        this.transaction = transaction;
    }

    public GrantResult grant(String accountId, String grantId, BigDecimal amount) {
        Ids.require(accountId, "accountId");
        Ids.require(grantId, "grantId");
        Amounts.requirePlaces(amount, Amounts.AMOUNT_PLACES, "amount");
        if (amount.signum() <= 0) {
            throw new InvalidRequestException("amount must be greater than zero.");
        }

        // The repeat rule (decision D19): look for an earlier grant with this ID first.
        Optional<GrantResult> earlier = findEarlier(accountId, grantId, amount);
        if (earlier.isPresent()) {
            return earlier.get();
        }
        try {
            return recordNew(accountId, grantId, amount);
        } catch (DuplicateKeyException | PessimisticLockingFailureException e) {
            // Another request with the same grant ID was recorded first (design review R6).
            return findEarlier(accountId, grantId, amount).orElseThrow(() -> e);
        }
    }

    private GrantResult recordNew(String accountId, String grantId, BigDecimal amount) {
        return transaction.execute(status -> {
            OffsetDateTime now = Clock.now();
            accounts.createIfAbsent(accountId, now);
            ledger.insertGrant(accountId, grantId, amount, now);
            BigDecimal balance = ledger.balance(accountId);
            return new GrantResult(grantId, accountId, Amounts.clean(amount), Amounts.clean(balance), false);
        });
    }

    /** The earlier grant with this ID as a repeat, or a conflict if its details differ. Empty if there is none. */
    private Optional<GrantResult> findEarlier(String accountId, String grantId, BigDecimal amount) {
        Optional<GrantEntry> found = ledger.findGrant(grantId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        GrantEntry original = found.get();
        Map<String, Object> was = new LinkedHashMap<>();
        was.put("accountId", original.accountId());
        was.put("amount", Amounts.clean(original.amount()));
        Map<String, Object> now = new LinkedHashMap<>();
        now.put("accountId", accountId);
        now.put("amount", amount);
        List<String> differing = Repeats.differences(was, now);
        if (!differing.isEmpty()) {
            throw new ConflictException("Grant '" + grantId + "' was already recorded with different details. "
                    + "A grant ID can only be used once.", was, differing);
        }
        BigDecimal balance = ledger.balance(original.accountId());
        return Optional.of(new GrantResult(grantId, original.accountId(), Amounts.clean(original.amount()),
                Amounts.clean(balance), true));
    }
}
