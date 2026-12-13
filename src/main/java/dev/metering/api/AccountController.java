package dev.metering.api;

import dev.metering.ledger.AccountQueryService;
import dev.metering.ledger.ExecutionCost;
import dev.metering.ledger.Statement;
import java.math.BigDecimal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** FR-04: balance and statement. The MCP tools give the same answers from the same service. */
@RestController
public class AccountController {

    record Balance(String accountId, BigDecimal balance) {
    }

    private final AccountQueryService accounts;

    public AccountController(AccountQueryService accounts) {
        this.accounts = accounts;
    }

    @GetMapping("/accounts/{accountId}/balance")
    Balance balance(@PathVariable String accountId) {
        return new Balance(accountId, accounts.balance(accountId));
    }

    @GetMapping("/accounts/{accountId}/statement")
    Statement statement(@PathVariable String accountId) {
        return accounts.statement(accountId);
    }

    @GetMapping("/accounts/{accountId}/executions/{executionId}")
    ExecutionCost executionCost(@PathVariable String accountId, @PathVariable String executionId) {
        return accounts.executionCost(accountId, executionId);
    }
}
