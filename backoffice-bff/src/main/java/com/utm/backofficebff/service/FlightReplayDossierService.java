package com.utm.backofficebff.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.utm.backofficebff.infrastructure.BffReactiveCache;
import com.utm.backofficebff.infrastructure.BffUpstreamWebClient;
import com.utm.backofficebff.infrastructure.BffUpstreamWebClient.UpstreamResult;
import com.utm.backofficebff.viewmodel.FlightReplayDossierVm;
import com.utm.contracts.config.UtmServiceUrlsProperties;
import com.utm.starter.config.CommonJacksonConfig;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriUtils;
import reactor.core.publisher.Mono;

@Service
public class FlightReplayDossierService {

    private final BffUpstreamWebClient upstreamClient;
    private final UtmServiceUrlsProperties serviceUrls;
    private final BffReactiveCache cache;

    public FlightReplayDossierService(
            BffUpstreamWebClient upstreamClient,
            UtmServiceUrlsProperties serviceUrls,
            BffReactiveCache cache) {
        this.upstreamClient = upstreamClient;
        this.serviceUrls = serviceUrls;
        this.cache = cache;
    }

    public Mono<FlightReplayDossierVm> getReplayDossier(
            String flightId,
            String bearerToken,
            String acceptLanguage) {
        String encodedFlightId = encodeSegment(flightId);
        String flightOpsUrl = serviceUrls.normalizedFlightOpsUrl();

        return upstreamClient.getRequiredMap(
                        flightOpsUrl,
                        "/api/v1/flights/" + encodedFlightId,
                        bearerToken,
                        acceptLanguage)
                .flatMap(flight -> fetchSecondaryStreams(flightId, encodedFlightId, flight, bearerToken, acceptLanguage));
    }

    private Mono<FlightReplayDossierVm> fetchSecondaryStreams(
            String flightId,
            String encodedFlightId,
            Map<String, Object> flight,
            String bearerToken,
            String acceptLanguage) {
        String flightOpsUrl = serviceUrls.normalizedFlightOpsUrl();
        String telemetryUrl = serviceUrls.normalizedTelemetryGatewayUrl();
        String registryUrl = serviceUrls.normalizedRegistryUrl();
        String safetyUrl = serviceUrls.normalizedSafetyUrl();

        String droneId = textField(flight, "droneId");
        Set<String> initialHubIds = collectFlightHubIds(flight);

        Mono<UpstreamResult<Optional<Map<String, Object>>>> conformanceMono = upstreamClient.getOptionalMap(
                flightOpsUrl,
                "/api/v1/flights/" + encodedFlightId + "/conformance",
                bearerToken,
                acceptLanguage,
                "flight-ops-conformance",
                "getFlightConformance",
                true);

        Mono<UpstreamResult<List<Map<String, Object>>>> telemetryMono = upstreamClient.getOptionalList(
                telemetryUrl,
                "/api/v1/telemetry/flight/" + encodedFlightId,
                bearerToken,
                acceptLanguage,
                "telemetry-gateway",
                "getFlightTelemetryHistory",
                true);

        Mono<UpstreamResult<List<Map<String, Object>>>> commandsMono = upstreamClient.getOptionalList(
                registryUrl,
                "/api/v1/commands/flight/" + encodedFlightId,
                bearerToken,
                acceptLanguage,
                "registry-commands",
                "getCommandsByFlightId",
                true);

        Mono<UpstreamResult<List<Map<String, Object>>>> airspaceMono = cache.getCatalogList(
                "catalog:airspace:active",
                () -> upstreamClient.getOptionalList(
                        registryUrl,
                        "/api/v1/airspace/zones?status=active&limit=0",
                        bearerToken,
                        acceptLanguage,
                        "registry-airspace",
                        "getActiveAirspaceZones",
                        false));

        Mono<UpstreamResult<List<Map<String, Object>>>> conflictsMono = upstreamClient.getOptionalList(
                safetyUrl,
                "/api/v1/conflicts?flightId=" + encodeQuery(flightId),
                bearerToken,
                acceptLanguage,
                "safety-conflicts",
                "getFlightConflicts",
                false);

        String incidentsPath = (droneId != null && !droneId.isBlank())
                ? "/api/v1/emergency/incidents?droneId=" + encodeQuery(droneId) + "&limit=200"
                : "/api/v1/emergency/incidents?limit=200";
        Mono<UpstreamResult<List<Map<String, Object>>>> incidentsMono = upstreamClient.getOptionalList(
                safetyUrl,
                incidentsPath,
                bearerToken,
                acceptLanguage,
                "safety-emergency",
                "getFlightEmergencyIncidents",
                false);

        Mono<UpstreamResult<Optional<Map<String, Object>>>> droneMono = (droneId != null && !droneId.isBlank())
                ? upstreamClient.getOptionalMap(
                        registryUrl,
                        "/api/v1/drones/" + encodeSegment(droneId),
                        bearerToken,
                        acceptLanguage,
                        "registry-drone",
                        "getDroneById",
                        true)
                : Mono.just(UpstreamResult.live(Optional.empty()));

        Mono<UpstreamResult<Map<String, Map<String, Object>>>> hubsMono =
                fetchHubsByIds(initialHubIds, registryUrl, bearerToken, acceptLanguage);

        return Mono.zip(
                        conformanceMono,
                        telemetryMono,
                        commandsMono,
                        airspaceMono,
                        conflictsMono,
                        incidentsMono,
                        droneMono,
                        hubsMono)
                .flatMap(tuple -> {
                    UpstreamResult<Optional<Map<String, Object>>> conformanceRes = tuple.getT1();
                    UpstreamResult<List<Map<String, Object>>> telemetryRes = tuple.getT2();
                    UpstreamResult<List<Map<String, Object>>> commandsRes = tuple.getT3();
                    UpstreamResult<List<Map<String, Object>>> airspaceRes = tuple.getT4();
                    UpstreamResult<List<Map<String, Object>>> conflictsRes = tuple.getT5();
                    UpstreamResult<List<Map<String, Object>>> incidentsRes = tuple.getT6();
                    UpstreamResult<Optional<Map<String, Object>>> droneRes = tuple.getT7();
                    UpstreamResult<Map<String, Map<String, Object>>> hubsRes = tuple.getT8();

                    Set<String> extraHubIds = collectCommandHubIds(commandsRes.value());
                    extraHubIds.removeAll(initialHubIds);

                    Mono<UpstreamResult<Map<String, Map<String, Object>>>> extraHubsMono = extraHubIds.isEmpty()
                            ? Mono.just(UpstreamResult.live(Map.of()))
                            : fetchHubsByIds(extraHubIds, registryUrl, bearerToken, acceptLanguage);

                    return extraHubsMono.map(extraHubsRes -> {
                        Map<String, Map<String, Object>> mergedHubs = new LinkedHashMap<>(hubsRes.value());
                        mergedHubs.putAll(extraHubsRes.value());

                        List<Map<String, Object>> matchingIncidents = incidentsRes.value().stream()
                                .filter(inc -> flightId.equals(textField(inc, "flightId")))
                                .toList();
                        List<Map<String, Object>> matchingConflicts = conflictsRes.value().stream()
                                .filter(c -> flightId.equals(textField(c, "primaryFlightId"))
                                        || flightId.equals(textField(c, "secondaryFlightId")))
                                .toList();

                        Set<String> degraded = new LinkedHashSet<>();
                        recordDegraded(degraded, conformanceRes, telemetryRes, commandsRes, airspaceRes,
                                conflictsRes, incidentsRes, droneRes, hubsRes, extraHubsRes);

                        return new FlightReplayDossierVm(
                                flight,
                                conformanceRes.value().orElse(null),
                                telemetryRes.value(),
                                commandsRes.value(),
                                airspaceRes.value(),
                                matchingConflicts,
                                matchingIncidents,
                                droneRes.value().orElse(null),
                                new ArrayList<>(mergedHubs.values()),
                                List.copyOf(degraded),
                                Instant.now());
                    });
                });
    }

    private Mono<UpstreamResult<Map<String, Map<String, Object>>>> fetchHubsByIds(
            Set<String> hubIds,
            String registryUrl,
            String bearerToken,
            String acceptLanguage) {
        if (hubIds.isEmpty()) {
            return Mono.just(UpstreamResult.live(Map.of()));
        }
        return cache.getOrLoadEntities("hub-full", hubIds, missingIds ->
                upstreamClient.postOptionalList(
                                registryUrl,
                                "/api/v1/hubs/batch",
                                Map.of("ids", missingIds),
                                bearerToken,
                                acceptLanguage,
                                "registry-hubs",
                                "getHubsByIds")
                        .map(res -> {
                            if (res.degraded()) {
                                return UpstreamResult.degraded(Map.of(), "registry-hubs");
                            }
                            Map<String, Map<String, Object>> hubs = new LinkedHashMap<>(res.value().size());
                            for (Map<String, Object> hub : res.value()) {
                                String id = textField(hub, "id");
                                if (id != null) {
                                    hubs.put(id, hub);
                                }
                            }
                            return UpstreamResult.live(hubs);
                        }));
    }

    private static Set<String> collectFlightHubIds(Map<String, Object> flight) {
        Set<String> hubIds = new LinkedHashSet<>();
        addIfPresent(hubIds, textField(flight, "departureHubId"));
        addIfPresent(hubIds, textField(flight, "arrivalHubId"));
        addIfPresent(hubIds, textField(flight, "actualLandingHubId"));
        return hubIds;
    }

    private static Set<String> collectCommandHubIds(List<Map<String, Object>> commands) {
        Set<String> hubIds = new LinkedHashSet<>();
        for (Map<String, Object> cmd : commands) {
            Object params = cmd.get("parameters");
            if (params instanceof Map<?, ?> map) {
                Object target = map.get("targetHubId");
                if (target instanceof String s) {
                    addIfPresent(hubIds, s);
                }
            } else if (params instanceof String raw && raw.contains("targetHubId")) {
                try {
                    JsonNode node = CommonJacksonConfig.SHARED_MAPPER.readTree(raw);
                    JsonNode target = node.get("targetHubId");
                    if (target != null && target.isTextual()) {
                        addIfPresent(hubIds, target.asText());
                    }
                } catch (Exception ignored) {
                    // Non-JSON command parameter payloads do not carry hub references.
                }
            }
        }
        return hubIds;
    }

    private static void addIfPresent(Set<String> target, String value) {
        if (value != null && !value.isBlank()) {
            target.add(value.trim());
        }
    }

    private static String textField(Map<String, Object> map, String key) {
        Object val = map.get(key);
        return (val instanceof String str && !str.isBlank()) ? str.trim() : null;
    }

    private static void recordDegraded(Set<String> degraded, UpstreamResult<?>... results) {
        for (UpstreamResult<?> res : results) {
            if (res.degraded() && res.source() != null) {
                degraded.add(res.source());
            }
        }
    }

    private static String encodeSegment(String value) {
        return UriUtils.encodePathSegment(value, StandardCharsets.UTF_8);
    }

    private static String encodeQuery(String value) {
        return UriUtils.encodeQueryParam(value, StandardCharsets.UTF_8);
    }
}
