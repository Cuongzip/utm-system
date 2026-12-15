package com.utm.safety.conflict.infrastructure.client;

import com.utm.safety.conflict.api.viewmodel.client.TelemetryBriefVm;
import com.utm.contracts.common.DegradedData;

import java.util.Map;
import java.util.Optional;

public interface ConflictTelemetryClient {

    Map<String, TelemetryBriefVm> getActiveTelemetryByFlight();

    TelemetryBriefVm getLatestTelemetry(String flightId);

    default DegradedData<Map<String, TelemetryBriefVm>> fetchActiveTelemetryByFlight() {
        Map<String, TelemetryBriefVm> res = getActiveTelemetryByFlight();
        return DegradedData.live(res != null ? res : Map.of());
    }

    default DegradedData<Optional<TelemetryBriefVm>> fetchLatestTelemetry(String flightId) {
        return DegradedData.live(Optional.ofNullable(getLatestTelemetry(flightId)));
    }
}
