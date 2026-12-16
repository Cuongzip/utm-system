package com.utm.safety.emergency.application.port;

import com.utm.safety.emergency.domain.model.EmergencyDomainModels.BatteryWindowSnapshot;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.MutableBatteryRing;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.SensorPersistenceSnapshot;

import java.time.Instant;
import java.util.function.Function;
import java.util.function.Predicate;

public interface EmergencyDetectorStateStore {

    SensorPersistenceSnapshot updateSensorPersistence(
            String droneId,
            Function<SensorPersistenceSnapshot, SensorPersistenceSnapshot> updater);

    BatteryWindowSnapshot updateBatteryWindow(
            String droneId,
            Function<BatteryWindowSnapshot, BatteryWindowSnapshot> updater);

    @SuppressWarnings("unchecked")
    default <R> R updateBatteryRing(
            String droneId,
            Function<MutableBatteryRing, R> updater,
            Predicate<R> checkpointImmediately) {
        Object[] resultBox = new Object[1];
        updateBatteryWindow(droneId, prev -> {
            MutableBatteryRing ring = MutableBatteryRing.fromSnapshot(prev);
            resultBox[0] = updater.apply(ring);
            return ring.toSnapshot();
        });
        return (R) resultBox[0];
    }

    boolean isCooldownActive(String droneId, String cooldownKey, Instant sampleTime, long cooldownSeconds);

    void stampCooldown(String droneId, String cooldownKey, Instant sampleTime, long cooldownSeconds);

    void evictStaleState(Instant now, long windowSeconds, long cooldownSeconds);
}
