package dev.metering.ledger;

import java.math.BigDecimal;

/**
 * A recorded correction. corrects is the event ID of the charge or the grant ID. previousAmount and targetAmount
 * are the charge or grant before and after; entryAmount is the signed ledger entry that moves the balance.
 */
public record CorrectionResult(String correctionId, String accountId, String corrects, BigDecimal previousAmount,
        BigDecimal targetAmount, BigDecimal entryAmount, String reason, BigDecimal balance, boolean repeat) {
}
