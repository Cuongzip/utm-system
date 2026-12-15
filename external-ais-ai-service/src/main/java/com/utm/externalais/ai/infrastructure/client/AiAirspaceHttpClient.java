package com.utm.externalais.ai.infrastructure.client;

import com.utm.contracts.common.DegradedData;
import com.utm.externalais.ai.api.viewmodel.client.AirspaceCheckPathClientVm;
import com.utm.externalais.ai.api.viewmodel.client.AirspaceZoneClientVm;
import com.utm.externalais.ai.api.viewmodel.client.AirspaceZoneListClientVm;
import com.utm.externalais.ai.api.viewmodel.client.RoutePointVm;
import com.utm.externalais.ai.infrastructure.config.AiServiceUrlConfig;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Component
public class AiAirspaceHttpClient {

    private static final long AIRSPACE_ZONES_CACHE_TTL_MS = 30_000L;

    private final RestClient restClient;
    private final AiServiceUrlConfig serviceUrlConfig;
    private final UpstreamDegradationTracker degradationTracker;
    private final Clock clock;

    private volatile CachedList<AirspaceZoneClientVm> cachedAirspaceZones;

    public AiAirspaceHttpClient(
            RestClient restClient,
            AiServiceUrlConfig serviceUrlConfig,
            UpstreamDegradationTracker degradationTracker,
            Clock clock) {
        this.restClient = restClient;
        this.serviceUrlConfig = serviceUrlConfig;
        this.degradationTracker = degradationTracker;
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    public DegradedData<Optional<AirspaceCheckPathClientVm>> checkAirspacePath(List<RoutePointVm> points) {
        if (points == null || points.size() < 2) {
            return DegradedData.live(Optional.empty());
        }
        try {
            List<Map<String, Double>> pathPoints = points.stream()
                    .map(p -> Map.of("lat", p.lat(), "lon", p.lon(), "alt", p.alt()))
                    .toList();
            AirspaceCheckPathClientVm body = restClient.post()
                    .uri(serviceUrlConfig.getAirspaceUrl() + "/api/v1/airspace/check-path")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("points", pathPoints))
                    .retrieve()
                    .body(AirspaceCheckPathClientVm.class);
            return DegradedData.live(Optional.ofNullable(body));
        } catch (Exception ex) {
            degradationTracker.recordFailure("airspace", "checkAirspacePath", ex);
            return DegradedData.unavailable("airspace");
        }
    }

    public DegradedData<List<AirspaceZoneClientVm>> fetchActiveAirspaceZones() {
        long nowMs = clock.millis();
        CachedList<AirspaceZoneClientVm> snapshot = cachedAirspaceZones;
        if (snapshot != null && nowMs - snapshot.fetchedAtMs() < AIRSPACE_ZONES_CACHE_TTL_MS) {
            return DegradedData.live(snapshot.items(), Instant.ofEpochMilli(snapshot.fetchedAtMs()));
        }
        try {
            AirspaceZoneListClientVm res = restClient.get()
                    .uri(serviceUrlConfig.getAirspaceUrl() + "/api/v1/airspace/zones?status=active&limit=100")
                    .retrieve()
                    .body(AirspaceZoneListClientVm.class);
            List<AirspaceZoneClientVm> items = res != null && res.items() != null
                    ? List.copyOf(res.items())
                    : Collections.emptyList();
            long fetchedAt = clock.millis();
            cachedAirspaceZones = new CachedList<>(items, fetchedAt);
            return DegradedData.live(items, Instant.ofEpochMilli(fetchedAt));
        } catch (Exception ex) {
            if (snapshot != null) {
                degradationTracker.recordStaleFallback("airspace", "getActiveAirspaceZones", ex);
                return DegradedData.staleCache(
                        snapshot.items(), List.of("airspace"), Instant.ofEpochMilli(snapshot.fetchedAtMs()));
            }
            degradationTracker.recordFailure("airspace", "getActiveAirspaceZones", ex);
            return DegradedData.unavailable("airspace");
        }
    }

    private record CachedList<T>(List<T> items, long fetchedAtMs) {
    }
}
