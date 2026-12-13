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

    /**
     * What an execution cost and why: each event's charge with its arithmetic, each correction, and the net
     * (decision D22). An execution is the usage events with that ID in this account (decision D23).
     */
    public ExecutionCost executionCost(String accountId, String executionId) {
        requireAccount(accountId);
        Ids.require(executionId, "executionId");
        List<ExecutionEvent> found = ledger.executionEvents(accountId, executionId);
        if (found.isEmpty()) {
            throw new NotFoundException("No execution '" + executionId + "' for account '" + accountId + "'.");
        }

        List<ExecutionEvent> events = new ArrayList<>();
        BigDecimal originalTotal = BigDecimal.ZERO;
        for (ExecutionEvent event : found) {
            originalTotal = originalTotal.add(event.charge());
            events.add(explained(event));
        }

        List<StatementLine> corrections = new ArrayList<>();
        BigDecimal correctionTotal = BigDecimal.ZERO;
        for (StatementLine correction : ledger.executionCorrections(accountId, executionId)) {
            correctionTotal = correctionTotal.add(correction.amount());
            corrections.add(new StatementLine(correction.seq(), correction.type(), Amounts.clean(correction.amount()),
                    correction.recordedAt(), correction.eventId(), correction.executionId(), correction.model(),
                    correction.grantId(), correction.correctionId(), correction.corrects(), correction.reason(), null));
        }

        // A correction entry of +3 gives 3 back, so it lowers the cost.
        BigDecimal netCost = originalTotal.subtract(correctionTotal);
        return new ExecutionCost(accountId, executionId, events, corrections, Amounts.clean(originalTotal),
                Amounts.clean(netCost));
    }

    public boolean exists(String accountId) {
        return accounts.exists(accountId);
    }

    /** The event with clean amounts and its arithmetic written out, so an assistant reads it rather than computes it. */
    private static ExecutionEvent explained(ExecutionEvent event) {
        String arithmetic = event.inputTokens() + " input × " + plain(event.inputPer1000()) + " / 1000 = "
                + plain(event.inputPart()) + "; " + event.outputTokens() + " output × " + plain(event.outputPer1000())
                + " / 1000 = " + plain(event.outputPart()) + "; charge " + plain(event.charge());
        return new ExecutionEvent(event.eventId(), event.model(), event.inputTokens(), event.outputTokens(),
                Amounts.clean(event.inputPer1000()), Amounts.clean(event.outputPer1000()),
                Amounts.clean(event.inputPart()), Amounts.clean(event.outputPart()), Amounts.clean(event.charge()),
                event.occurredAt(), event.receivedAt(), arithmetic);
    }

    private static String plain(BigDecimal value) {
        return Amounts.clean(value).toPlainString();
    }

    private void requireAccount(String accountId) {
        Ids.require(accountId, "accountId");
        if (!accounts.exists(accountId)) {
            throw new NotFoundException("No account '" + accountId + "'.");
        }
    }
}
