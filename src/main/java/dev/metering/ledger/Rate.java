package dev.metering.ledger;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** A model's price in tokens per 1,000 model tokens, from the moment it took effect. Never changed once recorded. */
public record Rate(long id, String model, BigDecimal inputPer1000, BigDecimal outputPer1000, OffsetDateTime effectiveFrom) {
}
