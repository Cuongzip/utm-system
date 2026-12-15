package com.utm.intelligence.infrastructure.client;

import com.utm.contracts.common.DegradedData;
import com.utm.intelligence.infrastructure.config.ServiceUrlConfig;
import com.utm.intelligence.shared.model.AdsbAircraftClientVm;
import com.utm.intelligence.shared.model.AdsbResponseClientVm;
import com.utm.intelligence.shared.model.AirspaceCheckPathClientVm;
import com.utm.intelligence.shared.model.AirspaceZoneClientVm;
import com.utm.intelligence.shared.model.AirspaceZoneListClientVm;
import com.utm.intelligence.shared.model.MetarReportClientVm;
import com.utm.intelligence.shared.model.NotamItemClientVm;
import com.utm.intelligence.shared.model.NotamResponseClientVm;
import com.utm.intelligence.shared.model.RoutePointVm;
import com.utm.intelligence.shared.model.WeatherGoNoGoClientVm;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Component
public class AirspaceWeatherHttpClient {

    private static final long AIRSPACE_ZONES_CACHE_TTL_MS = 30_000L;
    private static final long METAR_CACHE_TTL_MS = 60_000L;

    private final RestClient restClient;
    private final ServiceUrlConfig serviceUrlConfig;
    private final UpstreamDegradationTracker degradationTracker;
    private final Clock clock;

    private volatile CachedList<AirspaceZoneClientVm> cachedAirspaceZones;
    private volatile CachedList<MetarReportClientVm> cachedMetarReports;

    public AirspaceWeatherHttpClient(
            RestClient restClient,
            ServiceUrlConfig serviceUrlConfig,
            UpstreamDegradationTracker degradationTracker,
            Clock clock) {
        this.restClient = restClient;
        this.serviceUrlConfig = serviceUrlConfig;
        this.degradationTracker = degradationTracker;
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    public DegradedData<Optional<WeatherGoNoGoClientVm>> fetchWeatherGoNoGo(String hubId) {
        if (hubId == null || hubId.isBlank()) {
            return DegradedData.live(Optional.empty());
        }
        try {
            WeatherGoNoGoClientVm body = restClient.get()
                    .uri(serviceUrlConfig.getWeatherAisUrl() + "/api/v1/weather/go-no-go/{hubId}", hubId.trim())
                    .retrieve()
                    .body(WeatherGoNoGoClientVm.class);
            return DegradedData.live(Optional.ofNullable(body));
        } catch (HttpClientErrorException.NotFound ex) {
            return DegradedData.live(Optional.empty());
        } catch (Exception ex) {
            if (UpstreamDegradationTracker.isNotFound(ex)) {
                return DegradedData.live(Optional.empty());
            }
            degradationTracker.recordFailure("weather-ais", "getWeatherGoNoGo", ex);
            return DegradedData.unavailable("weather-ais");
        }
    }

    public DegradedData<List<AdsbAircraftClientVm>> fetchAdsbAircraft() {
        try {
            AdsbResponseClientVm res = restClient.get()
                    .uri(serviceUrlConfig.getWeatherAisUrl() + "/api/v1/adsb/aircraft")
                    .retrieve()
                    .body(AdsbResponseClientVm.class);
            List<AdsbAircraftClientVm> items = res != null && res.aircraft() != null
                    ? res.aircraft()
                    : Collections.emptyList();
            return DegradedData.live(items);
        } catch (Exception ex) {
            degradationTracker.recordFailure("weather-ais", "getAdsbAircraft", ex);
            return DegradedData.unavailable("weather-ais");
        }
    }

    public DegradedData<List<NotamItemClientVm>> fetchNotams() {
        try {
            NotamResponseClientVm res = restClient.get()
                    .uri(serviceUrlConfig.getWeatherAisUrl() + "/api/v1/notam")
                    .retrieve()
                    .body(NotamResponseClientVm.class);
            List<NotamItemClientVm> items = res != null && res.items() != null
                    ? res.items()
                    : Collections.emptyList();
            return DegradedData.live(items);
        } catch (Exception ex) {
            degradationTracker.recordFailure("weather-ais", "getNotams", ex);
            return DegradedData.unavailable("weather-ais");
        }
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

    public DegradedData<List<MetarReportClientVm>> fetchMetarReports() {
        long nowMs = clock.millis();
        CachedList<MetarReportClientVm> snapshot = cachedMetarReports;
        if (snapshot != null && nowMs - snapshot.fetchedAtMs() < METAR_CACHE_TTL_MS) {
            return DegradedData.live(snapshot.items(), Instant.ofEpochMilli(snapshot.fetchedAtMs()));
        }
        try {
            List<MetarReportClientVm> res = restClient.get()
                    .uri(serviceUrlConfig.getWeatherAisUrl() + "/api/v1/weather/metar")
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
            List<MetarReportClientVm> items = res != null ? List.copyOf(res) : Collections.emptyList();
            long fetchedAt = clock.millis();
            cachedMetarReports = new CachedList<>(items, fetchedAt);
            return DegradedData.live(items, Instant.ofEpochMilli(fetchedAt));
        } catch (Exception ex) {
            if (snapshot != null) {
                degradationTracker.recordStaleFallback("weather-ais", "getMetarReports", ex);
                return DegradedData.staleCache(
                        snapshot.items(), List.of("weather-ais"), Instant.ofEpochMilli(snapshot.fetchedAtMs()));
            }
            degradationTracker.recordFailure("weather-ais", "getMetarReports", ex);
            return DegradedData.unavailable("weather-ais");
        }
    }

    private record CachedList<T>(List<T> items, long fetchedAtMs) {
    }
}
