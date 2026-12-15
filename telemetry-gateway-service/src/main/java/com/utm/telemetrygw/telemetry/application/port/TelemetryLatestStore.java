package com.utm.telemetrygw.telemetry.application.port;

import com.utm.telemetrygw.telemetry.api.viewmodel.TelemetryRecordVm;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

public interface TelemetryLatestStore {

    void cacheLatestIfNewer(TelemetryRecordVm vm);

    Optional<TelemetryRecordVm> getLatestByDroneId(String droneId);

    Optional<TelemetryRecordVm> getLatestByFlightId(String flightId);

    List<TelemetryRecordVm> getActiveSnapshots(
            ZonedDateTime cutoff,
            Supplier<List<TelemetryRecordVm>> coldHydrationLoader);
}
