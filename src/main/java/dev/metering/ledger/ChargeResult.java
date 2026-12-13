package dev.metering.ledger;

import java.math.BigDecimal;

/** The charge for one usage event, with everything needed to explain it (invariant 8). */
public record ChargeResult(String eventId, String accountId, String executionId, String model,
        long inputTokens, long outputTokens, long rateId, BigDecimal inputPer1000, BigDecimal outputPer1000,
        BigDecimal inputPart, BigDecimal outputPart, BigDecimal charge, BigDecimal balance, boolean repeat) {
}
