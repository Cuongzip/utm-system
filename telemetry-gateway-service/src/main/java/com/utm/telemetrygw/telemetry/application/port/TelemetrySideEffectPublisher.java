package com.utm.telemetrygw.telemetry.application.port;

import com.utm.telemetrygw.telemetry.api.viewmodel.TelemetryRecordVm;

import java.util.List;

public interface TelemetrySideEffectPublisher {

    void publishToKafka(TelemetryRecordVm vm);

    void broadcastAsync(List<TelemetryRecordVm> vms);

    void shutdown();
}
