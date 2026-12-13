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

    @Test
    void toolSeesTheHeaderAccount() {
        try (McpSyncClient client = McpTestClient.connect(port, "acme")) {
            McpSchema.CallToolResult result = McpTestClient.call(client, "whoami", Map.of());
            assertThat(result.isError()).isNotEqualTo(Boolean.TRUE);
            assertThat(McpTestClient.text(result)).contains("acme");
        }
    }

    @Test
    void toolWithoutHeaderGetsPlainError() {
        try (McpSyncClient client = McpTestClient.connect(port, null)) {
            McpSchema.CallToolResult result = McpTestClient.call(client, "whoami", Map.of());
            assertThat(result.isError()).isTrue();
            assertThat(McpTestClient.text(result)).contains("X-Account-Id");
        }
    }
}
