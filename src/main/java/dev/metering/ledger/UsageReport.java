package dev.metering.ledger;

import java.time.OffsetDateTime;

/** A usage event as the Agent Runtime reports it. occurredAt is optional and not used for pricing (decision D13). */
public record UsageReport(String eventId, String accountId, String executionId, String model,
        Long inputTokens, Long outputTokens, OffsetDateTime occurredAt) {
}
