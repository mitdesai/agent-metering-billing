package dev.metering.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.spec.McpSchema;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class McpHeaderTest {

    @LocalServerPort
    int port;

    @org.springframework.beans.factory.annotation.Autowired
    dev.metering.ledger.GrantService grants;

    @Test
    void toolSeesTheHeaderAccount() {
        grants.grant("header-check", "grant-header-check", java.math.BigDecimal.ONE);
        try (McpSyncClient client = McpTestClient.connect(port, "header-check")) {
            McpSchema.CallToolResult result = McpTestClient.call(client, "get_balance", Map.of());
            assertThat(result.isError()).isNotEqualTo(Boolean.TRUE);
            assertThat(McpTestClient.text(result)).contains("balance");
        }
    }

    @Test
    void toolWithoutHeaderGetsPlainError() {
        try (McpSyncClient client = McpTestClient.connect(port, null)) {
            McpSchema.CallToolResult result = McpTestClient.call(client, "get_balance", Map.of());
            assertThat(result.isError()).isTrue();
            assertThat(McpTestClient.text(result)).contains("X-Account-Id");
        }
    }
}
