package dev.metering.ledger;

import java.math.BigDecimal;

/** The recorded charge for one usage event: the rate used and the parts. charge is positive here. */
record ChargeEntry(long rateId, BigDecimal inputPer1000, BigDecimal outputPer1000,
        BigDecimal inputPart, BigDecimal outputPart, BigDecimal charge) {
}
