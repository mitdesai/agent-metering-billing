package dev.metering.mcp;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;
import org.springframework.stereotype.Component;

/** Read-only MCP tools for the Account Owner. The account always comes from the connection (decision D9). */
@Component
public class MeteringTools {

    @McpTool(name = "whoami", description = "Temporary check: returns the account this connection is bound to.")
    public String whoami(McpSyncRequestContext context) {
        return accountOf(context);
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
