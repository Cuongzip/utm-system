package com.utm.emergency.infrastructure.client;

import com.utm.emergency.api.viewmodel.client.TelemetryStreamVm;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

public interface TelemetryClientService {
    Optional<TelemetryStreamVm> getLatestByDroneId(String droneId);

    default List<TelemetryStreamVm> getFlightHistory(String flightId, ZonedDateTime from, ZonedDateTime to) {
        return List.of();
    }

    default List<TelemetryStreamVm> getDroneHistory(String droneId, ZonedDateTime from, ZonedDateTime to) {
        return List.of();
    }
}
