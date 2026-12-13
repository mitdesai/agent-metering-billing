package dev.metering.ledger;

import java.math.BigDecimal;

/** A recorded grant: its account and its original amount. */
record GrantEntry(String accountId, BigDecimal amount) {
}
