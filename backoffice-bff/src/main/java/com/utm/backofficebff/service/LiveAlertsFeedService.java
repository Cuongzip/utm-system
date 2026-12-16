package com.utm.backofficebff.service;

import com.utm.backofficebff.infrastructure.BffReactiveCache;
import com.utm.backofficebff.infrastructure.BffUpstreamWebClient;
import com.utm.backofficebff.infrastructure.BffUpstreamWebClient.UpstreamResult;
import com.utm.backofficebff.viewmodel.EntityCodeEntryVm;
import com.utm.backofficebff.viewmodel.LiveAlertsFeedVm;
import com.utm.contracts.config.UtmServiceUrlsProperties;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

@Service
public class LiveAlertsFeedService {

    private static final int MAX_ENTITY_LOOKUPS = 50;

    private final BffUpstreamWebClient upstreamClient;
    private final UtmServiceUrlsProperties serviceUrls;
    private final BffReactiveCache cache;

    public LiveAlertsFeedService(
            BffUpstreamWebClient upstreamClient,
            UtmServiceUrlsProperties serviceUrls,
            BffReactiveCache cache) {
        this.upstreamClient = upstreamClient;
        this.serviceUrls = serviceUrls;
        this.cache = cache;
    }

    public Mono<LiveAlertsFeedVm> getLiveFeed(String bearerToken, String acceptLanguage) {
        String safetyUrl = serviceUrls.normalizedSafetyUrl();
        Mono<UpstreamResult<List<Map<String, Object>>>> alertsMono = upstreamClient.getOptionalList(
                safetyUrl, "/api/v1/alerts/active", bearerToken, acceptLanguage,
                "safety-alerts", "getActiveAlerts", false);
        Mono<UpstreamResult<List<Map<String, Object>>>> activeIncidentsMono = upstreamClient.getOptionalList(
                safetyUrl, "/api/v1/emergency/incidents/active", bearerToken, acceptLanguage,
                "safety-emergency-active", "getActiveIncidents", false);
        Mono<UpstreamResult<List<Map<String, Object>>>> pendingIncidentsMono = upstreamClient.getOptionalList(
                safetyUrl, "/api/v1/emergency/incidents/pending", bearerToken, acceptLanguage,
                "safety-emergency-pending", "getPendingConfirmations", false);

        return Mono.zip(alertsMono, activeIncidentsMono, pendingIncidentsMono)
                .flatMap(tuple -> {
                    UpstreamResult<List<Map<String, Object>>> alertsRes = tuple.getT1();
                    UpstreamResult<List<Map<String, Object>>> activeRes = tuple.getT2();
                    UpstreamResult<List<Map<String, Object>>> pendingRes = tuple.getT3();

                    Set<String> flightIds = new LinkedHashSet<>();
                    Set<String> droneIds = new LinkedHashSet<>();
                    Set<String> hubIds = new LinkedHashSet<>();
                    collectEntityIds(alertsRes.value(), activeRes.value(), pendingRes.value(),
                            flightIds, droneIds, hubIds);

                    Mono<UpstreamResult<Map<String, EntityCodeEntryVm>>> flightsMono =
                            resolveFlights(flightIds, bearerToken, acceptLanguage);
                    Mono<UpstreamResult<Map<String, EntityCodeEntryVm>>> dronesMono =
                            resolveDrones(droneIds, bearerToken, acceptLanguage);
                    Mono<UpstreamResult<Map<String, EntityCodeEntryVm>>> hubsMono =
                            resolveHubs(hubIds, bearerToken, acceptLanguage);

                    return Mono.zip(flightsMono, dronesMono, hubsMono)
                            .map(entityTuple -> {
                                Set<String> degraded = new LinkedHashSet<>();
                                recordDegraded(degraded, alertsRes, activeRes, pendingRes,
                                        entityTuple.getT1(), entityTuple.getT2(), entityTuple.getT3());
                                return new LiveAlertsFeedVm(
                                        alertsRes.value(),
                                        activeRes.value(),
                                        pendingRes.value(),
                                        entityTuple.getT1().value(),
                                        entityTuple.getT2().value(),
                                        entityTuple.getT3().value(),
                                        List.copyOf(degraded),
                                        Instant.now());
                            });
                });
    }

    private Mono<UpstreamResult<Map<String, EntityCodeEntryVm>>> resolveFlights(
            Set<String> flightIds, String bearerToken, String acceptLanguage) {
        return resolveByIds(
                "flight-summary",
                flightIds,
                serviceUrls.normalizedFlightOpsUrl(),
                "/api/v1/flights/batch",
                bearerToken,
                acceptLanguage,
                "flight-ops",
                "getFlightsByIds",
                (id, body) -> {
                    String flightNumber = textField(body, "flightNumber");
                    String status = textField(body, "status");
                    return new EntityCodeEntryVm(id, flightNumber, flightNumber, status);
                });
    }

    private Mono<UpstreamResult<Map<String, EntityCodeEntryVm>>> resolveDrones(
            Set<String> droneIds, String bearerToken, String acceptLanguage) {
        return resolveByIds(
                "drone-summary",
                droneIds,
                serviceUrls.normalizedRegistryUrl(),
                "/api/v1/drones/batch",
                bearerToken,
                acceptLanguage,
                "registry-drones",
                "getDronesByIds",
                (id, body) -> {
                    String registration = textField(body, "registrationNumber");
                    String model = textField(body, "model");
                    String status = textField(body, "status");
                    return new EntityCodeEntryVm(id, registration != null ? registration : model, model, status);
                });
    }

    private Mono<UpstreamResult<Map<String, EntityCodeEntryVm>>> resolveHubs(
            Set<String> hubIds, String bearerToken, String acceptLanguage) {
        return resolveByIds(
                "hub-summary",
                hubIds,
                serviceUrls.normalizedRegistryUrl(),
                "/api/v1/hubs/batch",
                bearerToken,
                acceptLanguage,
                "registry-hubs",
                "getHubsByIds",
                (id, body) -> {
                    String code = textField(body, "code");
                    String name = textField(body, "name");
                    String status = textField(body, "status");
                    return new EntityCodeEntryVm(id, code != null ? code : name, name, status);
                });
    }

    private Mono<UpstreamResult<Map<String, EntityCodeEntryVm>>> resolveByIds(
            String cacheNamespace,
            Set<String> ids,
            String baseUrl,
            String batchPath,
            String bearerToken,
            String acceptLanguage,
            String source,
            String operation,
            BiFunction<String, Map<String, Object>, EntityCodeEntryVm> mapper) {
        if (ids.isEmpty()) {
            return Mono.just(UpstreamResult.live(Map.of()));
        }
        List<String> limited = new ArrayList<>(Math.min(ids.size(), MAX_ENTITY_LOOKUPS));
        for (String id : ids) {
            if (limited.size() >= MAX_ENTITY_LOOKUPS) {
                break;
            }
            limited.add(id);
        }
        return cache.getOrLoadEntities(cacheNamespace, limited, missingIds ->
                upstreamClient.postOptionalList(
                                baseUrl,
                                batchPath,
                                Map.of("ids", missingIds),
                                bearerToken,
                                acceptLanguage,
                                source,
                                operation)
                        .map(res -> {
                            if (res.degraded()) {
                                return UpstreamResult.degraded(Map.of(), source);
                            }
                            Map<String, EntityCodeEntryVm> resolved = new LinkedHashMap<>(res.value().size());
                            for (Map<String, Object> body : res.value()) {
                                String id = textField(body, "id");
                                if (id != null) {
                                    resolved.put(id, mapper.apply(id, body));
                                }
                            }
                            return UpstreamResult.live(resolved);
                        }));
    }

    private void collectEntityIds(
            List<Map<String, Object>> alerts,
            List<Map<String, Object>> activeIncidents,
            List<Map<String, Object>> pendingIncidents,
            Set<String> flightIds,
            Set<String> droneIds,
            Set<String> hubIds) {
        for (Map<String, Object> alert : alerts) {
            extractFromMap(alert, flightIds, droneIds, hubIds);
            if (alert.get("detailsJson") instanceof Map<?, ?> details) {
                extractFromRawMap(details, flightIds, droneIds, hubIds);
            }
        }
        for (Map<String, Object> incident : activeIncidents) {
            extractFromMap(incident, flightIds, droneIds, hubIds);
            if (incident.get("detectionData") instanceof Map<?, ?> data) {
                extractFromRawMap(data, flightIds, droneIds, hubIds);
            }
        }
        for (Map<String, Object> pending : pendingIncidents) {
            extractFromMap(pending, flightIds, droneIds, hubIds);
            if (pending.get("incident") instanceof Map<?, ?> nestedIncident) {
                extractFromRawMap(nestedIncident, flightIds, droneIds, hubIds);
            }
        }
    }

    private void extractFromMap(
            Map<String, Object> map,
            Set<String> flightIds,
            Set<String> droneIds,
            Set<String> hubIds) {
        addIfPresent(flightIds, textField(map, "flightId"));
        addIfPresent(flightIds, textField(map, "primaryFlightId"));
        addIfPresent(flightIds, textField(map, "secondaryFlightId"));
        addIfPresent(droneIds, textField(map, "droneId"));
        addIfPresent(hubIds, textField(map, "hubId"));
        addIfPresent(hubIds, textField(map, "departureHubId"));
        addIfPresent(hubIds, textField(map, "arrivalHubId"));
        addIfPresent(hubIds, textField(map, "targetHubId"));
    }

    private void extractFromRawMap(
            Map<?, ?> raw,
            Set<String> flightIds,
            Set<String> droneIds,
            Set<String> hubIds) {
        addIfPresent(flightIds, rawText(raw, "flightId"));
        addIfPresent(flightIds, rawText(raw, "primaryFlightId"));
        addIfPresent(flightIds, rawText(raw, "secondaryFlightId"));
        addIfPresent(droneIds, rawText(raw, "droneId"));
        addIfPresent(hubIds, rawText(raw, "hubId"));
        addIfPresent(hubIds, rawText(raw, "departureHubId"));
        addIfPresent(hubIds, rawText(raw, "arrivalHubId"));
        addIfPresent(hubIds, rawText(raw, "targetHubId"));
    }

    private static void addIfPresent(Set<String> target, String value) {
        if (value != null && !value.isBlank()) {
            target.add(value.trim());
        }
    }

    private static String textField(Map<String, Object> map, String key) {
        return rawText(map, key);
    }

    private static String rawText(Map<?, ?> map, String key) {
        Object val = map.get(key);
        if (val instanceof String str && !str.isBlank()) {
            return str.trim();
        }
        return null;
    }

    private static void recordDegraded(Set<String> degraded, UpstreamResult<?>... results) {
        for (UpstreamResult<?> res : results) {
            if (res.degraded() && res.source() != null) {
                degraded.add(res.source());
            }
        }
    }
}
