package com.utm.flight.service.client;

import com.utm.flight.viewmodel.client.TelemetryBriefVm;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface TelemetryClientService {
    Optional<TelemetryBriefVm> getLatestFlightTelemetry(String flightId);

    default Map<String, TelemetryBriefVm> getActiveTelemetryByFlight() {
        return Collections.emptyMap();
    }

    default List<TelemetryBriefVm> getFlightTrack(String flightId) {
        return List.of();
    }
}


