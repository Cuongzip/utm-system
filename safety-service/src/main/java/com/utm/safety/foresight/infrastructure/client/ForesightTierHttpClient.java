package com.utm.safety.foresight.infrastructure.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.starter.config.CommonJacksonConfig;
import com.utm.contracts.common.DegradedData;
import com.utm.safety.foresight.api.viewmodel.client.AirspaceCheckPathClientVm;
import com.utm.safety.foresight.api.viewmodel.client.AirspaceZoneClientVm;
import com.utm.safety.foresight.api.viewmodel.client.AirspaceZoneListClientVm;
import com.utm.safety.foresight.api.viewmodel.client.FlightClientVm;
import com.utm.safety.foresight.api.viewmodel.client.FlightListClientVm;
import com.utm.safety.foresight.api.viewmodel.client.RoutePointVm;
import com.utm.safety.foresight.api.viewmodel.client.TelemetryClientVm;
import com.utm.safety.foresight.infrastructure.config.ForesightServiceUrlConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

@Component
@Slf4j
public class ForesightTierHttpClient {

    private static final long AIRSPACE_ZONES_CACHE_TTL_MS = 30_000L;
    private static final int AIRSPACE_ZONES_PAGE_SIZE = 500;
    private static final int MAX_AIRSPACE_ZONE_PAGES = 20;

    private final RestClient restClient;
    private final ForesightServiceUrlConfig serviceUrlConfig;
    private final ForesightSystemAuthHeaderSupport authHeaderSupport;
    private final ForesightUpstreamDegradationTracker degradationTracker;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    private volatile CachedList<AirspaceZoneClientVm> cachedAirspaceZones;

    public ForesightTierHttpClient(
            RestClient restClient,
            ForesightServiceUrlConfig serviceUrlConfig,
            ForesightSystemAuthHeaderSupport authHeaderSupport,
            ForesightUpstreamDegradationTracker degradationTracker,
            ObjectProvider<ObjectMapper> objectMapperProvider,
            Clock clock) {
        this.restClient = restClient;
        this.serviceUrlConfig = serviceUrlConfig;
        this.authHeaderSupport = authHeaderSupport;
        this.degradationTracker = degradationTracker;
        this.objectMapper = objectMapperProvider != null
                ? objectMapperProvider.getIfAvailable(() -> CommonJacksonConfig.SHARED_MAPPER)
                : CommonJacksonConfig.SHARED_MAPPER;
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    public DegradedData<Optional<FlightClientVm>> fetchFlightById(String flightId) {
        if (flightId == null || flightId.isBlank()) {
            return DegradedData.live(Optional.empty());
        }
        try {
            FlightClientVm body = restClient.get()
                    .uri(serviceUrlConfig.getFlightUrl() + "/api/v1/flights/{id}", flightId.trim())
                    .retrieve()
                    .body(FlightClientVm.class);
            return DegradedData.live(Optional.ofNullable(body));
        } catch (HttpClientErrorException.NotFound ex) {
            return DegradedData.live(Optional.empty());
        } catch (Exception ex) {
            if (ForesightUpstreamDegradationTracker.isNotFound(ex)) {
                return DegradedData.live(Optional.empty());
            }
            degradationTracker.recordFailure("flight-ops-service", "getFlightById", ex);
            return DegradedData.unavailable("flight-ops-service");
        }
    }

    public DegradedData<List<FlightClientVm>> fetchFlights(String status, String hubId) {
        try {
            StringBuilder uri = new StringBuilder(serviceUrlConfig.getFlightUrl() + "/api/v1/flights?limit=100");
            if (status != null && !status.isBlank()) {
                uri.append("&status=").append(status.trim());
            }
            if (hubId != null && !hubId.isBlank()) {
                uri.append("&hubId=").append(hubId.trim());
            }
            FlightListClientVm res = restClient.get().uri(uri.toString()).retrieve().body(FlightListClientVm.class);
            List<FlightClientVm> items = res != null && res.items() != null ? res.items() : Collections.emptyList();
            return DegradedData.live(items);
        } catch (Exception ex) {
            degradationTracker.recordFailure("flight-ops-service", "getFlights", ex);
            return DegradedData.unavailable("flight-ops-service");
        }
    }

    public DegradedData<Optional<TelemetryClientVm>> fetchLatestTelemetryByFlight(String flightId) {
        if (flightId == null || flightId.isBlank()) {
            return DegradedData.live(Optional.empty());
        }
        try {
            TelemetryClientVm body = restClient.get()
                    .uri(serviceUrlConfig.getTelemetryUrl() + "/api/v1/telemetry/flight/{id}/latest", flightId.trim())
                    .retrieve()
                    .body(TelemetryClientVm.class);
            return DegradedData.live(Optional.ofNullable(body));
        } catch (HttpClientErrorException.NotFound ex) {
            return DegradedData.live(Optional.empty());
        } catch (Exception ex) {
            if (ForesightUpstreamDegradationTracker.isNotFound(ex)) {
                return DegradedData.live(Optional.empty());
            }
            degradationTracker.recordFailure("telemetry-gateway-service", "getLatestTelemetryByFlight", ex);
            return DegradedData.unavailable("telemetry-gateway-service");
        }
    }

    public DegradedData<List<TelemetryClientVm>> fetchActiveTelemetry() {
        try {
            List<TelemetryClientVm> res = restClient.get()
                    .uri(serviceUrlConfig.getTelemetryUrl() + "/api/v1/telemetry/active")
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
            return DegradedData.live(res != null ? res : Collections.emptyList());
        } catch (Exception ex) {
            degradationTracker.recordFailure("telemetry-gateway-service", "getActiveTelemetry", ex);
            return DegradedData.unavailable("telemetry-gateway-service");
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
            degradationTracker.recordFailure("registry-service", "checkAirspacePath", ex);
            return DegradedData.unavailable("registry-service");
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
            List<AirspaceZoneClientVm> firstItems = res != null && res.items() != null
                    ? res.items()
                    : Collections.emptyList();
            List<AirspaceZoneClientVm> items;
            if (res != null && res.total() > firstItems.size()) {
                List<AirspaceZoneClientVm> all = new ArrayList<>((int) Math.min(res.total(),
                        (long) AIRSPACE_ZONES_PAGE_SIZE * MAX_AIRSPACE_ZONE_PAGES));
                int offset = 0;
                for (int page = 0; page < MAX_AIRSPACE_ZONE_PAGES && all.size() < res.total(); page++) {
                    AirspaceZoneListClientVm next = restClient.get()
                            .uri(serviceUrlConfig.getAirspaceUrl()
                                    + "/api/v1/airspace/zones?status=active&limit={limit}&offset={offset}",
                                    AIRSPACE_ZONES_PAGE_SIZE, offset)
                            .retrieve()
                            .body(AirspaceZoneListClientVm.class);
                    if (next == null || next.items() == null || next.items().isEmpty()) {
                        break;
                    }
                    all.addAll(next.items());
                    offset += next.items().size();
                }
                if (all.size() < res.total()) {
                    throw new IllegalStateException("Incomplete active airspace zone snapshot: loaded "
                            + all.size() + " of " + res.total());
                }
                items = List.copyOf(all);
            } else {
                items = firstItems.isEmpty() ? Collections.emptyList() : List.copyOf(firstItems);
            }
            long fetchedAt = clock.millis();
            cachedAirspaceZones = new CachedList<>(items, fetchedAt);
            return DegradedData.live(items, Instant.ofEpochMilli(fetchedAt));
        } catch (Exception ex) {
            if (snapshot != null) {
                degradationTracker.recordStaleFallback("registry-service", "getActiveAirspaceZones", ex);
                return DegradedData.staleCache(
                        snapshot.items(), List.of("registry-service"), Instant.ofEpochMilli(snapshot.fetchedAtMs()));
            }
            degradationTracker.recordFailure("registry-service", "getActiveAirspaceZones", ex);
            return DegradedData.unavailable("registry-service");
        }
    }

    public DegradedData<Boolean> sendDroneCommand(
            String droneId,
            String flightId,
            String commandType,
            int priority,
            Map<String, Object> parameters) {
        if (droneId == null || droneId.isBlank() || commandType == null || commandType.isBlank()) {
            return DegradedData.live(false);
        }
        try {
            String paramsJson = parameters != null && !parameters.isEmpty()
                    ? objectMapper.writeValueAsString(parameters)
                    : "{}";
            Map<String, Object> cmdBody = new LinkedHashMap<>();
            cmdBody.put("commandType", commandType.trim().toUpperCase(Locale.ROOT));
            if (flightId != null && !flightId.isBlank()) {
                cmdBody.put("flightId", flightId.trim());
            }
            cmdBody.put("priority", priority);
            cmdBody.put("parameters", paramsJson);

            restClient.post()
                    .uri(serviceUrlConfig.getDroneUrl() + "/api/v1/drones/{droneId}/commands", droneId.trim())
                    .headers(authHeaderSupport.systemAuthHeaders())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(cmdBody)
                    .retrieve()
                    .toBodilessEntity();
            log.info("Dispatched Foresight resolution C2 command {} to drone {} (flight={})",
                    commandType, droneId, flightId);
            return DegradedData.live(true);
        } catch (Exception ex) {
            degradationTracker.recordFailure("registry-service", "sendDroneCommand", ex);
            return DegradedData.unavailable("registry-service");
        }
    }

    private record CachedList<T>(List<T> items, long fetchedAtMs) {
    }
}
