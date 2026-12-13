package dev.metering.web;

import java.util.List;
import java.util.Map;

/**
 * The same ID was sent again with different details. Answered with 409, showing the original and the
 * fields that differ; nothing is recorded (decision D15).
 */
public class ConflictException extends RuntimeException {

    private final Map<String, Object> original;
    private final List<String> differingFields;

    public ConflictException(String message, Map<String, Object> original, List<String> differingFields) {
        super(message);
        this.original = original;
        this.differingFields = differingFields;
    }

    public Map<String, Object> original() {
        return original;
    }

    public List<String> differingFields() {
        return differingFields;
    }
}
