package com.utm.connectivity.service;

import com.utm.connectivity.model.DeviceRegistration;
import com.utm.connectivity.model.enumeration.TelemetryMode;
import com.utm.connectivity.viewmodel.telemetry.DeviceTelemetryModeVm;
import com.utm.connectivity.viewmodel.telemetry.TelemetryModeConfigVm;
import com.utm.connectivity.viewmodel.telemetry.TelemetryRateStatsVm;

import java.util.List;

public interface AdaptiveRateService {

    List<TelemetryModeConfigVm> getSupportedModes();

    DeviceTelemetryModeVm getDeviceTelemetryMode(String deviceIdOrKey);

    DeviceTelemetryModeVm setDeviceTelemetryMode(String deviceIdOrKey, TelemetryMode mode, String reason);

    void onDroneModeTransition(String droneId, TelemetryMode targetMode, String reason);

    default void onFlightStarted(String droneId, String flightId, String reason) {
        onDroneModeTransition(droneId, TelemetryMode.NORMAL, reason);
    }

    default void onFlightContingency(String droneId, String flightId, String eventType, String reason) {
        onDroneModeTransition(droneId, TelemetryMode.EMERGENCY, reason);
    }

    default void onFlightEnded(String droneId, String flightId, String eventType, String reason) {
        onDroneModeTransition(droneId, TelemetryMode.IDLE, reason);
    }

    default void onEmergencyCreated(String droneId, String incidentId, String reason) {
        onDroneModeTransition(droneId, TelemetryMode.EMERGENCY, reason);
    }

    default void onEmergencyResolved(String droneId, String incidentId, String reason) {
        onDroneModeTransition(droneId, TelemetryMode.NORMAL, reason);
    }

    TelemetryRateStatsVm getTelemetryStats();

    default TelemetryRateStatsVm getTelemetryStats(List<DeviceRegistration> activeDevices) {
        return getTelemetryStats();
    }
}
