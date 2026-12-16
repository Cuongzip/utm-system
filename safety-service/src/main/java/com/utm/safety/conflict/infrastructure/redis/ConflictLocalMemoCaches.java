package com.utm.safety.conflict.infrastructure.redis;

import com.utm.safety.conflict.api.viewmodel.client.AirspaceCheckResponseVm;
import com.utm.safety.conflict.application.port.ConflictStateStore.ActivePairPartners;
import com.utm.starter.math.GeoMath;

import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.ToLongFunction;

final class ConflictLocalMemoCaches {

    private static final double AIRSPACE_CACHE_MAX_HORIZ_DELTA_M = 15.0;
    private static final double AIRSPACE_CACHE_MAX_VERT_DELTA_M = 3.0;
    private static final long AIRSPACE_CACHE_TTL_MS = 2_000L;
    private static final int MAX_AIRSPACE_CACHE_ENTRIES = 1_000;
    private static final long ACTIVE_PARTNERS_CACHE_TTL_MS = 1_000L;
    private static final int MAX_ACTIVE_PARTNERS_CACHE_ENTRIES = 1_024;

    private final Clock clock;
    private final Map<String, CachedActivePartners> activePairPartners = new ConcurrentHashMap<>();
    private final Map<String, CachedAirspaceCheck> airspaceChecks = new ConcurrentHashMap<>();

    ConflictLocalMemoCaches(Clock clock) {
        this.clock = clock;
    }

    ActivePairPartners getActivePairPartners(String flightId) {
        if (flightId == null) return null;
        CachedActivePartners cached = activePairPartners.get(flightId);
        if (cached != null && (clock.millis() - cached.cachedAtMs()) < ACTIVE_PARTNERS_CACHE_TTL_MS) {
            return cached.partners();
        }
        if (cached != null) activePairPartners.remove(flightId, cached);
        return null;
    }

    void putActivePairPartners(String flightId, ActivePairPartners partners) {
        if (flightId != null && partners != null) {
            activePairPartners.put(flightId, new CachedActivePartners(partners, clock.millis()));
        }
    }

    void invalidateActivePairPartners(String flightId) {
        if (flightId != null) activePairPartners.remove(flightId);
    }

    void retainActivePairPartners(Set<String> activeFlightIds) {
        if (activeFlightIds == null || activeFlightIds.isEmpty()) {
            activePairPartners.clear();
        } else {
            activePairPartners.keySet().retainAll(activeFlightIds);
        }
    }

    void clearActivePairPartners() {
        activePairPartners.clear();
    }

    AirspaceCheckResponseVm getSafeAirspaceCheck(String flightId, double lat, double lon, double alt) {
        if (flightId == null || flightId.isBlank()) return null;
        CachedAirspaceCheck cached = airspaceChecks.get(flightId);
        if (cached != null && cached.response() != null && cached.response().safe()
                && (clock.millis() - cached.checkedAtMs()) < AIRSPACE_CACHE_TTL_MS
                && Math.abs(alt - cached.alt()) < AIRSPACE_CACHE_MAX_VERT_DELTA_M
                && GeoMath.haversineMeters(cached.lat(), cached.lon(), lat, lon) < AIRSPACE_CACHE_MAX_HORIZ_DELTA_M) {
            return cached.response();
        }
        return null;
    }

    void putAirspaceCheck(String flightId, double lat, double lon, double alt, AirspaceCheckResponseVm response) {
        if (flightId == null || flightId.isBlank() || response == null) return;
        if (response.safe()) {
            airspaceChecks.put(flightId, new CachedAirspaceCheck(lat, lon, alt, clock.millis(), response));
        } else {
            airspaceChecks.remove(flightId);
        }
    }

    void prune(long nowMs) {
        activePairPartners.entrySet().removeIf(e -> (nowMs - e.getValue().cachedAtMs()) >= ACTIVE_PARTNERS_CACHE_TTL_MS);
        airspaceChecks.entrySet().removeIf(e -> (nowMs - e.getValue().checkedAtMs()) >= AIRSPACE_CACHE_TTL_MS);
        evictOldestAbove(activePairPartners, MAX_ACTIVE_PARTNERS_CACHE_ENTRIES, CachedActivePartners::cachedAtMs);
        evictOldestAbove(airspaceChecks, MAX_AIRSPACE_CACHE_ENTRIES, CachedAirspaceCheck::checkedAtMs);
    }

    static <V> void evictOldestAbove(Map<String, V> map, int maxSize, ToLongFunction<V> timestampMs) {
        int excess = map.size() - maxSize;
        if (excess <= 0) return;
        List<Map.Entry<String, V>> oldest = map.entrySet().stream()
                .sorted(Comparator.comparingLong(e -> timestampMs.applyAsLong(e.getValue())))
                .limit(excess)
                .toList();
        for (Map.Entry<String, V> entry : oldest) {
            map.remove(entry.getKey(), entry.getValue());
        }
    }

    private record CachedActivePartners(ActivePairPartners partners, long cachedAtMs) {}
    private record CachedAirspaceCheck(double lat, double lon, double alt, long checkedAtMs, AirspaceCheckResponseVm response) {}
}
