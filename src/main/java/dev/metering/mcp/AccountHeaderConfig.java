package dev.metering.mcp;

import io.modelcontextprotocol.common.McpTransportContext;
import java.util.HashMap;
import java.util.Map;
import org.springframework.ai.mcp.customizer.McpServerCustomizer;
import org.springframework.ai.mcp.server.webmvc.transport.WebMvcStreamableServerTransportProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Binds each MCP request to one account: the value of the X-Account-Id header is copied into the
 * MCP transport context, where the tools read it (decision D9). The header is trusted, not checked;
 * authentication is out of scope for Phase 1.
 */
@Configuration
public class AccountHeaderConfig {

    public static final String HEADER = "X-Account-Id";
    public static final String CONTEXT_KEY = "accountId";

    @Bean
    McpServerCustomizer<WebMvcStreamableServerTransportProvider.Builder> accountHeaderCustomizer() {
        return builder -> builder.contextExtractor(request -> {
            Map<String, Object> values = new HashMap<>();
            String accountId = request.headers().firstHeader(HEADER);
            if (accountId != null && !accountId.isBlank()) {
                values.put(CONTEXT_KEY, accountId.trim());
            }
            return McpTransportContext.create(values);
        });
    }
}
