package com.utm.telemetrygw.telemetry.application.port;

import com.utm.telemetrygw.telemetry.api.viewmodel.TelemetryRecordVm;

import java.util.ArrayList;
import java.util.List;

public interface TelemetrySideEffectPublisher {

    void publishToKafka(TelemetryRecordVm vm);

    default void publishBatchToKafka(List<EncodedTelemetry> records) {
        if (records == null || records.isEmpty()) {
            return;
        }
        for (EncodedTelemetry encoded : records) {
            if (encoded != null) {
                publishToKafka(encoded.record());
            }
        }
    }

    void broadcastAsync(List<TelemetryRecordVm> vms);

    default void broadcastEncodedAsync(List<EncodedTelemetry> records) {
        if (records == null || records.isEmpty()) {
            return;
        }
        List<TelemetryRecordVm> vms = new ArrayList<>(records.size());
        for (EncodedTelemetry encoded : records) {
            if (encoded != null) {
                vms.add(encoded.record());
            }
        }
        broadcastAsync(vms);
    }

    void shutdown();
}
