package dev.metering.ledger;

import java.math.BigDecimal;
import java.util.List;

/**
 * What an execution cost and why (FR-06, decision D22): each event's original charge, each correction to those
 * charges, and the net cost, which is what the account paid.
 */
public record ExecutionCost(String accountId, String executionId, List<ExecutionEvent> events,
        List<StatementLine> corrections, BigDecimal originalTotal, BigDecimal netCost) {
}
