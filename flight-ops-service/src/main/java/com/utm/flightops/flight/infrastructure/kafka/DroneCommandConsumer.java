package com.utm.flightops.flight.infrastructure.kafka;

import static com.utm.flightops.flight.infrastructure.kafka.DroneCommandKafkaListenerConfig.DRONE_COMMAND_LISTENER_CONTAINER_FACTORY;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.kafka.cdc.BaseCdcConsumer;
import com.utm.commonlibrary.kafka.cdc.RetrySupportDql;
import com.utm.commonlibrary.kafka.event.DroneCommandEvent;
import com.utm.flightops.flight.api.viewmodel.flight.FlightAbortVm;
import com.utm.flightops.flight.application.FlightConformanceService;
import com.utm.flightops.flight.application.FlightService;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.infrastructure.config.OptionalBeanProvider;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.MessageHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Headers;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Slf4j
@Service
public class DroneCommandConsumer extends BaseCdcConsumer<String, DroneCommandEvent> {

    private final FlightRepository flightRepository;
    private final FlightService flightService;
    private final ObjectMapper objectMapper;
    private final ObjectProvider<FlightConformanceService> conformanceServiceProvider;

    public DroneCommandConsumer(
            FlightRepository flightRepository,
            FlightService flightService,
            ObjectMapper objectMapper,
            ObjectProvider<FlightConformanceService> conformanceServiceProvider) {
        this.flightRepository = flightRepository;
        this.flightService = flightService;
        this.objectMapper = objectMapper;
        this.conformanceServiceProvider = conformanceServiceProvider;
    }

    public static DroneCommandConsumer createForTest(
            FlightRepository flightRepository,
            FlightService flightService,
            ObjectMapper objectMapper,
            FlightConformanceService conformanceService) {
        return new DroneCommandConsumer(
                flightRepository, flightService, objectMapper, OptionalBeanProvider.of(conformanceService));
    }

    @KafkaListener(
            id = "flight-drone-command",
            groupId = "${spring.kafka.consumer.group-id:flight-service}",
            topics = "${utm.kafka.topic.drone-commands:utm.drone.commands}",
            containerFactory = DRONE_COMMAND_LISTENER_CONTAINER_FACTORY)
    @RetrySupportDql(listenerContainerFactory = DRONE_COMMAND_LISTENER_CONTAINER_FACTORY)
    public void processMessage(
            @Header(value = KafkaHeaders.RECEIVED_KEY, required = false) String key,
            @Payload(required = false) DroneCommandEvent event,
            @Headers MessageHeaders headers) {
        processMessage(key, event, headers, this::onCommandReceived);
    }

    public void onCommandReceived(String key, DroneCommandEvent event) {
        if (event == null || event.flightId() == null || event.flightId().isBlank()
                || event.commandType() == null || event.commandType().isBlank()) {
            return;
        }
        String cmdType = event.commandType().trim().toUpperCase(Locale.ROOT);
        Flight flight = flightRepository.findById(event.flightId()).orElse(null);
        if (flight == null) {
            return;
        }
        FlightConformanceService conformanceService = conformanceServiceProvider != null
                ? conformanceServiceProvider.getIfAvailable()
                : null;

        try {
            if ("TAKEOFF".equals(cmdType) && flight.getStatus() == FlightStatus.AUTHORIZED) {
                flightService.startFlight(flight.getId());
                log.info("Started authorized flight {} on C2 TAKEOFF command", flight.getId());
                return;
            }
            if (flight.getStatus() != FlightStatus.ACTIVE && flight.getStatus() != FlightStatus.DIVERTED) {
                return;
            }
            if (isFlightOrchestratedCommand(event.parameters())) {
                log.debug("Skipping echoed flight-orchestrated {} command for flight {}", cmdType, flight.getId());
                return;
            }
            if ("RTL".equals(cmdType)) {
                if (conformanceService != null) {
                    conformanceService.clearCommandedAltitudeOverride(flight.getId());
                }
                List<List<Double>> backtrackCorridor = extractWaypointsCorridor(event.parameters());
                if (backtrackCorridor.size() >= 2) {
                    flightService.returnToHome(
                            flight.getId(),
                            "C2 RTH backtrack command issued for drone " + event.droneId(),
                            backtrackCorridor);
                } else {
                    flightService.returnToHome(flight.getId(), "C2 RTH command issued for drone " + event.droneId());
                }
                log.info("Updated flight {} corridor to RTH toward departure hub", flight.getId());
            } else if ("RESUME".equals(cmdType)) {
                if (conformanceService != null) {
                    conformanceService.releaseCommandedAltitudeOverrideWithGrace(flight.getId(), 25L);
                }
                if (flight.getStatus() == FlightStatus.DIVERTED) {
                    flightService.resumePlannedRoute(flight.getId());
                    log.info("Resumed active flight corridor for flight {}", flight.getId());
                }
            } else if ("GOTO".equals(cmdType) && event.parameters() != null && !event.parameters().isBlank()) {
                if (conformanceService != null) {
                    conformanceService.clearCommandedAltitudeOverride(flight.getId());
                }
                JsonNode params = objectMapper.readTree(event.parameters());
                String targetHubId = params.hasNonNull("targetHubId") ? params.get("targetHubId").asText() : null;
                String incidentId = params.hasNonNull("incidentId") ? params.get("incidentId").asText() : null;
                if (targetHubId != null && !targetHubId.isBlank()) {
                    String divertReason = (incidentId != null && !incidentId.isBlank())
                            ? "Emergency divert command for incident " + incidentId
                            : "Operator GOTO hub diversion command";
                    flightService.divertFlight(flight.getId(), targetHubId, divertReason);
                    log.info("Diverted flight {} to hub {} due to C2 GOTO command", flight.getId(), targetHubId);
                } else {
                    Double targetLat = extractDouble(params, "latitude", "lat");
                    Double targetLon = extractDouble(params, "longitude", "lon", "lng");
                    Double targetAlt = extractDouble(params, "altitude", "alt", "targetAltitude");
                    if (targetLat != null && targetLon != null) {
                        flightService.tacticalGoto(flight.getId(), targetLat, targetLon, targetAlt);
                        log.info("Updated flight {} corridor to tactical GOTO [{}, {}]",
                                flight.getId(), targetLat, targetLon);
                    }
                }
            } else if (("SET_ALTITUDE".equals(cmdType) || "CLIMB".equals(cmdType) || "DESCEND".equals(cmdType))
                    && event.parameters() != null && !event.parameters().isBlank()) {
                JsonNode params = objectMapper.readTree(event.parameters());
                Double targetAlt = extractDouble(params, "targetAltitude", "targetAltitudeM", "altitude", "alt");
                if (conformanceService != null && targetAlt != null) {
                    conformanceService.recordCommandedAltitudeOverride(flight.getId(), targetAlt);
                }
                log.debug("Observed tactical C2 {} (targetAlt={}) for flight {}; preserving immutable ATC plannedRoute",
                        cmdType, targetAlt, flight.getId());
            } else if ("LAND".equals(cmdType)) {
                if (conformanceService != null) {
                    conformanceService.clearCommandedAltitudeOverride(flight.getId());
                }
            } else if ("EMERGENCY_STOP".equals(cmdType)) {
                if (conformanceService != null) {
                    conformanceService.clearCommandedAltitudeOverride(flight.getId());
                }
                flightService.abortFlight(flight.getId(),
                        new FlightAbortVm("Emergency stop command executed for drone " + event.droneId()));
                log.warn("Aborted active flight {} due to C2 EMERGENCY_STOP command", flight.getId());
            }
        } catch (Exception ex) {
            log.warn("Failed to apply C2 command {} to flight {}: {}", cmdType, flight.getId(), ex.getMessage());
        }
    }

    private boolean isFlightOrchestratedCommand(String rawParams) {
        if (rawParams == null || rawParams.isBlank()) {
            return false;
        }
        try {
            JsonNode params = objectMapper.readTree(rawParams);
            JsonNode sourceNode = params.get("source");
            if (sourceNode != null && sourceNode.isTextual()) {
                String source = sourceNode.asText().trim();
                return "flight-rth".equalsIgnoreCase(source)
                        || "flight-rth-fallback".equalsIgnoreCase(source)
                        || "flight-divert".equalsIgnoreCase(source);
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private Double extractDouble(JsonNode node, String... fieldNames) {
        if (node == null || !node.isObject()) {
            return null;
        }
        for (String field : fieldNames) {
            JsonNode val = node.get(field);
            if (val != null && val.isNumber()) {
                return val.asDouble();
            }
            if (val != null && val.isTextual()) {
                try {
                    return Double.parseDouble(val.asText().trim());
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return null;
    }

    private List<List<Double>> extractWaypointsCorridor(String rawParams) {
        if (rawParams == null || rawParams.isBlank()) {
            return List.of();
        }
        try {
            JsonNode params = objectMapper.readTree(rawParams);
            JsonNode wps = params.get("waypoints");
            if (wps == null || !wps.isArray() || wps.size() < 2) {
                return List.of();
            }
            List<List<Double>> coords = new ArrayList<>(wps.size());
            for (JsonNode wp : wps) {
                Double lat = extractDouble(wp, "lat", "latitude");
                Double lon = extractDouble(wp, "lon", "lng", "longitude");
                Double alt = extractDouble(wp, "alt", "altitude");
                if (lat != null && lon != null) {
                    coords.add(alt != null ? List.of(lon, lat, alt) : List.of(lon, lat));
                }
            }
            return coords.size() >= 2 ? coords : List.of();
        } catch (Exception ex) {
            log.debug("Failed to parse backtrack waypoints from C2 parameters: {}", ex.getMessage());
            return List.of();
        }
    }
}
