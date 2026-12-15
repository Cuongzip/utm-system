package com.utm.safety.foresight.infrastructure.redis;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.safety.foresight.application.port.ForesightStateStore;
import com.utm.safety.foresight.domain.model.ForesightConstants;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.ActiveManeuverOverride;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.AutoResolutionRecord;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.CachedAiIntent;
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
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

@Component
@Slf4j
public class RedisForesightStateStore implements ForesightStateStore {

    public static final String KEY_PREFIX = "utm:safety:foresight:";
    private static final Duration DEFAULT_STATE_TTL = Duration.ofMinutes(15);
    private static final TypeReference<List<String>> LIST_STRING_TYPE = new TypeReference<>() {
    };
    private static final TypeReference<Map<String, String>> MAP_STRING_TYPE = new TypeReference<>() {
    };

    private final RedisKeyValueCodec codec;
    private final Object demoFlightsLock = new Object();
    private final AtomicReference<Long> demoStartedAtMs = new AtomicReference<>(null);
    private final List<String> activeDemoFlightIds = new CopyOnWriteArrayList<>();
    private final Map<String, String> activeDemoDroneHubs = new ConcurrentHashMap<>();
    private final Map<String, ActiveManeuverOverride> maneuverOverrides = new ConcurrentHashMap<>();
    private final Map<String, Integer> armedClearPollCounts = new ConcurrentHashMap<>();
    private final Map<String, Long> conflictCooldowns = new ConcurrentHashMap<>();
    private final Map<String, CachedAiIntent> cachedAiIntents = new ConcurrentHashMap<>();
    private final AtomicReference<AutoResolutionRecord> lastAutoResolution = new AtomicReference<>(null);

    public RedisForesightStateStore(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider) {
        this.codec = new RedisKeyValueCodec(redisTemplateProvider, objectMapperProvider);
    }

    public static RedisForesightStateStore inMemory() { return new RedisForesightStateStore(null, null); }
    public static String demoStartedAtKey() { return KEY_PREFIX + "demo:started_at"; }
    public static String demoFlightsKey() { return KEY_PREFIX + "demo:flights"; }
    public static String demoDronesKey() { return KEY_PREFIX + "demo:drones"; }
    public static String overrideKey(String objectId) { return KEY_PREFIX + "override:" + objectId; }
    public static String overrideIndexKey() { return KEY_PREFIX + "override:index"; }
    public static String armedClearKey(String objectId) { return KEY_PREFIX + "armed_clear:" + objectId; }
    public static String armedClearIndexKey() { return KEY_PREFIX + "armed_clear:index"; }
    public static String cooldownKey(String conflictId) { return KEY_PREFIX + "cooldown:" + conflictId; }
    public static String cooldownIndexKey() { return KEY_PREFIX + "cooldown:index"; }
    public static String aiIntentKey(String conflictId) { return KEY_PREFIX + "ai_intent:" + conflictId; }
    public static String aiIntentIndexKey() { return KEY_PREFIX + "ai_intent:index"; }
    public static String lastAutoResolutionKey() { return KEY_PREFIX + "last_auto_resolution"; }

    @Override
    public Long getDemoStartedAtMs() {
        Optional<String> fromRedis = codec.readOptionalValue(demoStartedAtKey());
        if (fromRedis == null) return demoStartedAtMs.get();
        String raw = fromRedis.orElse(null);
        if (raw == null || raw.isBlank()) { demoStartedAtMs.set(null); return null; }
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
        if (startedAtMs == null) codec.deleteKey(demoStartedAtKey());
        else codec.writeValue(demoStartedAtKey(), Long.toString(startedAtMs), DEFAULT_STATE_TTL);
    }

    @Override
    public List<String> getActiveDemoFlightIds() {
        Optional<String> fromRedis = codec.readOptionalValue(demoFlightsKey());
        if (fromRedis == null) return List.copyOf(activeDemoFlightIds);
        synchronized (demoFlightsLock) {
            activeDemoFlightIds.clear();
            List<String> loaded = codec.parseTypedJson(fromRedis.orElse(null), LIST_STRING_TYPE);
            if (loaded != null && !loaded.isEmpty()) {
                Set<String> deduped = new LinkedHashSet<>();
                for (String id : loaded) { if (id != null && !id.isBlank()) deduped.add(id); }
                activeDemoFlightIds.addAll(deduped);
            }
            return List.copyOf(activeDemoFlightIds);
        }
    }

    @Override
    public void addActiveDemoFlightId(String flightId) {
        if (flightId == null || flightId.isBlank()) return;
        synchronized (demoFlightsLock) {
            if (!activeDemoFlightIds.contains(flightId)) {
                activeDemoFlightIds.add(flightId);
            }
            codec.writeJson(demoFlightsKey(), new ArrayList<>(activeDemoFlightIds), DEFAULT_STATE_TTL);
        }
    }

    @Override
    public void clearActiveDemoFlightIds() {
        synchronized (demoFlightsLock) {
            activeDemoFlightIds.clear();
            codec.deleteKey(demoFlightsKey());
        }
    }

    @Override
    public Map<String, String> getActiveDemoDroneHubs() {
        Optional<String> fromRedis = codec.readOptionalValue(demoDronesKey());
        if (fromRedis != null) {
            activeDemoDroneHubs.clear();
            Map<String, String> loaded = codec.parseTypedJson(fromRedis.orElse(null), MAP_STRING_TYPE);
            if (loaded != null && !loaded.isEmpty()) activeDemoDroneHubs.putAll(loaded);
        }
        return new LinkedHashMap<>(activeDemoDroneHubs);
    }

    @Override
    public void clearLocalDemoCache() {
        demoStartedAtMs.set(null);
        synchronized (demoFlightsLock) { activeDemoFlightIds.clear(); }
        activeDemoDroneHubs.clear();
    }

    @Override
    public void putActiveDemoDroneHub(String droneId, String hubId) {
        if (droneId == null || hubId == null) return;
        activeDemoDroneHubs.put(droneId, hubId);
        codec.writeJson(demoDronesKey(), new LinkedHashMap<>(activeDemoDroneHubs), DEFAULT_STATE_TTL);
    }

    @Override
    public void clearActiveDemoDroneHubs() {
        activeDemoDroneHubs.clear();
        codec.deleteKey(demoDronesKey());
    }

    @Override
    public ActiveManeuverOverride getManeuverOverride(String objectId) {
        if (objectId == null) return null;
        ActiveManeuverOverride local = maneuverOverrides.get(objectId);
        if (local != null) return local;
        ActiveManeuverOverride fromRedis = codec.readJson(overrideKey(objectId), ActiveManeuverOverride.class);
        if (fromRedis != null) maneuverOverrides.put(objectId, fromRedis);
        return fromRedis;
    }

    @Override
    public Map<String, ActiveManeuverOverride> getAllManeuverOverrides() {
        Set<String> indexed = codec.readSetMembers(overrideIndexKey());
        if (indexed == null) return Map.copyOf(maneuverOverrides);
        Map<String, ActiveManeuverOverride> hydrated = new LinkedHashMap<>();
        for (String id : indexed) {
            ActiveManeuverOverride fromRedis = codec.readJson(overrideKey(id), ActiveManeuverOverride.class);
            if (fromRedis != null) {
                hydrated.put(id, fromRedis);
                maneuverOverrides.put(id, fromRedis);
            } else {
                maneuverOverrides.remove(id);
                codec.removeSetMember(overrideIndexKey(), id);
            }
        }
        maneuverOverrides.keySet().retainAll(hydrated.keySet());
        return Map.copyOf(hydrated);
    }

    @Override
    public void putManeuverOverride(String objectId, ActiveManeuverOverride override) {
        if (objectId == null || override == null) return;
        maneuverOverrides.put(objectId, override);
        long ttlMs = Math.max(5_000L, override.expiresAtMs() - System.currentTimeMillis());
        codec.writeJson(overrideKey(objectId), override, Duration.ofMillis(Math.min(ttlMs, DEFAULT_STATE_TTL.toMillis())));
        codec.addSetMember(overrideIndexKey(), objectId, DEFAULT_STATE_TTL);
    }

    @Override
    public void removeManeuverOverride(String objectId) {
        if (objectId == null) return;
        maneuverOverrides.remove(objectId);
        codec.deleteKey(overrideKey(objectId));
        codec.removeSetMember(overrideIndexKey(), objectId);
    }

    @Override
    public boolean removeManeuverOverride(String objectId, ActiveManeuverOverride expected) {
        if (objectId == null || expected == null) return false;
        boolean removed = maneuverOverrides.remove(objectId, expected);
        if (removed) {
            codec.deleteKey(overrideKey(objectId));
            codec.removeSetMember(overrideIndexKey(), objectId);
        }
        return removed;
    }

    @Override
    public boolean replaceManeuverOverride(
            String objectId, ActiveManeuverOverride expected, ActiveManeuverOverride replacement) {
        if (objectId == null || expected == null || replacement == null) return false;
        boolean replaced = maneuverOverrides.replace(objectId, expected, replacement);
        if (replaced) {
            long ttlMs = Math.max(5_000L, replacement.expiresAtMs() - System.currentTimeMillis());
            codec.writeJson(overrideKey(objectId), replacement, Duration.ofMillis(Math.min(ttlMs, DEFAULT_STATE_TTL.toMillis())));
            codec.addSetMember(overrideIndexKey(), objectId, DEFAULT_STATE_TTL);
        }
        return replaced;
    }

    @Override
    public void evictExpiredManeuverOverrides(long nowMs) {
        List<String> expired = new ArrayList<>();
        maneuverOverrides.entrySet().removeIf(e -> {
            boolean drop = e.getValue() == null || e.getValue().expiresAtMs() < nowMs;
            if (drop) expired.add(e.getKey());
            return drop;
        });
        for (String id : expired) {
            codec.deleteKey(overrideKey(id));
            codec.removeSetMember(overrideIndexKey(), id);
        }
    }

    @Override
    public void clearManeuverOverrides() {
        Set<String> localKeys = Set.copyOf(maneuverOverrides.keySet());
        maneuverOverrides.clear();
        codec.deleteIndexedGroup(overrideIndexKey(), localKeys, RedisForesightStateStore::overrideKey);
    }

    @Override
    public int incrementArmedClearPollCount(String objectId) {
        if (objectId == null) return 0;
        int next = armedClearPollCounts.merge(objectId, 1, Integer::sum);
        codec.writeValue(armedClearKey(objectId), Integer.toString(next), DEFAULT_STATE_TTL);
        codec.addSetMember(armedClearIndexKey(), objectId, DEFAULT_STATE_TTL);
        return next;
    }

    @Override
    public void removeArmedClearPollCount(String objectId) {
        if (objectId == null) return;
        armedClearPollCounts.remove(objectId);
        codec.deleteKey(armedClearKey(objectId));
        codec.removeSetMember(armedClearIndexKey(), objectId);
    }

    @Override
    public void clearArmedClearPollCounts() {
        Set<String> localKeys = Set.copyOf(armedClearPollCounts.keySet());
        armedClearPollCounts.clear();
        codec.deleteIndexedGroup(armedClearIndexKey(), localKeys, RedisForesightStateStore::armedClearKey);
    }

    @Override
    public boolean isConflictInCooldown(String conflictId, long nowMs, long cooldownMs) {
        if (conflictId == null || conflictId.isBlank()) return false;
        Long stamped = conflictCooldowns.get(conflictId);
        if (stamped == null) {
            String raw = codec.readValue(cooldownKey(conflictId));
            if (raw != null && !raw.isBlank()) {
                try {
                    stamped = Long.parseLong(raw.trim());
                    conflictCooldowns.put(conflictId, stamped);
                } catch (NumberFormatException ex) {
                    log.warn("Ignoring malformed Redis cooldown value for {}: {}", conflictId, ex.getMessage());
                }
            }
        }
        return stamped != null && (nowMs - stamped) <= cooldownMs;
    }

    @Override
    public void markConflictCooldown(String conflictId, long nowMs) {
        if (conflictId == null || conflictId.isBlank()) return;
        conflictCooldowns.put(conflictId, nowMs);
        codec.writeValue(cooldownKey(conflictId), Long.toString(nowMs),
                Duration.ofMillis(ForesightConstants.AUTO_RESOLVE_COOLDOWN_MS));
        codec.addSetMember(cooldownIndexKey(), conflictId, DEFAULT_STATE_TTL);
    }

    @Override
    public void evictExpiredCooldowns(long nowMs, long cooldownMs) {
        conflictCooldowns.entrySet().removeIf(e -> e.getValue() == null || (nowMs - e.getValue()) > cooldownMs);
    }

    @Override
    public void clearCooldowns() {
        Set<String> localKeys = Set.copyOf(conflictCooldowns.keySet());
        conflictCooldowns.clear();
        codec.deleteIndexedGroup(cooldownIndexKey(), localKeys, RedisForesightStateStore::cooldownKey);
    }

    @Override
    public CachedAiIntent getCachedAiIntent(String conflictId) {
        if (conflictId == null || conflictId.isBlank()) return null;
        CachedAiIntent local = cachedAiIntents.get(conflictId);
        if (local != null) return local;
        CachedAiIntent fromRedis = codec.readJson(aiIntentKey(conflictId), CachedAiIntent.class);
        if (fromRedis != null) cachedAiIntents.put(conflictId, fromRedis);
        return fromRedis;
    }

    @Override
    public void putCachedAiIntent(String conflictId, CachedAiIntent intent) {
        if (conflictId == null || conflictId.isBlank() || intent == null) return;
        cachedAiIntents.put(conflictId, intent);
        codec.writeJson(aiIntentKey(conflictId), intent, Duration.ofMillis(ForesightConstants.AI_INTENT_CACHE_TTL_MS));
        codec.addSetMember(aiIntentIndexKey(), conflictId, DEFAULT_STATE_TTL);
    }

    @Override
    public void removeCachedAiIntent(String conflictId) {
        if (conflictId == null || conflictId.isBlank()) return;
        cachedAiIntents.remove(conflictId);
        codec.deleteKey(aiIntentKey(conflictId));
        codec.removeSetMember(aiIntentIndexKey(), conflictId);
    }

    @Override
    public boolean removeCachedAiIntent(String conflictId, CachedAiIntent expected) {
        if (conflictId == null || conflictId.isBlank() || expected == null) return false;
        boolean removed = cachedAiIntents.remove(conflictId, expected);
        if (removed) {
            codec.deleteKey(aiIntentKey(conflictId));
            codec.removeSetMember(aiIntentIndexKey(), conflictId);
        }
        return removed;
    }

    @Override
    public void evictExpiredAiIntents(long nowMs, long ttlMs) {
        cachedAiIntents.entrySet().removeIf(e -> e.getValue() == null || (nowMs - e.getValue().cachedAtMs()) > ttlMs);
    }

    @Override
    public void clearCachedAiIntents() {
        Set<String> localKeys = Set.copyOf(cachedAiIntents.keySet());
        cachedAiIntents.clear();
        codec.deleteIndexedGroup(aiIntentIndexKey(), localKeys, RedisForesightStateStore::aiIntentKey);
    }

    @Override
    public AutoResolutionRecord getLastAutoResolution() {
        AutoResolutionRecord local = lastAutoResolution.get();
        if (local != null) return local;
        AutoResolutionRecord fromRedis = codec.readJson(lastAutoResolutionKey(), AutoResolutionRecord.class);
        if (fromRedis != null) lastAutoResolution.compareAndSet(null, fromRedis);
        return fromRedis;
    }

    @Override
    public void setLastAutoResolution(AutoResolutionRecord record) {
        lastAutoResolution.set(record);
        if (record == null) codec.deleteKey(lastAutoResolutionKey());
        else codec.writeJson(lastAutoResolutionKey(), record, Duration.ofSeconds(ForesightConstants.LAST_AUTO_RESOLUTION_TTL_SEC));
    }

    @Override
    public boolean compareAndSetLastAutoResolution(AutoResolutionRecord expected, AutoResolutionRecord updated) {
        while (true) {
            AutoResolutionRecord current = lastAutoResolution.get();
            if (current == null && expected != null) {
                AutoResolutionRecord fromRedis = codec.readJson(lastAutoResolutionKey(), AutoResolutionRecord.class);
                if (fromRedis != null) lastAutoResolution.compareAndSet(null, fromRedis);
                current = lastAutoResolution.get();
            }
            if (!Objects.equals(current, expected)) return false;
            if (lastAutoResolution.compareAndSet(current, updated)) {
                if (updated == null) codec.deleteKey(lastAutoResolutionKey());
                else codec.writeJson(lastAutoResolutionKey(), updated, Duration.ofSeconds(ForesightConstants.LAST_AUTO_RESOLUTION_TTL_SEC));
                return true;
            }
        }
    }
}
