package dev.metering;

import dev.metering.ledger.CorrectionService;
import java.math.BigDecimal;

/** Further operations for earlierLedgerRowsNeverChange: corrections to a charge and to a grant. */
class LedgerScenarios {

    static void moreChanges(CorrectionService corrections) {
        corrections.correctCharge("evt-1", "corr-1", new BigDecimal("40"), "wrong rate applied");
        corrections.correctCharge("evt-1", "corr-2", new BigDecimal("38"), "volume discount");
        corrections.correctGrant("acme", "grant-1", "corr-3", new BigDecimal("900"), "granted too much");
    }
}
