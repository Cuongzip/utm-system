package com.utm.safety.conflict.infrastructure.redis;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.safety.conflict.api.viewmodel.client.AirspaceCheckResponseVm;
import com.utm.safety.conflict.api.viewmodel.client.FlightBriefVm;
import com.utm.safety.conflict.api.viewmodel.client.TelemetryBriefVm;
import com.utm.safety.conflict.application.port.ConflictStateStore;
import com.utm.safety.conflict.domain.model.ConflictSeverity;
import com.utm.safety.conflict.domain.model.SeparationThresholds;
import com.utm.safety.conflict.domain.policy.PairPersistencePolicy.PersistenceWindowSnapshot;
import com.utm.starter.math.GeoMath;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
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

    private static final int MAX_CACHED_TELEMETRY_FLIGHTS = 500;
    private static final long TELEMETRY_CACHE_TTL_SECONDS = 30L;
    private static final double AIRSPACE_CACHE_MAX_HORIZ_DELTA_M = 15.0;
    private static final double AIRSPACE_CACHE_MAX_VERT_DELTA_M = 3.0;
    private static final long AIRSPACE_CACHE_TTL_MS = 2_000L;
    private static final int MAX_AIRSPACE_CACHE_ENTRIES = 1_000;
    private static final long SNAPSHOT_MIN_INTERVAL_MS = 2_000L;
    private static final long SNAPSHOT_CACHE_TTL_MS = 300_000L;
    private static final int MAX_SNAPSHOT_CACHE_ENTRIES = 2_000;

    private final RedisKeyValueCodec redis;
    private final Clock clock;

    private final ConflictSpatialIndex spatialIndex = new ConflictSpatialIndex();
    private final Map<String, CachedTelemetry> latestTelemetryCache = new ConcurrentHashMap<>();
    private final Map<String, Instant> pairResolutionCooldownUntil = new ConcurrentHashMap<>();
    private final Map<String, PersistenceWindowSnapshot> pairPersistenceWindows = new ConcurrentHashMap<>();
    private final Map<String, Instant> pairLastConflictAt = new ConcurrentHashMap<>();
    private final Set<String> flightsWithOpenAirspaceBreach = ConcurrentHashMap.newKeySet();
    private final Set<String> flightsWithActivePairConflicts = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean pairConflictCacheInitialized = new AtomicBoolean(false);
    private final Map<String, CachedAirspaceCheck> airspaceCheckCache = new ConcurrentHashMap<>();
    private final Map<String, SnapshotThrottleState> lastSnapshotByConflict = new ConcurrentHashMap<>();

    public RedisConflictStateStore(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider,
            Clock clock) {
        this.redis = new RedisKeyValueCodec(redisTemplateProvider, objectMapperProvider);
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    public static String pairKeyPrefix(String canonicalPairKey) { return KEY_PREFIX + "pair:" + canonicalPairKey.replace("::", ":"); }

    @Override
    public void cacheLatestTelemetry(String flightId, TelemetryBriefVm telemetry, SeparationThresholds thresholds) {
        if (flightId == null || telemetry == null) return;
        Instant now = clock.instant();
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
        redis.writeJson(KEY_PREFIX + "telemetry:" + flightId, entry, Duration.ofSeconds(TELEMETRY_CACHE_TTL_SECONDS));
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
        for (String key : new ArrayList<>(latestTelemetryCache.keySet())) {
            if (!activeFlightIds.contains(key)) {
                latestTelemetryCache.remove(key);
                spatialIndex.remove(key);
                redis.deleteKey(KEY_PREFIX + "telemetry:" + key);
            }
        }
    }

    @Override
    public void clearTelemetryAndSpatialState() { latestTelemetryCache.clear(); spatialIndex.clear(); }

    @Override
    public int cachedTelemetrySize() { return latestTelemetryCache.size(); }

    @Override
    public boolean hasCachedTelemetry(String flightId) { return flightId != null && latestTelemetryCache.containsKey(flightId); }

    @Override
    public Set<String> collectSpatialCandidates(
            double lat, double lon, String selfFlightId,
            Set<String> activePartnerFlightIds, List<FlightBriefVm> activeFlights,
            SeparationThresholds thresholds) {
        return spatialIndex.collectCandidates(lat, lon, selfFlightId, activePartnerFlightIds, activeFlights, thresholds);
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
        if (pairKey == null) return null;
        PersistenceWindowSnapshot local = pairPersistenceWindows.get(pairKey);
        if (local != null) return local;
        PersistenceWindowSnapshot remote = redis.readJson(
                pairKeyPrefix(pairKey) + ":persistence", PersistenceWindowSnapshot.class);
        if (remote != null) {
            pairPersistenceWindows.put(pairKey, remote);
        }
        return remote;
    }

    @Override
    public PersistenceWindowSnapshot updatePairPersistence(
            String pairKey, Function<PersistenceWindowSnapshot, PersistenceWindowSnapshot> updater) {
        PersistenceWindowSnapshot updated = pairPersistenceWindows.compute(pairKey, (k, existing) -> {
            PersistenceWindowSnapshot base = existing != null ? existing
                    : redis.readJson(pairKeyPrefix(k) + ":persistence", PersistenceWindowSnapshot.class);
            return updater.apply(base);
        });
        if (updated != null) {
            redis.writeJson(pairKeyPrefix(pairKey) + ":persistence", updated, Duration.ofSeconds(60));
        }
        return updated;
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
    public void markOpenAirspaceBreach(String flightId) {
        if (flightId == null || flightId.isBlank()) return;
        flightsWithOpenAirspaceBreach.add(flightId);
        redis.addSetMember(AIRSPACE_BREACH_SET_KEY, flightId, ACTIVE_FLAG_SET_TTL);
    }

    @Override
    public void clearOpenAirspaceBreach(String flightId) {
        if (flightId == null) return;
        flightsWithOpenAirspaceBreach.remove(flightId);
        redis.removeSetMember(AIRSPACE_BREACH_SET_KEY, flightId);
    }

    @Override
    public boolean hasOpenAirspaceBreach(String flightId) {
        return flightId != null && (flightsWithOpenAirspaceBreach.contains(flightId)
                || redis.isSetMember(AIRSPACE_BREACH_SET_KEY, flightId));
    }

    @Override
    public void retainOpenAirspaceBreaches(Set<String> activeFlightIds) {
        Set<String> safeActive = activeFlightIds != null ? activeFlightIds : Set.of();
        flightsWithOpenAirspaceBreach.retainAll(safeActive);
        redis.retainSetMembers(AIRSPACE_BREACH_SET_KEY, safeActive, ACTIVE_FLAG_SET_TTL);
    }

    @Override
    public void markActivePairFlight(String flightId) {
        if (flightId == null || flightId.isBlank()) return;
        flightsWithActivePairConflicts.add(flightId);
        redis.addSetMember(ACTIVE_PAIR_SET_KEY, flightId, ACTIVE_FLAG_SET_TTL);
    }

    @Override
    public void clearActivePairFlight(String flightId) {
        if (flightId == null) return;
        flightsWithActivePairConflicts.remove(flightId);
        redis.removeSetMember(ACTIVE_PAIR_SET_KEY, flightId);
    }

    @Override
    public boolean hasActivePairFlight(String flightId) {
        return flightId != null && (flightsWithActivePairConflicts.contains(flightId)
                || redis.isSetMember(ACTIVE_PAIR_SET_KEY, flightId));
    }

    @Override
    public void retainActivePairFlights(Set<String> activeFlightIds) {
        Set<String> safeActive = activeFlightIds != null ? activeFlightIds : Set.of();
        flightsWithActivePairConflicts.retainAll(safeActive);
        redis.retainSetMembers(ACTIVE_PAIR_SET_KEY, safeActive, ACTIVE_FLAG_SET_TTL);
    }

    @Override
    public boolean isPairConflictCacheInitialized() { return pairConflictCacheInitialized.get(); }

    @Override
    public void markPairConflictCacheInitialized() { pairConflictCacheInitialized.set(true); }

    @Override
    public AirspaceCheckResponseVm getCachedSafeAirspaceCheck(String flightId, double lat, double lon, double alt) {
        if (flightId == null || flightId.isBlank()) return null;
        CachedAirspaceCheck cached = airspaceCheckCache.get(flightId);
        if (cached == null) {
            cached = redis.readJson(KEY_PREFIX + "airspace:check:" + flightId, CachedAirspaceCheck.class);
        }
        long nowMs = clock.millis();
        if (cached != null && cached.response() != null && cached.response().safe()
                && (nowMs - cached.checkedAtMs()) < AIRSPACE_CACHE_TTL_MS
                && Math.abs(alt - cached.alt()) < AIRSPACE_CACHE_MAX_VERT_DELTA_M
                && GeoMath.haversineMeters(cached.lat(), cached.lon(), lat, lon) < AIRSPACE_CACHE_MAX_HORIZ_DELTA_M) {
            return cached.response();
        }
        return null;
    }

    @Override
    public void cacheAirspaceCheck(String flightId, double lat, double lon, double alt, AirspaceCheckResponseVm response) {
        if (flightId == null || flightId.isBlank() || response == null) return;
        if (response.safe()) {
            CachedAirspaceCheck entry = new CachedAirspaceCheck(lat, lon, alt, clock.millis(), response);
            airspaceCheckCache.put(flightId, entry);
            redis.writeJson(KEY_PREFIX + "airspace:check:" + flightId, entry, Duration.ofMillis(AIRSPACE_CACHE_TTL_MS));
        } else {
            airspaceCheckCache.remove(flightId);
            redis.deleteKey(KEY_PREFIX + "airspace:check:" + flightId);
        }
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
        pairPersistenceWindows.entrySet().removeIf(entry -> !isPairKeyActive(entry.getKey(), activeFlightIds)
                && (entry.getValue() == null || entry.getValue().samples().isEmpty()
                        || entry.getValue().lastWallUpdatedAt() == null
                        || entry.getValue().lastWallUpdatedAt().isBefore(sampleCutoff)));
        Instant lastCutoff = now.minusMillis((long) (Math.max(t.daaHysteresisTimeSec() * 4.0, 60.0) * 1000.0));
        pairLastConflictAt.entrySet().removeIf(
                entry -> !isPairKeyActive(entry.getKey(), activeFlightIds) && entry.getValue().isBefore(lastCutoff));
        airspaceCheckCache.entrySet().removeIf(entry -> (nowMs - entry.getValue().checkedAtMs()) >= AIRSPACE_CACHE_TTL_MS);
        lastSnapshotByConflict.entrySet().removeIf(entry -> (nowMs - entry.getValue().recordedAtMs()) >= SNAPSHOT_CACHE_TTL_MS);
        Instant telemetryCutoff = now.minusSeconds(TELEMETRY_CACHE_TTL_SECONDS);
        for (Map.Entry<String, CachedTelemetry> entry : new ArrayList<>(latestTelemetryCache.entrySet())) {
            if (entry.getValue() == null || entry.getValue().cachedAt().isBefore(telemetryCutoff)) {
                latestTelemetryCache.remove(entry.getKey());
                spatialIndex.remove(entry.getKey());
            }
        }
        spatialIndex.trackedFlightIds().stream()
                .filter(id -> !latestTelemetryCache.containsKey(id))
                .forEach(spatialIndex::remove);
        if (pairPersistenceWindows.size() > 512) pairPersistenceWindows.clear();
        if (pairLastConflictAt.size() > 512) pairLastConflictAt.clear();
        if (airspaceCheckCache.size() > MAX_AIRSPACE_CACHE_ENTRIES) airspaceCheckCache.clear();
        if (lastSnapshotByConflict.size() > MAX_SNAPSHOT_CACHE_ENTRIES) lastSnapshotByConflict.clear();
    }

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
    private record CachedAirspaceCheck(double lat, double lon, double alt, long checkedAtMs, AirspaceCheckResponseVm response) {}
    record SnapshotThrottleState(long recordedAtMs, ConflictSeverity severity) {}
}
