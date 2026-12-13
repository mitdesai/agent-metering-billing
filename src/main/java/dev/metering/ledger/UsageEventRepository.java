package dev.metering.ledger;

import java.time.OffsetDateTime;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Usage events are only inserted and read. */
@Repository
public class UsageEventRepository {

    private final JdbcClient jdbc;

    public UsageEventRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(UsageReport report, OffsetDateTime receivedAt) {
        jdbc.sql("""
                insert into usage_event (event_id, account_id, execution_id, model, input_tokens, output_tokens,
                                         occurred_at, received_at)
                values (:eventId, :accountId, :executionId, :model, :input, :output, :occurredAt, :receivedAt)
                """)
                .param("eventId", report.eventId())
                .param("accountId", report.accountId())
                .param("executionId", report.executionId())
                .param("model", report.model())
                .param("input", report.inputTokens())
                .param("output", report.outputTokens())
                .param("occurredAt", report.occurredAt())
                .param("receivedAt", receivedAt)
                .update();
    }
}
