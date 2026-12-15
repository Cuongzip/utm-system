package com.utm.flightops.flight.infrastructure.client;

import com.utm.flightops.flight.api.viewmodel.client.TelemetryBriefVm;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface TelemetryClientService {
    Optional<TelemetryBriefVm> getLatestFlightTelemetry(String flightId);

    default Optional<TelemetryBriefVm> getLatestDroneTelemetry(String droneId) {
        return Optional.empty();
    }

    default Map<String, TelemetryBriefVm> getActiveTelemetryByFlight() {
        return Collections.emptyMap();
    }

    default List<TelemetryBriefVm> getFlightTrack(String flightId) {
        return List.of();
    }
}


