package dev.metering.ledger;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * One ledger entry on a statement. amount is signed: grants are positive, charges negative.
 * corrects names the charge's event ID or the grant ID a correction applies to.
 */
public record StatementLine(long seq, String type, BigDecimal amount, OffsetDateTime recordedAt,
        String eventId, String executionId, String model, String grantId,
        String correctionId, String corrects, String reason, BigDecimal runningBalance) {
}
