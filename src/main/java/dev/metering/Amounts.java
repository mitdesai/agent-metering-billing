package dev.metering;

import dev.metering.web.InvalidRequestException;
import java.math.BigDecimal;

/**
 * Rules for amounts and rates. Every amount is an exact BigDecimal: never a double, never rounded
 * (invariant 2, decision D10).
 */
public final class Amounts {

    /** A rate may have at most this many decimal places. */
    public static final int RATE_PLACES = 6;

    /** A grant, charge or correction may have at most this many decimal places (6 + 3, see chargePart). */
    public static final int AMOUNT_PLACES = 9;

    /** DECIMAL(38, 9) leaves 29 digits before the decimal point; a larger number cannot be stored. */
    public static final int WHOLE_DIGITS = 29;

    private Amounts() {
    }

    /**
     * The tokens charged for some model tokens at a rate quoted per 1,000 model tokens.
     * Moving the decimal point three places is exact: nothing is rounded.
     */
    public static BigDecimal chargePart(long modelTokens, BigDecimal ratePer1000) {
        return BigDecimal.valueOf(modelTokens).multiply(ratePer1000).movePointLeft(3);
    }

    /** Rejects a missing value, or one with more decimal places than allowed. Trailing zeros do not count. */
    public static void requirePlaces(BigDecimal value, int maxPlaces, String field) {
        if (value == null) {
            throw new InvalidRequestException(field + " is required.");
        }
        if (value.stripTrailingZeros().scale() > maxPlaces) {
            throw new InvalidRequestException(field + " has more than " + maxPlaces
                    + " decimal places. Amounts are never rounded, so send at most " + maxPlaces + ".");
        }
        requireFits(value, field);
    }

    /** Rejects a number with more than 29 digits before the decimal point: the ledger cannot hold it. */
    public static void requireFits(BigDecimal value, String what) {
        BigDecimal stripped = value.stripTrailingZeros();
        int wholeDigits = stripped.precision() - stripped.scale();
        if (wholeDigits > WHOLE_DIGITS) {
            throw new InvalidRequestException(what + " is too large: at most " + WHOLE_DIGITS
                    + " digits before the decimal point.");
        }
    }

    /** True if two amounts are equal in value. 1000 and 1000.000000000 are the same amount. */
    public static boolean same(BigDecimal a, BigDecimal b) {
        return a.compareTo(b) == 0;
    }

    /** The amount without trailing zeros, for showing to callers: 1000, not 1000.000000000. */
    public static BigDecimal clean(BigDecimal value) {
        BigDecimal stripped = value.stripTrailingZeros();
        if (stripped.scale() < 0) {
            return stripped.setScale(0);
        }
        return stripped;
    }
}
