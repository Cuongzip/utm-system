package com.utm.safety.emergency.infrastructure.redis;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.safety.emergency.application.port.EmergencyDetectorStateStore;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.BatteryWindowSnapshot;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.MutableBatteryRing;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.SensorPersistenceSnapshot;
import com.utm.starter.config.CommonJacksonConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.function.Predicate;

@Component
@Slf4j
public class RedisEmergencyDetectorStateStore implements EmergencyDetectorStateStore {

    public static final String KEY_PREFIX = "utm:safety:emergency:detector:";
    public static final long DEFAULT_BATTERY_CHECKPOINT_INTERVAL_MS = 2_000L;
    private static final Duration DETECTOR_STATE_TTL = Duration.ofMinutes(10);
    private static final long PERSISTENCE_TTL_REFRESH_SEC = 300L;

    private static final class PersistenceEntry {
        volatile SensorPersistenceSnapshot current;
        volatile SensorPersistenceSnapshot lastPersisted;
        final ReentrantLock ioLock = new ReentrantLock();

        PersistenceEntry(SensorPersistenceSnapshot lastPersisted) {
            this.lastPersisted = lastPersisted;
        }
    }

    private static final class BatteryEntry {
        final MutableBatteryRing ring;
        volatile long lastCheckpointMs;
        volatile long lastPersistedVersion;
        volatile boolean everCheckpointed;
        final ReentrantLock ioLock = new ReentrantLock();

        BatteryEntry(MutableBatteryRing ring, long lastCheckpointMs, long lastPersistedVersion, boolean everCheckpointed) {
            this.ring = ring;
            this.lastCheckpointMs = lastCheckpointMs;
            this.lastPersistedVersion = lastPersistedVersion;
            this.everCheckpointed = everCheckpointed;
        }
    }

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final long batteryCheckpointIntervalMs;

    private final Map<String, BatteryEntry> localBatteryWindows = new ConcurrentHashMap<>();
    private final Map<String, PersistenceEntry> localSensorPersistence = new ConcurrentHashMap<>();
    private final Map<String, Instant> localCooldowns = new ConcurrentHashMap<>();

    public RedisEmergencyDetectorStateStore(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider,
            Clock clock,
            @Value("${utm.emergency.detector.battery-checkpoint-interval-ms:2000}") long batteryCheckpointIntervalMs) {
        this.redisTemplateProvider = redisTemplateProvider;
        ObjectMapper resolved = objectMapperProvider != null ? objectMapperProvider.getIfAvailable() : null;
        this.objectMapper = resolved != null ? resolved : CommonJacksonConfig.SHARED_MAPPER;
        this.clock = clock != null ? clock : Clock.systemUTC();
        this.batteryCheckpointIntervalMs = Math.max(0L, batteryCheckpointIntervalMs);
    }

    public static String batteryKey(String droneId) {
        return KEY_PREFIX + droneId + ":battery";
    }

    public static String persistenceKey(String droneId) {
        return KEY_PREFIX + droneId + ":persistence";
    }

    public static String cooldownKey(String droneId, String alertKey) {
        return KEY_PREFIX + droneId + ":cooldown:" + alertKey;
    }

    @Override
    public SensorPersistenceSnapshot updateSensorPersistence(
            String droneId,
            Function<SensorPersistenceSnapshot, SensorPersistenceSnapshot> updater) {
        PersistenceEntry existing = localSensorPersistence.get(droneId);
        SensorPersistenceSnapshot preloaded = existing == null
                ? readJson(persistenceKey(droneId), SensorPersistenceSnapshot.class)
                : null;
        SensorPersistenceSnapshot[] updatedBox = new SensorPersistenceSnapshot[1];
        PersistenceEntry[] entryToSync = new PersistenceEntry[1];
        boolean[] deleteKey = new boolean[1];

        localSensorPersistence.compute(droneId, (id, entry) -> {
            SensorPersistenceSnapshot base;
            PersistenceEntry target = entry;
            if (target == null) {
                base = preloaded;
                target = new PersistenceEntry(preloaded != null ? preloaded : SensorPersistenceSnapshot.empty());
            } else {
                base = target.current;
            }
            SensorPersistenceSnapshot updated = updater.apply(base);
            updatedBox[0] = updated;
            target.current = updated;
            if (updated == null) {
                if (target.lastPersisted != null && !target.lastPersisted.isClean()) {
                    deleteKey[0] = true;
                }
                return null;
            }
            if (shouldWritePersistence(updated, target.lastPersisted)) {
                entryToSync[0] = target;
            }
            return target;
        });

        if (deleteKey[0]) {
            deleteKey(persistenceKey(droneId));
        } else if (entryToSync[0] != null) {
            flushPersistenceEntry(droneId, entryToSync[0]);
        }
        return updatedBox[0];
    }

    @Override
    public BatteryWindowSnapshot updateBatteryWindow(
            String droneId,
            Function<BatteryWindowSnapshot, BatteryWindowSnapshot> updater) {
        return updateBatteryRing(droneId, ring -> {
            BatteryWindowSnapshot prev = ring.latestEpochSec() == Long.MIN_VALUE ? null : ring.toSnapshot();
            BatteryWindowSnapshot next = updater.apply(prev);
            ring.copyFrom(next);
            return next;
        }, ignored -> false);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <R> R updateBatteryRing(
            String droneId,
            Function<MutableBatteryRing, R> updater,
            Predicate<R> checkpointImmediately) {
        BatteryEntry existing = localBatteryWindows.get(droneId);
        BatteryWindowSnapshot preloaded = existing == null
                ? readJson(batteryKey(droneId), BatteryWindowSnapshot.class)
                : null;
        long nowMs = clock.millis();
        boolean redisPresent = redis() != null;

        Object[] resultBox = new Object[1];
        BatteryEntry[] flushTarget = new BatteryEntry[1];
        BatteryWindowSnapshot[] snapshotToWrite = new BatteryWindowSnapshot[1];
        long[] snapshotVersion = new long[1];

        localBatteryWindows.compute(droneId, (id, entry) -> {
            BatteryEntry target = entry;
            if (target == null) {
                MutableBatteryRing ring = MutableBatteryRing.fromSnapshot(preloaded);
                boolean hydrated = preloaded != null && ring.latestEpochSec() != Long.MIN_VALUE;
                target = new BatteryEntry(ring, hydrated ? nowMs : Long.MIN_VALUE,
                        hydrated ? ring.version() : -1L, hydrated);
            }
            R result = updater.apply(target.ring);
            resultBox[0] = result;
            if (redisPresent && target.ring.latestEpochSec() != Long.MIN_VALUE) {
                boolean immediate = checkpointImmediately != null && checkpointImmediately.test(result);
                boolean dirty = target.ring.version() != target.lastPersistedVersion;
                boolean firstSample = !target.everCheckpointed;
                boolean intervalDue = dirty && (batteryCheckpointIntervalMs == 0L
                        || target.lastCheckpointMs == Long.MIN_VALUE
                        || nowMs < target.lastCheckpointMs
                        || (nowMs - target.lastCheckpointMs) >= batteryCheckpointIntervalMs);
                if (firstSample || (immediate && dirty) || intervalDue) {
                    target.everCheckpointed = true;
                    target.lastCheckpointMs = nowMs;
                    flushTarget[0] = target;
                    snapshotToWrite[0] = target.ring.toSnapshot();
                    snapshotVersion[0] = target.ring.version();
                }
            }
            return target;
        });

        if (snapshotToWrite[0] != null) {
            writeBatteryCheckpoint(droneId, flushTarget[0], snapshotToWrite[0], snapshotVersion[0]);
        }
        return (R) resultBox[0];
    }

    @Override
    public boolean isCooldownActive(String droneId, String alertKey, Instant sampleTime, long cooldownSeconds) {
        Instant lastSent = localCooldowns.get(alertKey);
        if (lastSent == null) {
            String raw = readValue(cooldownKey(droneId, alertKey));
            if (raw != null && !raw.isBlank()) {
                try {
                    lastSent = Instant.parse(raw);
                    localCooldowns.put(alertKey, lastSent);
                } catch (RuntimeException ex) {
                    log.debug("Ignoring malformed cooldown timestamp for {}: {}", alertKey, ex.getMessage());
                }
            }
        }
        return lastSent != null && Duration.between(lastSent, sampleTime).getSeconds() < cooldownSeconds;
    }

    @Override
    public void stampCooldown(String droneId, String alertKey, Instant sampleTime, long cooldownSeconds) {
        localCooldowns.put(alertKey, sampleTime);
        writeValue(cooldownKey(droneId, alertKey), sampleTime.toString(), Duration.ofSeconds(Math.max(1L, cooldownSeconds)));
        flushDirtyBatteryIfPresent(droneId);
    }

    @Override
    public void evictStaleState(Instant now, long windowSeconds, long cooldownSeconds) {
        long staleBatteryEpoch = now.getEpochSecond() - (windowSeconds * 2L);
        localBatteryWindows.entrySet().removeIf(
                e -> e.getValue() == null || e.getValue().ring.latestEpochSec() < staleBatteryEpoch);
        Instant cooldownCutoff = now.minusSeconds(cooldownSeconds);
        localCooldowns.entrySet().removeIf(e -> e.getValue() == null || e.getValue().isBefore(cooldownCutoff));
        long staleSensorEpoch = now.getEpochSecond() - (cooldownSeconds * 2L);
        localSensorPersistence.entrySet().removeIf(
                e -> e.getValue() == null || e.getValue().current == null
                        || e.getValue().current.lastSeenEpochSec() < staleSensorEpoch);
    }

    private void flushDirtyBatteryIfPresent(String droneId) {
        if (redis() == null || !localBatteryWindows.containsKey(droneId)) return;
        long nowMs = clock.millis();
        BatteryEntry[] targetBox = new BatteryEntry[1];
        BatteryWindowSnapshot[] snapBox = new BatteryWindowSnapshot[1];
        long[] verBox = new long[1];
        localBatteryWindows.computeIfPresent(droneId, (id, entry) -> {
            if (entry.ring.latestEpochSec() != Long.MIN_VALUE && entry.ring.version() != entry.lastPersistedVersion) {
                entry.everCheckpointed = true;
                entry.lastCheckpointMs = nowMs;
                targetBox[0] = entry;
                snapBox[0] = entry.ring.toSnapshot();
                verBox[0] = entry.ring.version();
            }
            return entry;
        });
        if (snapBox[0] != null) {
            writeBatteryCheckpoint(droneId, targetBox[0], snapBox[0], verBox[0]);
        }
    }

    private void writeBatteryCheckpoint(
            String droneId, BatteryEntry entry, BatteryWindowSnapshot snapshot, long version) {
        entry.ioLock.lock();
        try {
            if (version <= entry.lastPersistedVersion) {
                return;
            }
            if (writeJson(batteryKey(droneId), snapshot, DETECTOR_STATE_TTL)) {
                entry.lastPersistedVersion = version;
            } else {
                entry.lastCheckpointMs = Long.MIN_VALUE;
            }
        } finally {
            entry.ioLock.unlock();
        }
    }

    private void flushPersistenceEntry(String droneId, PersistenceEntry entry) {
        if (redis() == null) return;
        entry.ioLock.lock();
        try {
            SensorPersistenceSnapshot latest = entry.current;
            if (latest == null) {
                if (entry.lastPersisted != null && !entry.lastPersisted.isClean()) {
                    deleteKey(persistenceKey(droneId));
                    entry.lastPersisted = SensorPersistenceSnapshot.empty();
                }
                return;
            }
            if (!shouldWritePersistence(latest, entry.lastPersisted)) {
                return;
            }
            if (writeJson(persistenceKey(droneId), latest, DETECTOR_STATE_TTL)) {
                entry.lastPersisted = latest;
            }
        } finally {
            entry.ioLock.unlock();
        }
    }

    private static boolean shouldWritePersistence(
            SensorPersistenceSnapshot updated, SensorPersistenceSnapshot lastPersisted) {
        if (updated == null) return lastPersisted != null && !lastPersisted.isClean();
        if (!updated.hasSamePersistenceState(lastPersisted)) return true;
        return !updated.isClean() && lastPersisted != null
                && (updated.lastSeenEpochSec() - lastPersisted.lastSeenEpochSec()) >= PERSISTENCE_TTL_REFRESH_SEC;
    }

    private StringRedisTemplate redis() {
        return redisTemplateProvider != null ? redisTemplateProvider.getIfAvailable() : null;
    }

    private boolean writeJson(String key, Object value, Duration ttl) {
        StringRedisTemplate tpl = redis();
        if (tpl == null || value == null) {
            return true;
        }
        try {
            tpl.opsForValue().set(key, objectMapper.writeValueAsString(value), ttl);
            return true;
        } catch (Exception ex) {
            log.debug("Redis detector write skipped for {}: {}", key, ex.getMessage());
            return false;
        }
    }

    private void deleteKey(String key) {
        StringRedisTemplate tpl = redis();
        if (tpl == null) return;
        try {
            tpl.delete(key);
        } catch (Exception ex) {
            log.debug("Redis detector delete skipped for {}: {}", key, ex.getMessage());
        }
    }

    private <T> T readJson(String key, Class<T> type) {
        String raw = readValue(key);
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(raw, type);
        } catch (Exception ex) {
            log.debug("Redis detector read decode skipped for {}: {}", key, ex.getMessage());
            return null;
        }
    }

    private void writeValue(String key, String value, Duration ttl) {
        StringRedisTemplate tpl = redis();
        if (tpl == null || value == null) {
            return;
        }
        try {
            tpl.opsForValue().set(key, value, ttl);
        } catch (Exception ex) {
            log.debug("Redis detector value write skipped for {}: {}", key, ex.getMessage());
        }
    }

    private String readValue(String key) {
        StringRedisTemplate tpl = redis();
        if (tpl == null) {
            return null;
        }
        try {
            return tpl.opsForValue().get(key);
        } catch (Exception ex) {
            log.debug("Redis detector value read skipped for {}: {}", key, ex.getMessage());
            return null;
        }
    }
}
