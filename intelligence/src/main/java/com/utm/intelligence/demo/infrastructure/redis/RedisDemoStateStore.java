package com.utm.intelligence.demo.infrastructure.redis;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.intelligence.demo.application.port.DemoStateStore;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

@Component
@Slf4j
public class RedisDemoStateStore implements DemoStateStore {

    public static final String KEY_PREFIX = "utm:safety:foresight:";
    private static final Duration DEFAULT_STATE_TTL = Duration.ofMinutes(15);
    private static final TypeReference<List<String>> LIST_STRING_TYPE = new TypeReference<>() {
    };
    private static final TypeReference<Map<String, String>> MAP_STRING_TYPE = new TypeReference<>() {
    };

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ObjectMapper objectMapper;
    private final Object demoFlightsLock = new Object();
    private final AtomicReference<Long> demoStartedAtMs = new AtomicReference<>(null);
    private final List<String> activeDemoFlightIds = new CopyOnWriteArrayList<>();
    private final Map<String, String> activeDemoDroneHubs = new ConcurrentHashMap<>();

    public RedisDemoStateStore(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider) {
        this.redisTemplateProvider = redisTemplateProvider;
        ObjectMapper resolved = objectMapperProvider != null ? objectMapperProvider.getIfAvailable() : null;
        this.objectMapper = resolved != null ? resolved : CommonJacksonConfig.SHARED_MAPPER;
    }

    public static RedisDemoStateStore inMemory() {
        return new RedisDemoStateStore(null, null);
    }

    public static String demoStartedAtKey() {
        return KEY_PREFIX + "demo:started_at";
    }

    public static String demoFlightsKey() {
        return KEY_PREFIX + "demo:flights";
    }

    public static String demoDronesKey() {
        return KEY_PREFIX + "demo:drones";
    }

    @Override
    public Long getDemoStartedAtMs() {
        Long local = demoStartedAtMs.get();
        if (local != null) {
            return local;
        }
        String raw = readValue(demoStartedAtKey());
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            Long parsed = Long.parseLong(raw.trim());
            demoStartedAtMs.set(parsed);
            return parsed;
        } catch (NumberFormatException ex) {
            log.warn("Ignoring malformed Redis demo started timestamp: {}", ex.getMessage());
            return null;
        }
    }

    @Override
    public void setDemoStartedAtMs(Long startedAtMs) {
        demoStartedAtMs.set(startedAtMs);
        if (startedAtMs == null) {
            deleteKey(demoStartedAtKey());
        } else {
            writeValue(demoStartedAtKey(), Long.toString(startedAtMs));
        }
    }

    @Override
    public List<String> getActiveDemoFlightIds() {
        if (activeDemoFlightIds.isEmpty()) {
            synchronized (demoFlightsLock) {
                if (activeDemoFlightIds.isEmpty()) {
                    List<String> loaded = readTypedJson(demoFlightsKey(), LIST_STRING_TYPE);
                    if (loaded != null && !loaded.isEmpty()) {
                        Set<String> deduped = new LinkedHashSet<>();
                        for (String id : loaded) {
                            if (id != null && !id.isBlank()) {
                                deduped.add(id);
                            }
                        }
                        activeDemoFlightIds.addAll(deduped);
                    }
                }
            }
        }
        return List.copyOf(activeDemoFlightIds);
    }

    @Override
    public void addActiveDemoFlightId(String flightId) {
        if (flightId == null || flightId.isBlank()) {
            return;
        }
        synchronized (demoFlightsLock) {
            if (!activeDemoFlightIds.contains(flightId)) {
                activeDemoFlightIds.add(flightId);
            }
            writeJson(demoFlightsKey(), new ArrayList<>(activeDemoFlightIds));
        }
    }

    @Override
    public void clearActiveDemoFlightIds() {
        synchronized (demoFlightsLock) {
            activeDemoFlightIds.clear();
            deleteKey(demoFlightsKey());
        }
    }

    @Override
    public Map<String, String> getActiveDemoDroneHubs() {
        if (activeDemoDroneHubs.isEmpty()) {
            Map<String, String> loaded = readTypedJson(demoDronesKey(), MAP_STRING_TYPE);
            if (loaded != null && !loaded.isEmpty()) {
                activeDemoDroneHubs.putAll(loaded);
            }
        }
        return new LinkedHashMap<>(activeDemoDroneHubs);
    }

    @Override
    public void putActiveDemoDroneHub(String droneId, String hubId) {
        if (droneId == null || hubId == null) {
            return;
        }
        activeDemoDroneHubs.put(droneId, hubId);
        writeJson(demoDronesKey(), new LinkedHashMap<>(activeDemoDroneHubs));
    }

    @Override
    public void clearActiveDemoDroneHubs() {
        activeDemoDroneHubs.clear();
        deleteKey(demoDronesKey());
    }

    private StringRedisTemplate redis() {
        return redisTemplateProvider != null ? redisTemplateProvider.getIfAvailable() : null;
    }

    private void writeValue(String key, String value) {
        StringRedisTemplate tpl = redis();
        if (tpl == null || value == null) {
            return;
        }
        try {
            tpl.opsForValue().set(key, value, DEFAULT_STATE_TTL);
        } catch (Exception ex) {
            log.warn("Redis demo state write fallback for {}: {}", key, ex.getMessage());
        }
    }

    private void writeJson(String key, Object value) {
        StringRedisTemplate tpl = redis();
        if (tpl == null || value == null) {
            return;
        }
        try {
            tpl.opsForValue().set(key, objectMapper.writeValueAsString(value), DEFAULT_STATE_TTL);
        } catch (Exception ex) {
            log.warn("Redis demo JSON write fallback for {}: {}", key, ex.getMessage());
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
            log.warn("Redis demo value read fallback for {}: {}", key, ex.getMessage());
            return null;
        }
    }

    private <T> T readTypedJson(String key, TypeReference<T> typeRef) {
        String raw = readValue(key);
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(raw, typeRef);
        } catch (Exception ex) {
            log.warn("Redis demo JSON decode fallback for {}: {}", key, ex.getMessage());
            return null;
        }
    }

    private void deleteKey(String key) {
        StringRedisTemplate tpl = redis();
        if (tpl == null) {
            return;
        }
        try {
            tpl.delete(key);
        } catch (Exception ex) {
            log.warn("Redis demo delete fallback for {}: {}", key, ex.getMessage());
        }
    }
}
