package dev.metering.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import dev.metering.TestDatabase;
import dev.metering.ledger.CorrectionService;
import dev.metering.ledger.GrantService;
import dev.metering.ledger.RateService;
import dev.metering.ledger.UsageReport;
import dev.metering.ledger.UsageService;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.spec.McpSchema;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;

/** FR-06 over a real MCP connection. The account comes from the X-Account-Id header (decision D9). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MeteringToolsTest {

    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    @Autowired GrantService grants;
    @Autowired RateService rates;
    @Autowired UsageService usage;
    @Autowired CorrectionService corrections;

    @BeforeEach
    void workedExampleWithCorrection() {
        TestDatabase.clear(jdbc);
        grants.grant("acme", "grant-1", new BigDecimal("1000"));
        rates.setRate("model-a", new BigDecimal("2"), new BigDecimal("6"));
        usage.report(new UsageReport("evt-1", "acme", "run-17", "model-a", 12500L, 3000L, null));
        corrections.correctCharge("evt-1", "corr-1", new BigDecimal("40"), "wrong rate applied");
    }

    private McpSchema.CallToolResult call(String account, String tool, Map<String, Object> arguments) {
        try (McpSyncClient client = McpTestClient.connect(port, account)) {
            return McpTestClient.call(client, tool, arguments);
        }
    }

    @Test
    void toolsAdvertiseThemselvesAsReadOnly() {
        try (McpSyncClient client = McpTestClient.connect(port, "acme")) {
            java.util.List<McpSchema.Tool> tools = client.listTools().tools();
            assertThat(tools).extracting(McpSchema.Tool::name)
                    .containsExactlyInAnyOrder("get_balance", "get_statement", "get_execution_cost");
            for (McpSchema.Tool tool : tools) {
                McpSchema.ToolAnnotations hints = tool.annotations();
                assertThat(hints).as(tool.name()).isNotNull();
                assertThat(hints.readOnlyHint()).as(tool.name() + " readOnly").isTrue();
                assertThat(hints.destructiveHint()).as(tool.name() + " destructive").isFalse();
                assertThat(hints.idempotentHint()).as(tool.name() + " idempotent").isTrue();
                assertThat(hints.openWorldHint()).as(tool.name() + " openWorld").isFalse();
            }
        }
    }

    @Test
    void balanceTool() {
        McpSchema.CallToolResult result = call("acme", "get_balance", Map.of());
        assertThat(result.isError()).isNotEqualTo(Boolean.TRUE);
        assertThat(McpTestClient.text(result)).contains("960");
    }

    @Test
    void statementTool() {
        String text = McpTestClient.text(call("acme", "get_statement", Map.of()));
        assertThat(text).contains("-43", "wrong rate applied", "960");
    }

    @Test
    void executionCostToolExplainsTheCharge() {
        McpSchema.CallToolResult result = call("acme", "get_execution_cost", Map.of("executionId", "run-17"));
        assertThat(result.isError()).isNotEqualTo(Boolean.TRUE);
        assertThat(McpTestClient.text(result)).contains("12500", "3000", "model-a", "43", "wrong rate applied",
                "12500 input × 2 / 1000 = 25");
    }

    @Test
    void unknownExecutionSaysSo() {
        McpSchema.CallToolResult result = call("acme", "get_execution_cost", Map.of("executionId", "run-99"));
        assertThat(result.isError()).isTrue();
        assertThat(McpTestClient.text(result)).contains("No execution 'run-99'");
    }

    @Test
    void toolWithoutHeaderSaysSo() {
        McpSchema.CallToolResult result = call(null, "get_balance", Map.of());
        assertThat(result.isError()).isTrue();
        assertThat(McpTestClient.text(result)).contains("X-Account-Id");
    }

    @Test
    void unknownAccountSaysSo() {
        McpSchema.CallToolResult result = call("acme2", "get_balance", Map.of());
        assertThat(result.isError()).isTrue();
        assertThat(McpTestClient.text(result)).contains("account 'acme2', which does not exist");
    }
}
