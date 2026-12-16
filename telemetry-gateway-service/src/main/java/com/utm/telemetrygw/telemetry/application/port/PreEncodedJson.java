package com.utm.telemetrygw.telemetry.application.port;

import com.fasterxml.jackson.annotation.JsonRawValue;
import com.fasterxml.jackson.annotation.JsonValue;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

public final class PreEncodedJson {

    private final String json;
    private final byte[] utf8Bytes;

    public PreEncodedJson(String json, byte[] utf8Bytes) {
        this.json = Objects.requireNonNull(json, "json must not be null");
        this.utf8Bytes = Objects.requireNonNull(utf8Bytes, "utf8Bytes must not be null");
    }

    public static PreEncodedJson ofUtf8(byte[] utf8Bytes) {
        Objects.requireNonNull(utf8Bytes, "utf8Bytes must not be null");
        return new PreEncodedJson(new String(utf8Bytes, StandardCharsets.UTF_8), utf8Bytes);
    }

    public static PreEncodedJson ofJson(String json) {
        Objects.requireNonNull(json, "json must not be null");
        return new PreEncodedJson(json, json.getBytes(StandardCharsets.UTF_8));
    }

    @JsonValue
    @JsonRawValue
    public String json() {
        return json;
    }

    public byte[] utf8Bytes() {
        return utf8Bytes;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof PreEncodedJson that)) {
            return false;
        }
        return json.equals(that.json);
    }

    @Override
    public int hashCode() {
        return json.hashCode();
    }

    @Override
    public String toString() {
        return json;
    }
}
