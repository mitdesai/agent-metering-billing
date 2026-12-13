package dev.metering.ledger;

import java.math.BigDecimal;
import java.util.List;

/** Every entry for an account in a stable order, and the balance they add up to (FR-04). */
public record Statement(String accountId, List<StatementLine> lines, BigDecimal balance) {
}
