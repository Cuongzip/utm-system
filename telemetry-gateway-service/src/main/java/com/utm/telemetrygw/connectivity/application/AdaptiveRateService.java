package com.utm.telemetrygw.connectivity.application;

import com.utm.telemetrygw.connectivity.api.viewmodel.telemetry.DeviceTelemetryModeVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.telemetry.TelemetryModeConfigVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.telemetry.TelemetryRateStatsVm;
import com.utm.telemetrygw.connectivity.domain.model.TelemetryMode;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceRegistration;

import java.util.List;

public interface AdaptiveRateService {

    List<TelemetryModeConfigVm> getSupportedModes();

    DeviceTelemetryModeVm getDeviceTelemetryMode(String deviceIdOrKey);

    DeviceTelemetryModeVm setDeviceTelemetryMode(String deviceIdOrKey, TelemetryMode mode, String reason);

    void onFlightStarted(String droneId, String flightId, String reason);

    void onFlightContingency(String droneId, String flightId, String eventType, String reason);

    void onFlightEnded(String droneId, String flightId, String eventType, String reason);

    void onEmergencyCreated(String droneId, String incidentId, String reason);

    void onEmergencyResolved(String droneId, String incidentId, String reason);

    void onDroneModeTransition(String droneId, TelemetryMode targetMode, String reason);

    TelemetryRateStatsVm getTelemetryStats();

    TelemetryRateStatsVm getTelemetryStats(List<DeviceRegistration> activeDevices);
}
