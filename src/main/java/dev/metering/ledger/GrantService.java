package dev.metering.ledger;

import dev.metering.Amounts;
import dev.metering.Ids;
import dev.metering.web.InvalidRequestException;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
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

        return transaction.execute(status -> {
            OffsetDateTime now = Clock.now();
            accounts.createIfAbsent(accountId, now);
            ledger.insertGrant(accountId, grantId, amount, now);
            BigDecimal balance = ledger.balance(accountId);
            return new GrantResult(grantId, accountId, Amounts.clean(amount), Amounts.clean(balance), false);
        });
    }
}
