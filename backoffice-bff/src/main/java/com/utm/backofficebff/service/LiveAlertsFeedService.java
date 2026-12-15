package com.utm.backofficebff.service;

import com.utm.backofficebff.infrastructure.BffUpstreamWebClient;
import com.utm.backofficebff.infrastructure.BffUpstreamWebClient.UpstreamResult;
import com.utm.backofficebff.viewmodel.EntityCodeEntryVm;
import com.utm.backofficebff.viewmodel.LiveAlertsFeedVm;
import com.utm.contracts.config.UtmServiceUrlsProperties;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriUtils;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Service
public class LiveAlertsFeedService {

    private static final int MAX_ENTITY_LOOKUPS = 50;
    private static final int LOOKUP_CONCURRENCY = 8;

    private final BffUpstreamWebClient upstreamClient;
    private final UtmServiceUrlsProperties serviceUrls;

    public LiveAlertsFeedService(
            BffUpstreamWebClient upstreamClient,
            UtmServiceUrlsProperties serviceUrls) {
        this.upstreamClient = upstreamClient;
        this.serviceUrls = serviceUrls;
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
        if (flightIds.isEmpty()) {
            return Mono.just(UpstreamResult.live(Map.of()));
        }
        String baseUrl = serviceUrls.normalizedFlightOpsUrl();
        return resolveByIds(
                flightIds,
                "flight-ops",
                id -> upstreamClient.getOptionalMap(
                        baseUrl,
                        "/api/v1/flights/" + encodeSegment(id),
                        bearerToken,
                        acceptLanguage,
                        "flight-ops",
                        "getFlightById",
                        true),
                (id, body) -> {
                    String flightNumber = textField(body, "flightNumber");
                    String status = textField(body, "status");
                    return new EntityCodeEntryVm(id, flightNumber, flightNumber, status);
                });
    }

    private Mono<UpstreamResult<Map<String, EntityCodeEntryVm>>> resolveDrones(
            Set<String> droneIds, String bearerToken, String acceptLanguage) {
        if (droneIds.isEmpty()) {
            return Mono.just(UpstreamResult.live(Map.of()));
        }
        String baseUrl = serviceUrls.normalizedRegistryUrl();
        return resolveByIds(
                droneIds,
                "registry-drones",
                id -> upstreamClient.getOptionalMap(
                        baseUrl,
                        "/api/v1/drones/" + encodeSegment(id) + "?enrich=false",
                        bearerToken,
                        acceptLanguage,
                        "registry-drones",
                        "getDroneById",
                        true),
                (id, body) -> {
                    String registration = textField(body, "registrationNumber");
                    String model = textField(body, "model");
                    String status = textField(body, "status");
                    return new EntityCodeEntryVm(id, registration != null ? registration : model, model, status);
                });
    }

    private Mono<UpstreamResult<Map<String, EntityCodeEntryVm>>> resolveHubs(
            Set<String> hubIds, String bearerToken, String acceptLanguage) {
        if (hubIds.isEmpty()) {
            return Mono.just(UpstreamResult.live(Map.of()));
        }
        String baseUrl = serviceUrls.normalizedRegistryUrl();
        return resolveByIds(
                hubIds,
                "registry-hubs",
                id -> upstreamClient.getOptionalMap(
                        baseUrl,
                        "/api/v1/hubs/" + encodeSegment(id),
                        bearerToken,
                        acceptLanguage,
                        "registry-hubs",
                        "getHubById",
                        true),
                (id, body) -> {
                    String code = textField(body, "code");
                    String name = textField(body, "name");
                    String status = textField(body, "status");
                    return new EntityCodeEntryVm(id, code != null ? code : name, name, status);
                });
    }

    private Mono<UpstreamResult<Map<String, EntityCodeEntryVm>>> resolveByIds(
            Set<String> ids,
            String source,
            java.util.function.Function<String, Mono<UpstreamResult<Optional<Map<String, Object>>>>> fetcher,
            java.util.function.BiFunction<String, Map<String, Object>, EntityCodeEntryVm> mapper) {
        record ResolvedItem(String id, UpstreamResult<Optional<Map<String, Object>>> result) {}
        return Flux.fromIterable(ids)
                .take(MAX_ENTITY_LOOKUPS)
                .flatMap(id -> fetcher.apply(id).map(res -> new ResolvedItem(id, res)), LOOKUP_CONCURRENCY)
                .collectList()
                .map(items -> {
                    Map<String, EntityCodeEntryVm> resolved = new LinkedHashMap<>();
                    boolean anyDegraded = false;
                    for (ResolvedItem item : items) {
                        if (item.result().degraded()) {
                            anyDegraded = true;
                        }
                        item.result().value().ifPresent(body -> resolved.put(item.id(), mapper.apply(item.id(), body)));
                    }
                    return anyDegraded
                            ? UpstreamResult.degraded(resolved, source)
                            : UpstreamResult.live(resolved);
                });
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

    private static String encodeSegment(String id) {
        return UriUtils.encodePathSegment(id, StandardCharsets.UTF_8);
    }
}
