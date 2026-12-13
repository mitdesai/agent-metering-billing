package dev.metering.ledger;

import dev.metering.Amounts;
import dev.metering.Ids;
import dev.metering.web.NotFoundException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

/** FR-04 and FR-06: what an account owner can read. Shared by the REST API and the MCP tools. */
@Service
public class AccountQueryService {

    private final AccountRepository accounts;
    private final LedgerRepository ledger;

    public AccountQueryService(AccountRepository accounts, LedgerRepository ledger) {
        this.accounts = accounts;
        this.ledger = ledger;
    }

    public BigDecimal balance(String accountId) {
        requireAccount(accountId);
        return Amounts.clean(ledger.balance(accountId));
    }

    /** Every entry in order, with a running balance added up in a plain loop. */
    public Statement statement(String accountId) {
        requireAccount(accountId);
        List<StatementLine> lines = new ArrayList<>();
        BigDecimal running = BigDecimal.ZERO;
        for (StatementLine entry : ledger.entries(accountId)) {
            running = running.add(entry.amount());
            lines.add(new StatementLine(entry.seq(), entry.type(), Amounts.clean(entry.amount()),
                    entry.recordedAt(), entry.eventId(), entry.executionId(), entry.model(), entry.grantId(),
                    entry.correctionId(), entry.corrects(), entry.reason(), Amounts.clean(running)));
        }
        return new Statement(accountId, lines, Amounts.clean(running));
    }

    private void requireAccount(String accountId) {
        Ids.require(accountId, "accountId");
        if (!accounts.exists(accountId)) {
            throw new NotFoundException("No account '" + accountId + "'.");
        }
    }
}
