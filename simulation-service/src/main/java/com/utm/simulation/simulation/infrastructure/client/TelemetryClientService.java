package com.utm.simulation.simulation.infrastructure.client;

import com.utm.simulation.simulation.api.viewmodel.client.TelemetryLatestVm;
import com.utm.simulation.simulation.api.viewmodel.client.TelemetryPushVm;

import java.util.List;
import java.util.Optional;

public interface TelemetryClientService {
    void pushTelemetry(TelemetryPushVm telemetry);

    void pushTelemetry(TelemetryPushVm telemetry, String bearerToken);

    default void pushTelemetryBatch(List<TelemetryPushVm> batch, String bearerToken) {
        if (batch == null || batch.isEmpty()) {
            return;
        }
        for (TelemetryPushVm item : batch) {
            if (bearerToken != null && !bearerToken.isBlank()) {
                pushTelemetry(item, bearerToken);
            } else {
                pushTelemetry(item);
            }
        }
    }

    default Optional<TelemetryLatestVm> getLatestFlightTelemetry(String flightId) {
        return Optional.empty();
    }

    default Optional<TelemetryLatestVm> getLatestDroneTelemetry(String droneId) {
        return Optional.empty();
    }

    default boolean supportsBulkActiveTelemetry() {
        return false;
    }

    default Optional<List<TelemetryLatestVm>> getActiveTelemetry() {
        return Optional.empty();
    }
}
