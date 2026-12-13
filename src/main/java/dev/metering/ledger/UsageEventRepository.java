package dev.metering.ledger;

import java.time.OffsetDateTime;
import java.util.Optional;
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

    public Optional<UsageReport> find(String eventId) {
        return jdbc.sql("select * from usage_event where event_id = :eventId")
                .param("eventId", eventId)
                .query((row, rowNumber) -> new UsageReport(row.getString("event_id"), row.getString("account_id"),
                        row.getString("execution_id"), row.getString("model"), row.getLong("input_tokens"),
                        row.getLong("output_tokens"), row.getObject("occurred_at", OffsetDateTime.class)))
                .optional();
    }

    /** Locks the usage event's row until the transaction ends, so two corrections to its charge cannot overlap. */
    public Optional<String> lockAndGetAccount(String eventId) {
        return jdbc.sql("select account_id from usage_event where event_id = :eventId for update")
                .param("eventId", eventId)
                .query(String.class)
                .optional();
    }
}
