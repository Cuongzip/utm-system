package com.utm.telemetrygw.telemetry.domain.policy;

public class InvalidTelemetryValueException extends RuntimeException {

    private final String field;
    private final Object value;

    public InvalidTelemetryValueException(String field, Object value) {
        super("Invalid telemetry value for field '" + field + "': " + value);
        this.field = field;
        this.value = value;
    }

    public String getField() {
        return field;
    }

    public Object getValue() {
        return value;
    }
}
