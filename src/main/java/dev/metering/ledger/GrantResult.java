package dev.metering.ledger;

import java.math.BigDecimal;

/** A recorded grant and the balance after it. repeat is true when the same grant ID was sent again. */
public record GrantResult(String grantId, String accountId, BigDecimal amount, BigDecimal balance, boolean repeat) {
}
