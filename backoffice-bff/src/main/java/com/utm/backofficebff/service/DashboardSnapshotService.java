package com.utm.backofficebff.service;

import com.utm.backofficebff.infrastructure.BffReactiveCache;
import com.utm.backofficebff.infrastructure.BffUpstreamWebClient;
import com.utm.backofficebff.infrastructure.BffUpstreamWebClient.UpstreamResult;
import com.utm.backofficebff.viewmodel.DashboardSnapshotVm;
import com.utm.backofficebff.viewmodel.DashboardSummaryVm;
import com.utm.contracts.config.UtmServiceUrlsProperties;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

@Service
public class DashboardSnapshotService {

    private static final Set<String> ACTIVE_FLIGHT_STATUSES = Set.of("active", "diverted");
    private static final String ACTIVE_HUB_STATUS = "active";

    private final BffUpstreamWebClient upstreamClient;
    private final UtmServiceUrlsProperties serviceUrls;
    private final BffReactiveCache cache;

    public DashboardSnapshotService(
            BffUpstreamWebClient upstreamClient,
            UtmServiceUrlsProperties serviceUrls,
            BffReactiveCache cache) {
        this.upstreamClient = upstreamClient;
        this.serviceUrls = serviceUrls;
        this.cache = cache;
    }

    public Mono<DashboardSnapshotVm> getSnapshot(String bearerToken, String acceptLanguage) {
        String registryUrl = serviceUrls.normalizedRegistryUrl();
        String flightOpsUrl = serviceUrls.normalizedFlightOpsUrl();
        String safetyUrl = serviceUrls.normalizedSafetyUrl();
        String externalAisUrl = serviceUrls.normalizedExternalAisAiUrl();

        Mono<UpstreamResult<List<Map<String, Object>>>> flightsMono = cache.getCatalogList(
                "catalog:flights",
                () -> upstreamClient.getOptionalList(
                        flightOpsUrl, "/api/v1/flights?limit=0", bearerToken, acceptLanguage,
                        "flight-ops", "getAllFlights", false));
        Mono<UpstreamResult<List<Map<String, Object>>>> hubsMono = cache.getCatalogList(
                "catalog:hubs",
                () -> upstreamClient.getOptionalList(
                        registryUrl, "/api/v1/hubs?limit=0", bearerToken, acceptLanguage,
                        "registry-hubs", "getAllHubs", false));
        Mono<UpstreamResult<List<Map<String, Object>>>> dronesMono = cache.getCatalogList(
                "catalog:drones",
                () -> upstreamClient.getOptionalList(
                        registryUrl, "/api/v1/drones?limit=0", bearerToken, acceptLanguage,
                        "registry-drones", "getAllDrones", false));
        Mono<UpstreamResult<List<Map<String, Object>>>> airspaceMono = cache.getCatalogList(
                "catalog:airspace",
                () -> upstreamClient.getOptionalList(
                        registryUrl, "/api/v1/airspace/zones?limit=0", bearerToken, acceptLanguage,
                        "registry-airspace", "getAllAirspaceZones", false));
        Mono<UpstreamResult<List<Map<String, Object>>>> conflictsMono = upstreamClient.getOptionalList(
                safetyUrl, "/api/v1/conflicts/active", bearerToken, acceptLanguage,
                "safety-conflicts", "getActiveConflicts", false);
        Mono<UpstreamResult<List<Map<String, Object>>>> incidentsMono = upstreamClient.getOptionalList(
                safetyUrl, "/api/v1/emergency/incidents/active", bearerToken, acceptLanguage,
                "safety-emergency", "getActiveIncidents", false);
        Mono<UpstreamResult<List<Map<String, Object>>>> alertsMono = upstreamClient.getOptionalList(
                safetyUrl, "/api/v1/alerts/active", bearerToken, acceptLanguage,
                "safety-alerts", "getActiveAlerts", false);
        Mono<UpstreamResult<List<Map<String, Object>>>> weatherMono = upstreamClient.getOptionalList(
                externalAisUrl, "/api/v1/weather/sigmet", bearerToken, acceptLanguage,
                "external-ais-ai", "getWeatherSigmet", false);

        return Mono.zip(
                        flightsMono,
                        hubsMono,
                        dronesMono,
                        airspaceMono,
                        conflictsMono,
                        incidentsMono,
                        alertsMono,
                        weatherMono)
                .map(tuple -> {
                    UpstreamResult<List<Map<String, Object>>> flightsRes = tuple.getT1();
                    UpstreamResult<List<Map<String, Object>>> hubsRes = tuple.getT2();
                    UpstreamResult<List<Map<String, Object>>> dronesRes = tuple.getT3();
                    UpstreamResult<List<Map<String, Object>>> airspaceRes = tuple.getT4();
                    UpstreamResult<List<Map<String, Object>>> conflictsRes = tuple.getT5();
                    UpstreamResult<List<Map<String, Object>>> incidentsRes = tuple.getT6();
                    UpstreamResult<List<Map<String, Object>>> alertsRes = tuple.getT7();
                    UpstreamResult<List<Map<String, Object>>> weatherRes = tuple.getT8();

                    List<Map<String, Object>> allFlights = flightsRes.value();
                    List<Map<String, Object>> activeFlights = allFlights.stream()
                            .filter(DashboardSnapshotService::isActiveFlight)
                            .toList();

                    List<Map<String, Object>> hubs = hubsRes.value();
                    int onlineHubs = (int) hubs.stream()
                            .filter(DashboardSnapshotService::isOnlineHub)
                            .count();

                    DashboardSummaryVm summary = new DashboardSummaryVm(
                            allFlights.size(),
                            activeFlights.size(),
                            hubs.size(),
                            onlineHubs,
                            dronesRes.value().size(),
                            conflictsRes.value().size(),
                            incidentsRes.value().size(),
                            alertsRes.value().size(),
                            weatherRes.value().size());

                    Set<String> degraded = new LinkedHashSet<>();
                    recordDegraded(degraded, flightsRes, hubsRes, dronesRes, airspaceRes,
                            conflictsRes, incidentsRes, alertsRes, weatherRes);

                    return new DashboardSnapshotVm(
                            allFlights,
                            activeFlights,
                            hubs,
                            dronesRes.value(),
                            airspaceRes.value(),
                            conflictsRes.value(),
                            incidentsRes.value(),
                            alertsRes.value(),
                            weatherRes.value(),
                            summary,
                            List.copyOf(degraded),
                            Instant.now());
                });
    }

    private static boolean isActiveFlight(Map<String, Object> flight) {
        Object status = flight.get("status");
        return status instanceof String s && ACTIVE_FLIGHT_STATUSES.contains(s.trim().toLowerCase(Locale.ROOT));
    }

    private static boolean isOnlineHub(Map<String, Object> hub) {
        Object status = hub.get("status");
        if (!(status instanceof String s) || s.isBlank()) {
            return true;
        }
        return ACTIVE_HUB_STATUS.equals(s.trim().toLowerCase(Locale.ROOT));
    }

    private static void recordDegraded(Set<String> degraded, UpstreamResult<?>... results) {
        for (UpstreamResult<?> res : results) {
            if (res.degraded() && res.source() != null) {
                degraded.add(res.source());
            }
        }
    }
}
