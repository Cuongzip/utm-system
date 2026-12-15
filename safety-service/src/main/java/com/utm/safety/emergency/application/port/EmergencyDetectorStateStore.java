package com.utm.safety.emergency.application.port;

import com.utm.safety.emergency.domain.model.EmergencyDomainModels.BatteryWindowSnapshot;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.SensorPersistenceSnapshot;

import java.time.Instant;
import java.util.function.Function;

public interface EmergencyDetectorStateStore {

    SensorPersistenceSnapshot updateSensorPersistence(
            String droneId,
            Function<SensorPersistenceSnapshot, SensorPersistenceSnapshot> updater);

    BatteryWindowSnapshot updateBatteryWindow(
            String droneId,
            Function<BatteryWindowSnapshot, BatteryWindowSnapshot> updater);

    boolean isCooldownActive(String droneId, String cooldownKey, Instant sampleTime, long cooldownSeconds);

    void stampCooldown(String droneId, String cooldownKey, Instant sampleTime, long cooldownSeconds);

    void evictStaleState(Instant now, long windowSeconds, long cooldownSeconds);
}
