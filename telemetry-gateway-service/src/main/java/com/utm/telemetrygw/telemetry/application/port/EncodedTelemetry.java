package com.utm.telemetrygw.telemetry.application.port;

import com.utm.telemetrygw.telemetry.api.viewmodel.TelemetryRecordVm;

import java.util.Objects;

public record EncodedTelemetry(TelemetryRecordVm record, PreEncodedJson payload) {

    public EncodedTelemetry {
        Objects.requireNonNull(record, "record must not be null");
    }

    public static EncodedTelemetry unencoded(TelemetryRecordVm record) {
        return new EncodedTelemetry(record, null);
    }
}
