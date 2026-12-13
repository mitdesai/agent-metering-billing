package dev.metering.ledger;

import java.math.BigDecimal;

/** A recorded correction: what it corrects (an event ID or a grant ID), its target, reason and ledger amount. */
record CorrectionEntry(String accountId, String correctsEventId, String correctsGrantId, BigDecimal targetAmount,
        String reason, BigDecimal amount) {
}
