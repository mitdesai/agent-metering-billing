package dev.metering.ledger;

import dev.metering.Amounts;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The repeat rule shared by event, grant and correction IDs (decisions D15, D19, D20): the same ID with the
 * same details is a repeat; with different details it is a conflict.
 */
final class Repeats {

    private Repeats() {
    }

    /** The names of the fields whose values differ. Both maps must have the same keys, in the same order. */
    static List<String> differences(Map<String, Object> original, Map<String, Object> incoming) {
        List<String> differing = new ArrayList<>();
        for (String field : original.keySet()) {
            if (!sameValue(original.get(field), incoming.get(field))) {
                differing.add(field);
            }
        }
        return differing;
    }

    private static boolean sameValue(Object a, Object b) {
        if (a == null || b == null) {
            return a == null && b == null;
        }
        // 1000 and 1000.000000000 are the same amount (design review R1).
        if (a instanceof BigDecimal x && b instanceof BigDecimal y) {
            return Amounts.same(x, y);
        }
        // The same instant written with different offsets is the same time.
        if (a instanceof OffsetDateTime x && b instanceof OffsetDateTime y) {
            return x.isEqual(y);
        }
        return a.equals(b);
    }
}
