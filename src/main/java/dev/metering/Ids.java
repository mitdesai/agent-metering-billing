package dev.metering;

import dev.metering.web.InvalidRequestException;
import java.util.regex.Pattern;

/** The rule for every ID: account, event, grant, correction, execution and model. */
public final class Ids {

    private static final Pattern ALLOWED = Pattern.compile("[A-Za-z0-9._:-]{1,100}");

    private Ids() {
    }

    public static void require(String value, String field) {
        if (value == null || value.isEmpty()) {
            throw new InvalidRequestException(field + " is required.");
        }
        if (!ALLOWED.matcher(value).matches()) {
            throw new InvalidRequestException(field + " '" + value
                    + "' is not valid: use 1 to 100 letters, digits, '.', '_', '-' or ':'.");
        }
    }
}
