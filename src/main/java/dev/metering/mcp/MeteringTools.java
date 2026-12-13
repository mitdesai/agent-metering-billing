package dev.metering.mcp;

import dev.metering.ledger.AccountQueryService;
import dev.metering.ledger.ExecutionCost;
import dev.metering.ledger.Statement;
import java.math.BigDecimal;
import java.util.Map;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;
import org.springframework.stereotype.Component;

/**
 * Read-only MCP tools for the Account Owner (FR-06, decision D9). None takes an account: it always comes from
 * the connection's X-Account-Id header, so an assistant only ever sees one account. Each tool tells clients it only
 * reads, changes nothing and reaches nothing outside this service, so they need not ask before calling it.
 */
@Component
public class MeteringTools {

    private final AccountQueryService accounts;

    public MeteringTools(AccountQueryService accounts) {
        this.accounts = accounts;
    }

    @McpTool(name = "get_balance",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false),
            description = "The current token balance of this connection's account.")
    public Map<String, Object> getBalance(McpSyncRequestContext context) {
        String accountId = knownAccountOf(context);
        BigDecimal balance = accounts.balance(accountId);
        return Map.of("accountId", accountId, "balance", balance);
    }

    @McpTool(name = "get_statement",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false),
            description = "Every grant, charge and correction on this connection's account, oldest first, with "
                    + "reasons for corrections and a running balance. Use it to explain why the balance moved.")
    public Statement getStatement(McpSyncRequestContext context) {
        return accounts.statement(knownAccountOf(context));
    }

    @McpTool(name = "get_execution_cost",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false),
            description = "What one agent run (execution) cost and why: each usage event with its model, input "
                    + "and output model tokens, the rate used and the arithmetic of the charge, any corrections "
                    + "with their reasons, and the net cost. Use it for questions like 'why did our balance drop "
                    + "after run-17?'.")
    public ExecutionCost getExecutionCost(McpSyncRequestContext context,
            @McpToolParam(description = "The execution ID, for example run-17.", required = true) String executionId) {
        return accounts.executionCost(knownAccountOf(context), executionId);
    }

    /** The account this connection is bound to, which must exist. */
    private String knownAccountOf(McpSyncRequestContext context) {
        String accountId = accountOf(context);
        if (!accounts.exists(accountId)) {
            throw new IllegalArgumentException("This connection is for account '" + accountId
                    + "', which does not exist.");
        }
        return accountId;
    }

    /** The account this MCP connection is bound to, from the X-Account-Id header. */
    static String accountOf(McpSyncRequestContext context) {
        Object accountId = context.transportContext().get(AccountHeaderConfig.CONTEXT_KEY);
        if (accountId == null) {
            throw new IllegalArgumentException("This connection has no account. Add the header "
                    + AccountHeaderConfig.HEADER + " with your account ID to the MCP server settings.");
        }
        return accountId.toString();
    }
}
