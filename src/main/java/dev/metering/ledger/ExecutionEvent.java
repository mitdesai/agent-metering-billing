package dev.metering.ledger;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** One usage event of an execution, with the rate used and the arithmetic that gives its charge (invariant 8). */
public record ExecutionEvent(String eventId, String model, long inputTokens, long outputTokens,
        BigDecimal inputPer1000, BigDecimal outputPer1000, BigDecimal inputPart, BigDecimal outputPart,
        BigDecimal charge, OffsetDateTime occurredAt, OffsetDateTime receivedAt, String arithmetic) {
}
