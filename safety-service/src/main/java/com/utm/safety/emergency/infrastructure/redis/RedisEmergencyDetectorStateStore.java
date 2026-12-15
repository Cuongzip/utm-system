package com.utm.safety.emergency.infrastructure.redis;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.safety.emergency.application.port.EmergencyDetectorStateStore;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.BatteryWindowSnapshot;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.SensorPersistenceSnapshot;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

@Component
@Slf4j
public class RedisEmergencyDetectorStateStore implements EmergencyDetectorStateStore {

    public static final String KEY_PREFIX = "utm:safety:emergency:detector:";
    private static final Duration DETECTOR_STATE_TTL = Duration.ofMinutes(10);

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ObjectMapper objectMapper;

    private final Map<String, BatteryWindowSnapshot> localBatteryWindows = new ConcurrentHashMap<>();
    private final Map<String, SensorPersistenceSnapshot> localSensorPersistence = new ConcurrentHashMap<>();
    private final Map<String, Instant> localCooldowns = new ConcurrentHashMap<>();

    public RedisEmergencyDetectorStateStore(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider) {
        this.redisTemplateProvider = redisTemplateProvider;
        ObjectMapper resolved = objectMapperProvider != null ? objectMapperProvider.getIfAvailable() : null;
        this.objectMapper = resolved != null ? resolved : CommonJacksonConfig.SHARED_MAPPER;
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
        SensorPersistenceSnapshot updated = localSensorPersistence.compute(droneId, (id, existing) -> {
            SensorPersistenceSnapshot base = existing != null
                    ? existing
                    : readJson(persistenceKey(id), SensorPersistenceSnapshot.class);
            return updater.apply(base);
        });
        if (updated != null) {
            writeJson(persistenceKey(droneId), updated, DETECTOR_STATE_TTL);
        }
        return updated;
    }

    @Override
    public BatteryWindowSnapshot updateBatteryWindow(
            String droneId,
            Function<BatteryWindowSnapshot, BatteryWindowSnapshot> updater) {
        BatteryWindowSnapshot updated = localBatteryWindows.compute(droneId, (id, existing) -> {
            BatteryWindowSnapshot base = existing != null
                    ? existing
                    : readJson(batteryKey(id), BatteryWindowSnapshot.class);
            return updater.apply(base);
        });
        if (updated != null) {
            writeJson(batteryKey(droneId), updated, DETECTOR_STATE_TTL);
        }
        return updated;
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
    }

    @Override
    public void evictStaleState(Instant now, long windowSeconds, long cooldownSeconds) {
        long staleBatteryEpoch = now.getEpochSecond() - (windowSeconds * 2L);
        localBatteryWindows.entrySet().removeIf(e -> e.getValue() == null || e.getValue().latestEpochSec() < staleBatteryEpoch);
        Instant cooldownCutoff = now.minusSeconds(cooldownSeconds);
        localCooldowns.entrySet().removeIf(e -> e.getValue() == null || e.getValue().isBefore(cooldownCutoff));
        long staleSensorEpoch = now.getEpochSecond() - (cooldownSeconds * 2L);
        localSensorPersistence.entrySet().removeIf(e -> e.getValue() == null || e.getValue().lastSeenEpochSec() < staleSensorEpoch);
    }

    private StringRedisTemplate redis() {
        return redisTemplateProvider != null ? redisTemplateProvider.getIfAvailable() : null;
    }

    private void writeJson(String key, Object value, Duration ttl) {
        StringRedisTemplate tpl = redis();
        if (tpl == null || value == null) {
            return;
        }
        try {
            tpl.opsForValue().set(key, objectMapper.writeValueAsString(value), ttl);
        } catch (Exception ex) {
            log.debug("Redis detector write skipped for {}: {}", key, ex.getMessage());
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
