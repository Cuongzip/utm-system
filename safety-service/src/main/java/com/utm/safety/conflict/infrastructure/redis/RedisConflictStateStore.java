package com.utm.safety.conflict.infrastructure.redis;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.safety.conflict.api.viewmodel.client.AirspaceCheckResponseVm;
import com.utm.safety.conflict.api.viewmodel.client.FlightBriefVm;
import com.utm.safety.conflict.api.viewmodel.client.TelemetryBriefVm;
import com.utm.safety.conflict.application.port.ConflictStateStore;
import com.utm.safety.conflict.domain.model.ConflictSeverity;
import com.utm.safety.conflict.domain.model.SeparationThresholds;
import com.utm.safety.conflict.domain.policy.PairPersistencePolicy.PersistenceWindowSnapshot;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

@Component
public class RedisConflictStateStore implements ConflictStateStore {

    public static final String KEY_PREFIX = "utm:safety:conflict:";
    private static final String AIRSPACE_BREACH_SET_KEY = KEY_PREFIX + "airspace:open-breaches";
    private static final String ACTIVE_PAIR_SET_KEY = KEY_PREFIX + "pair:active-flights";
    private static final Duration ACTIVE_FLAG_SET_TTL = Duration.ofHours(1);
    private static final long SET_MIRROR_SYNC_TTL_MS = 2_000L;
    private static final int MAX_PAIR_LAST_CONFLICT_ENTRIES = 512;
    private static final int MAX_CACHED_TELEMETRY_FLIGHTS = 500;
    private static final long TELEMETRY_CACHE_TTL_SECONDS = 30L;
    private static final long SNAPSHOT_MIN_INTERVAL_MS = 2_000L;
    private static final long SNAPSHOT_CACHE_TTL_MS = 300_000L;
    private static final int MAX_SNAPSHOT_CACHE_ENTRIES = 2_000;

    private final RedisKeyValueCodec redis;
    private final Clock clock;

    private final ConflictSpatialIndex spatialIndex = new ConflictSpatialIndex();
    private final Map<String, CachedTelemetry> latestTelemetryCache = new ConcurrentHashMap<>();
    private final Map<String, Instant> pairResolutionCooldownUntil = new ConcurrentHashMap<>();
    private final RedisPairPersistenceCache pairPersistence;
    private final Map<String, Instant> pairLastConflictAt = new ConcurrentHashMap<>();
    private final RedisSetMirror flightsWithOpenAirspaceBreach;
    private final RedisSetMirror flightsWithActivePairConflicts;
    private final AtomicBoolean pairConflictCacheInitialized = new AtomicBoolean(false);
    private final ConflictLocalMemoCaches localCaches;
    private final Map<String, SnapshotThrottleState> lastSnapshotByConflict = new ConcurrentHashMap<>();

    public RedisConflictStateStore(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider,
            Clock clock) {
        this.redis = new RedisKeyValueCodec(redisTemplateProvider, objectMapperProvider);
        this.clock = clock != null ? clock : Clock.systemUTC();
        this.pairPersistence = new RedisPairPersistenceCache(this.redis, this.clock);
        this.localCaches = new ConflictLocalMemoCaches(this.clock);
        this.flightsWithOpenAirspaceBreach = new RedisSetMirror(
                AIRSPACE_BREACH_SET_KEY, ACTIVE_FLAG_SET_TTL, SET_MIRROR_SYNC_TTL_MS, this.redis, this.clock);
        this.flightsWithActivePairConflicts = new RedisSetMirror(
                ACTIVE_PAIR_SET_KEY, ACTIVE_FLAG_SET_TTL, SET_MIRROR_SYNC_TTL_MS, this.redis, this.clock);
    }

    public static String pairKeyPrefix(String canonicalPairKey) { return KEY_PREFIX + "pair:" + canonicalPairKey.replace("::", ":"); }

    @Override
    public void cacheLatestTelemetry(String flightId, TelemetryBriefVm telemetry, SeparationThresholds thresholds) {
        if (flightId == null || telemetry == null) return;
        CachedTelemetry entry = putLocalTelemetry(flightId, telemetry, thresholds, clock.instant());
        redis.writeJson(KEY_PREFIX + "telemetry:" + flightId, entry, Duration.ofSeconds(TELEMETRY_CACHE_TTL_SECONDS));
    }

    @Override
    public void cacheLatestTelemetryBatch(Map<String, TelemetryBriefVm> entries, SeparationThresholds thresholds) {
        if (entries == null || entries.isEmpty()) return;
        Instant now = clock.instant();
        Map<String, CachedTelemetry> redisBatch = redis.isAvailable() ? new LinkedHashMap<>(entries.size() * 2) : null;
        for (Map.Entry<String, TelemetryBriefVm> item : entries.entrySet()) {
            String flightId = item.getKey();
            TelemetryBriefVm telemetry = item.getValue();
            if (flightId == null || telemetry == null) continue;
            CachedTelemetry cached = putLocalTelemetry(flightId, telemetry, thresholds, now);
            if (redisBatch != null) {
                redisBatch.put(KEY_PREFIX + "telemetry:" + flightId, cached);
            }
        }
        if (redisBatch != null && !redisBatch.isEmpty()) {
            redis.writeJsonBatch(redisBatch, Duration.ofSeconds(TELEMETRY_CACHE_TTL_SECONDS));
        }
    }

    private CachedTelemetry putLocalTelemetry(
            String flightId, TelemetryBriefVm telemetry, SeparationThresholds thresholds, Instant now) {
        if (latestTelemetryCache.size() >= MAX_CACHED_TELEMETRY_FLIGHTS && !latestTelemetryCache.containsKey(flightId)) {
            evictTelemetryCapacity(now);
        }
        CachedTelemetry entry = new CachedTelemetry(telemetry, now);
        latestTelemetryCache.put(flightId, entry);
        if (telemetry.latitude() != null && telemetry.longitude() != null) {
            spatialIndex.update(flightId, telemetry.latitude(), telemetry.longitude(), thresholds);
        } else {
            spatialIndex.remove(flightId);
        }
        return entry;
    }

    @Override
    public TelemetryBriefVm getCachedTelemetry(String flightId) {
        if (flightId == null) return null;
        Instant cutoff = clock.instant().minusSeconds(TELEMETRY_CACHE_TTL_SECONDS);
        CachedTelemetry local = latestTelemetryCache.get(flightId);
        if (local != null && !local.cachedAt().isBefore(cutoff)) {
            return local.telemetry();
        }
        CachedTelemetry remote = redis.readJson(KEY_PREFIX + "telemetry:" + flightId, CachedTelemetry.class);
        if (remote != null && remote.cachedAt() != null && !remote.cachedAt().isBefore(cutoff)) {
            latestTelemetryCache.put(flightId, remote);
            return remote.telemetry();
        }
        return null;
    }

    @Override
    public void retainActiveTelemetryEntries(Set<String> activeFlightIds) {
        List<String> staleRedisKeys = null;
        for (String key : new ArrayList<>(latestTelemetryCache.keySet())) {
            if (!activeFlightIds.contains(key)) {
                latestTelemetryCache.remove(key);
                spatialIndex.remove(key);
                if (redis.isAvailable()) {
                    if (staleRedisKeys == null) staleRedisKeys = new ArrayList<>();
                    staleRedisKeys.add(KEY_PREFIX + "telemetry:" + key);
                }
            }
        }
        if (staleRedisKeys != null) {
            redis.deleteKeys(staleRedisKeys);
        }
    }

    @Override
    public void clearTelemetryAndSpatialState() {
        latestTelemetryCache.clear();
        spatialIndex.clear();
        localCaches.clearActivePairPartners();
    }

    @Override
    public int cachedTelemetrySize() { return latestTelemetryCache.size(); }

    @Override
    public boolean hasCachedTelemetry(String flightId) { return flightId != null && latestTelemetryCache.containsKey(flightId); }

    @Override
    public Set<String> collectSpatialCandidates(
            double lat, double lon, String selfFlightId,
            Set<String> activePartnerFlightIds, List<FlightBriefVm> activeFlights,
            SeparationThresholds thresholds) {
        Set<String> candidates = spatialIndex.collectCandidates(
                lat, lon, selfFlightId, activePartnerFlightIds, activeFlights, thresholds);
        Set<String> trackedPartners = pairPersistence.trackedPartnersFor(selfFlightId);
        if (!trackedPartners.isEmpty()) {
            for (String partnerId : trackedPartners) {
                if (partnerId != null && !partnerId.equals(selfFlightId)) {
                    candidates.add(partnerId);
                }
            }
        }
        return candidates;
    }

    @Override
    public void registerResolutionGraceWindow(String pairKey, long durationSeconds) {
        if (pairKey == null || pairKey.isBlank()) return;
        Instant now = clock.instant();
        if (pairResolutionCooldownUntil.size() > 256) {
            pairResolutionCooldownUntil.entrySet().removeIf(entry -> now.isAfter(entry.getValue()));
        }
        long clampedSec = Math.max(10L, Math.min(300L, durationSeconds));
        Instant until = now.plusSeconds(clampedSec);
        pairResolutionCooldownUntil.put(pairKey, until);
        redis.writeValue(pairKeyPrefix(pairKey) + ":cooldown", until.toString(), Duration.ofSeconds(clampedSec));
    }

    @Override
    public boolean isInResolutionGraceWindow(String pairKey) {
        if (pairKey == null) return false;
        Instant now = clock.instant();
        Instant until = pairResolutionCooldownUntil.get(pairKey);
        if (until == null) {
            until = redis.readInstant(pairKeyPrefix(pairKey) + ":cooldown");
            if (until != null) {
                pairResolutionCooldownUntil.put(pairKey, until);
            }
        }
        if (until == null) return false;
        if (now.isAfter(until)) {
            pairResolutionCooldownUntil.remove(pairKey, until);
            redis.deleteKey(pairKeyPrefix(pairKey) + ":cooldown");
            return false;
        }
        return true;
    }

    @Override
    public PersistenceWindowSnapshot getPairPersistence(String pairKey) {
        return pairPersistence.get(pairKey);
    }

    @Override
    public Set<String> trackedPairPersistenceKeys() {
        return pairPersistence.trackedKeys();
    }

    @Override
    public PersistenceWindowSnapshot updatePairPersistence(
            String pairKey, Function<PersistenceWindowSnapshot, PersistenceWindowSnapshot> updater) {
        return pairPersistence.update(pairKey, updater);
    }

    @Override
    public void markPairLastConflict(String pairKey, Instant at) {
        if (pairKey == null || at == null) return;
        pairLastConflictAt.put(pairKey, at);
        redis.writeValue(pairKeyPrefix(pairKey) + ":last-conflict", at.toString(), Duration.ofSeconds(120));
    }

    @Override
    public Instant getPairLastConflict(String pairKey) {
        if (pairKey == null) return null;
        Instant local = pairLastConflictAt.get(pairKey);
        if (local != null) return local;
        Instant parsed = redis.readInstant(pairKeyPrefix(pairKey) + ":last-conflict");
        if (parsed != null) {
            pairLastConflictAt.put(pairKey, parsed);
        }
        return parsed;
    }

    @Override
    public void markOpenAirspaceBreach(String flightId) { flightsWithOpenAirspaceBreach.add(flightId); }

    @Override
    public void clearOpenAirspaceBreach(String flightId) { flightsWithOpenAirspaceBreach.remove(flightId); }

    @Override
    public boolean hasOpenAirspaceBreach(String flightId) { return flightsWithOpenAirspaceBreach.contains(flightId); }

    @Override
    public void retainOpenAirspaceBreaches(Set<String> activeFlightIds) { flightsWithOpenAirspaceBreach.retainAll(activeFlightIds); }

    @Override
    public void markActivePairFlight(String flightId) {
        flightsWithActivePairConflicts.add(flightId);
        localCaches.invalidateActivePairPartners(flightId);
    }

    @Override
    public void clearActivePairFlight(String flightId) {
        flightsWithActivePairConflicts.remove(flightId);
        localCaches.invalidateActivePairPartners(flightId);
    }

    @Override
    public boolean hasActivePairFlight(String flightId) { return flightsWithActivePairConflicts.contains(flightId); }

    @Override
    public void retainActivePairFlights(Set<String> activeFlightIds) {
        flightsWithActivePairConflicts.retainAll(activeFlightIds);
        localCaches.retainActivePairPartners(activeFlightIds);
    }

    @Override
    public ActivePairPartners getCachedActivePairPartners(String flightId) { return localCaches.getActivePairPartners(flightId); }

    @Override
    public void cacheActivePairPartners(String flightId, ActivePairPartners partners) { localCaches.putActivePairPartners(flightId, partners); }

    @Override
    public void invalidateActivePairPartners(String flightId) { localCaches.invalidateActivePairPartners(flightId); }

    @Override
    public boolean isPairConflictCacheInitialized() { return pairConflictCacheInitialized.get(); }

    @Override
    public void markPairConflictCacheInitialized() { pairConflictCacheInitialized.set(true); }

    @Override
    public AirspaceCheckResponseVm getCachedSafeAirspaceCheck(String flightId, double lat, double lon, double alt) {
        return localCaches.getSafeAirspaceCheck(flightId, lat, lon, alt);
    }

    @Override
    public void cacheAirspaceCheck(String flightId, double lat, double lon, double alt, AirspaceCheckResponseVm response) {
        localCaches.putAirspaceCheck(flightId, lat, lon, alt, response);
    }

    @Override
    public boolean shouldRecordSnapshot(String conflictId, ConflictSeverity severity, boolean forceRecord) {
        if (conflictId == null || conflictId.isBlank()) return true;
        long nowMs = clock.millis();
        boolean[] record = new boolean[1];
        SnapshotThrottleState state = lastSnapshotByConflict.compute(conflictId, (id, prev) -> {
            SnapshotThrottleState effective = prev != null ? prev
                    : redis.readJson(KEY_PREFIX + "snapshot-throttle:" + id, SnapshotThrottleState.class);
            if (forceRecord || effective == null || effective.severity() != severity
                    || (nowMs - effective.recordedAtMs()) >= SNAPSHOT_MIN_INTERVAL_MS) {
                record[0] = true;
                return new SnapshotThrottleState(nowMs, severity);
            }
            return effective;
        });
        if (record[0] && state != null) {
            redis.writeJson(KEY_PREFIX + "snapshot-throttle:" + conflictId, state, Duration.ofMillis(SNAPSHOT_CACHE_TTL_MS));
        }
        return record[0];
    }

    @Override
    public void clearSnapshotThrottle(String conflictId) {
        if (conflictId == null) return;
        lastSnapshotByConflict.remove(conflictId);
        redis.deleteKey(KEY_PREFIX + "snapshot-throttle:" + conflictId);
    }

    @Override
    public void pruneStaleState(Set<String> activeFlightIds, SeparationThresholds t) {
        Instant now = clock.instant();
        long nowMs = clock.millis();
        pairResolutionCooldownUntil.entrySet().removeIf(entry -> now.isAfter(entry.getValue()));
        Instant sampleCutoff = now.minusMillis((long) (Math.max(t.daaPersistenceTimeSec() * 2.0, 15.0) * 1000.0));
        pairPersistence.prune(sampleCutoff, pairKey -> isPairKeyActive(pairKey, activeFlightIds));
        Instant lastCutoff = now.minusMillis((long) (Math.max(t.daaHysteresisTimeSec() * 4.0, 60.0) * 1000.0));
        pairLastConflictAt.entrySet().removeIf(
                entry -> !isPairKeyActive(entry.getKey(), activeFlightIds) && entry.getValue().isBefore(lastCutoff));
        localCaches.prune(nowMs);
        lastSnapshotByConflict.entrySet().removeIf(entry -> (nowMs - entry.getValue().recordedAtMs()) >= SNAPSHOT_CACHE_TTL_MS);
        Instant telemetryCutoff = now.minusSeconds(TELEMETRY_CACHE_TTL_SECONDS);
        for (Map.Entry<String, CachedTelemetry> entry : new ArrayList<>(latestTelemetryCache.entrySet())) {
            if (entry.getValue() == null || entry.getValue().cachedAt().isBefore(telemetryCutoff)) {
                latestTelemetryCache.remove(entry.getKey());
                spatialIndex.remove(entry.getKey());
            }
        }
        for (String id : spatialIndex.trackedFlightIds()) {
            if (!latestTelemetryCache.containsKey(id)) spatialIndex.remove(id);
        }
        ConflictLocalMemoCaches.evictOldestAbove(pairLastConflictAt, MAX_PAIR_LAST_CONFLICT_ENTRIES,
                v -> v != null ? v.toEpochMilli() : Long.MIN_VALUE);
        ConflictLocalMemoCaches.evictOldestAbove(lastSnapshotByConflict, MAX_SNAPSHOT_CACHE_ENTRIES, SnapshotThrottleState::recordedAtMs);
    }

    int trackedPairPersistenceSize() { return pairPersistence.size(); }

    private void evictTelemetryCapacity(Instant now) {
        Instant cutoff = now.minusSeconds(TELEMETRY_CACHE_TTL_SECONDS);
        latestTelemetryCache.entrySet().removeIf(entry -> {
            boolean expired = entry.getValue() == null || entry.getValue().cachedAt().isBefore(cutoff);
            if (expired) spatialIndex.remove(entry.getKey());
            return expired;
        });
        if (latestTelemetryCache.size() >= MAX_CACHED_TELEMETRY_FLIGHTS) {
            List<Map.Entry<String, Instant>> snapshot = latestTelemetryCache.entrySet().stream()
                    .filter(e -> e.getValue() != null && e.getValue().cachedAt() != null)
                    .map(e -> Map.entry(e.getKey(), e.getValue().cachedAt()))
                    .sorted(Map.Entry.comparingByValue())
                    .toList();
            int evictCount = Math.max(1, Math.min(snapshot.size(), MAX_CACHED_TELEMETRY_FLIGHTS / 5));
            for (int i = 0; i < evictCount; i++) {
                String evictedKey = snapshot.get(i).getKey();
                latestTelemetryCache.remove(evictedKey);
                spatialIndex.remove(evictedKey);
            }
        }
    }

    private static boolean isPairKeyActive(String pairKey, Set<String> activeFlightIds) {
        if (pairKey == null || activeFlightIds == null || activeFlightIds.isEmpty()) return false;
        int sep = pairKey.indexOf("::");
        return sep > 0 && activeFlightIds.contains(pairKey.substring(0, sep))
                && activeFlightIds.contains(pairKey.substring(sep + 2));
    }

    private record CachedTelemetry(TelemetryBriefVm telemetry, Instant cachedAt) {}
    record SnapshotThrottleState(long recordedAtMs, ConflictSeverity severity) {}
}
