package com.utm.safety.emergency.infrastructure.client;

import com.utm.contracts.common.DegradedData;
import com.utm.safety.emergency.api.viewmodel.client.TelemetryStreamVm;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

public interface TelemetryClientService {
    Optional<TelemetryStreamVm> getLatestByDroneId(String droneId);

    default DegradedData<Optional<TelemetryStreamVm>> fetchLatestByDroneId(String droneId) {
        return DegradedData.live(getLatestByDroneId(droneId));
    }

    default List<TelemetryStreamVm> getFlightHistory(String flightId, ZonedDateTime from, ZonedDateTime to) {
        return List.of();
    }

    default DegradedData<List<TelemetryStreamVm>> fetchFlightHistory(String flightId, ZonedDateTime from, ZonedDateTime to) {
        List<TelemetryStreamVm> history = getFlightHistory(flightId, from, to);
        return DegradedData.live(history != null ? history : List.of());
    }

    default List<TelemetryStreamVm> getDroneHistory(String droneId, ZonedDateTime from, ZonedDateTime to) {
        return List.of();
    }

    default DegradedData<List<TelemetryStreamVm>> fetchDroneHistory(String droneId, ZonedDateTime from, ZonedDateTime to) {
        List<TelemetryStreamVm> history = getDroneHistory(droneId, from, to);
        return DegradedData.live(history != null ? history : List.of());
    }
}
