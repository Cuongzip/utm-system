package com.utm.safety.conflict.application;

import com.utm.safety.conflict.api.viewmodel.client.FlightBriefVm;
import com.utm.safety.conflict.infrastructure.client.ConflictFlightClient;
import com.utm.contracts.common.DegradedData;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;

@Component
@Slf4j
public class ActiveFlightSnapshotProvider {

    private static final long ACTIVE_FLIGHTS_CACHE_TTL_MS = 3_000L;
    private static final long ACTIVE_FLIGHTS_STALE_MAX_MS = 30_000L;

    public record CachedActiveFlights(
            List<FlightBriefVm> flights,
            Map<String, FlightBriefVm> activeFlightsById,
            long fetchedAtMs,
            boolean degraded) {
        public CachedActiveFlights(List<FlightBriefVm> flights, Map<String, FlightBriefVm> activeFlightsById, long fetchedAtMs) {
            this(flights, activeFlightsById, fetchedAtMs, false);
        }
    }

    private final ConflictFlightClient flightClient;
    private final Clock clock;
    private final AtomicReference<CachedActiveFlights> activeFlightsCache = new AtomicReference<>();
    private final ReentrantLock refreshLock = new ReentrantLock();

    public ActiveFlightSnapshotProvider(ConflictFlightClient flightClient, Clock clock) {
        this.flightClient = flightClient;
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    public CachedActiveFlights getCachedSnapshot() {
        CachedActiveFlights cached = activeFlightsCache.get();
        long nowMs = clock.millis();
        if (cached != null && (nowMs - cached.fetchedAtMs()) < ACTIVE_FLIGHTS_CACHE_TTL_MS) {
            return cached;
        }
        if (cached != null && !refreshLock.tryLock()) {
            return cached;
        }
        if (cached == null) {
            refreshLock.lock();
        }
        try {
            CachedActiveFlights rechecked = activeFlightsCache.get();
            if (rechecked != null && (clock.millis() - rechecked.fetchedAtMs()) < ACTIVE_FLIGHTS_CACHE_TTL_MS) {
                return rechecked;
            }
            return fetchWithFallback(rechecked);
        } finally {
            refreshLock.unlock();
        }
    }

    public List<FlightBriefVm> fetchFreshFlights() {
        return fetchWithFallback(null).flights();
    }

    public DegradedData<List<FlightBriefVm>> fetchFreshFlightsDegraded() {
        CachedActiveFlights result = fetchWithFallback(null);
        return result.degraded()
                ? DegradedData.unavailable("flight")
                : DegradedData.live(result.flights());
    }

    public Set<String> currentCachedFlightIds() {
        CachedActiveFlights cached = activeFlightsCache.get();
        return cached != null && cached.activeFlightsById() != null
                ? cached.activeFlightsById().keySet()
                : Collections.emptySet();
    }

    private CachedActiveFlights fetchWithFallback(CachedActiveFlights stale) {
        try {
            DegradedData<List<FlightBriefVm>> fetched = flightClient.fetchActiveFlights();
            if (fetched == null || fetched.isDegraded()) {
                return fallbackSnapshot(stale);
            }
            List<FlightBriefVm> items = fetched.data() != null ? fetched.data() : Collections.emptyList();
            Map<String, FlightBriefVm> byId = new LinkedHashMap<>(Math.max(16, items.size() * 2));
            for (FlightBriefVm item : items) {
                if (item != null && item.id() != null) {
                    byId.putIfAbsent(item.id(), item);
                }
            }
            CachedActiveFlights fresh = new CachedActiveFlights(
                    items, Collections.unmodifiableMap(byId), clock.millis(), false);
            activeFlightsCache.set(fresh);
            return fresh;
        } catch (Exception ex) {
            log.warn("Failed to query active flights from flight service: {}", ex.getMessage());
            return fallbackSnapshot(stale);
        }
    }

    private CachedActiveFlights fallbackSnapshot(CachedActiveFlights stale) {
        if (stale != null && (clock.millis() - stale.fetchedAtMs()) < ACTIVE_FLIGHTS_STALE_MAX_MS) {
            return new CachedActiveFlights(stale.flights(), stale.activeFlightsById(), stale.fetchedAtMs(), true);
        }
        return new CachedActiveFlights(Collections.emptyList(), Collections.emptyMap(), 0L, true);
    }
}
