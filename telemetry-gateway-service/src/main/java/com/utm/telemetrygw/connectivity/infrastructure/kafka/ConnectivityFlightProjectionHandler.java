package com.utm.telemetrygw.connectivity.infrastructure.kafka;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.ConnectivityActiveFlightProjection;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.ConnectivityActiveFlightProjectionRepository;
import com.utm.contracts.event.FlightLifecycleContractEvent;
import com.utm.contracts.event.FlightLifecycleContractEvent.WaypointSummary;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

@Slf4j
@Service
public class ConnectivityFlightProjectionHandler {

    public static final String ACTIVE_FLIGHT_REDIS_PREFIX = "utm:flight:active:drone:";
    private static final Duration ACTIVE_FLIGHT_REDIS_TTL = Duration.ofHours(4);

    private static final List<String> ACTIVE_STATUSES = List.of("ACTIVE", "DIVERTED");
    private static final Set<String> HANDLED_EVENT_TYPES = Set.of(
            FlightLifecycleContractEvent.FLIGHT_CREATED,
            FlightLifecycleContractEvent.FLIGHT_UPDATED,
            FlightLifecycleContractEvent.FLIGHT_AUTHORIZED,
            FlightLifecycleContractEvent.FLIGHT_STARTED,
            FlightLifecycleContractEvent.FLIGHT_DIVERTED,
            FlightLifecycleContractEvent.FLIGHT_EMERGENCY_LANDING,
            FlightLifecycleContractEvent.FLIGHT_COMPLETED,
            FlightLifecycleContractEvent.FLIGHT_CANCELLED,
            FlightLifecycleContractEvent.FLIGHT_REJECTED);
    private static final Set<String> ALLOWED_STATUSES = Set.of(
            "PLANNED", "SCHEDULED", "AUTHORIZED", "ACTIVE", "DIVERTED",
            "EMERGENCY_LANDING", "COMPLETED", "CANCELLED");
    private static final TypeReference<List<List<Double>>> ROUTE_TYPE = new TypeReference<>() {
    };
    private static final TypeReference<List<WaypointSummary>> WAYPOINTS_TYPE = new TypeReference<>() {
    };

    private final ConnectivityActiveFlightProjectionRepository projectionRepository;
    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ObjectMapper objectMapper;

    public ConnectivityFlightProjectionHandler(
            ConnectivityActiveFlightProjectionRepository projectionRepository,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider) {
        this.projectionRepository = projectionRepository;
        this.redisTemplateProvider = redisTemplateProvider;
        ObjectMapper resolved = objectMapperProvider != null ? objectMapperProvider.getIfAvailable() : null;
        this.objectMapper = resolved != null ? resolved : CommonJacksonConfig.SHARED_MAPPER;
    }

    public static String activeFlightRedisKey(String droneId) {
        return ACTIVE_FLIGHT_REDIS_PREFIX + droneId.trim();
    }

    @Transactional
    public void handle(FlightLifecycleContractEvent event) {
        if (event == null || event.flightId() == null || event.flightId().isBlank()
                || event.droneId() == null || event.droneId().isBlank()
                || event.eventType() == null) {
            return;
        }
        String eventType = event.eventType().trim();
        if (!HANDLED_EVENT_TYPES.contains(eventType)) {
            return;
        }

        String flightId = event.flightId().trim();
        String droneId = event.droneId().trim();
        ZonedDateTime eventTime = event.occurredAt() != null
                ? event.occurredAt().atZone(ZoneOffset.UTC)
                : ZonedDateTime.now(ZoneOffset.UTC);

        ConnectivityActiveFlightProjection projection = projectionRepository.findById(flightId)
                .orElseGet(() -> ConnectivityActiveFlightProjection.builder()
                        .flightId(flightId)
                        .droneId(droneId)
                        .build());

        if (projection.getLastEventAt() != null && eventTime.isBefore(projection.getLastEventAt())) {
            log.debug("Ignoring stale flight lifecycle event {} for flight {}", eventType, flightId);
            return;
        }

        String resolvedStatus = resolveStatus(eventType, event.status());
        projection.setDroneId(droneId);
        if (event.flightNumber() != null && !event.flightNumber().isBlank()) {
            projection.setFlightNumber(event.flightNumber().trim());
        }
        projection.setStatus(resolvedStatus);
        if (event.cruisingAltitudeM() != null && event.cruisingAltitudeM() > 0.0) {
            projection.setCruisingAltitudeM(event.cruisingAltitudeM());
        }
        if (event.plannedRouteCoordinates() != null && !event.plannedRouteCoordinates().isEmpty()) {
            projection.setPlannedRouteJson(serializeQuietly(event.plannedRouteCoordinates()));
        }
        if (event.waypoints() != null && !event.waypoints().isEmpty()) {
            projection.setWaypointsJson(serializeQuietly(event.waypoints()));
        }
        projection.setLastEventAt(eventTime);

        projectionRepository.save(projection);
        syncActiveFlightRedisCache(droneId, flightId, resolvedStatus);
    }

    @Transactional(readOnly = true)
    public Optional<String> findActiveFlightIdByDroneId(String droneId) {
        if (droneId == null || droneId.isBlank()) {
            return Optional.empty();
        }
        String trimmed = droneId.trim();
        StringRedisTemplate redisTemplate = redisTemplateProvider != null
                ? redisTemplateProvider.getIfAvailable()
                : null;
        if (redisTemplate != null) {
            try {
                String cached = redisTemplate.opsForValue().get(activeFlightRedisKey(trimmed));
                if (cached != null && !cached.isBlank()) {
                    return Optional.of(cached.trim());
                }
            } catch (Exception ex) {
                log.debug("Redis active-flight lookup failed for drone {}: {}", trimmed, ex.getMessage());
            }
        }
        return projectionRepository
                .findFirstByDroneIdAndStatusInOrderByLastEventAtDesc(trimmed, ACTIVE_STATUSES)
                .map(ConnectivityActiveFlightProjection::getFlightId);
    }

    @Transactional(readOnly = true)
    public Optional<ConnectivityActiveFlightProjection> findProjectionByFlightId(String flightId) {
        if (flightId == null || flightId.isBlank()) {
            return Optional.empty();
        }
        return projectionRepository.findById(flightId.trim());
    }

    public List<List<Double>> parsePlannedRoute(ConnectivityActiveFlightProjection projection) {
        if (projection == null || projection.getPlannedRouteJson() == null || projection.getPlannedRouteJson().isBlank()) {
            return List.of();
        }
        try {
            List<List<Double>> coords = objectMapper.readValue(projection.getPlannedRouteJson(), ROUTE_TYPE);
            return coords != null ? coords : List.of();
        } catch (Exception ex) {
            log.warn("Failed to deserialize plannedRouteJson for flight {}: {}", projection.getFlightId(), ex.getMessage());
            return List.of();
        }
    }

    public List<WaypointSummary> parseWaypoints(ConnectivityActiveFlightProjection projection) {
        if (projection == null || projection.getWaypointsJson() == null || projection.getWaypointsJson().isBlank()) {
            return List.of();
        }
        try {
            List<WaypointSummary> waypoints = objectMapper.readValue(projection.getWaypointsJson(), WAYPOINTS_TYPE);
            return waypoints != null ? waypoints : List.of();
        } catch (Exception ex) {
            log.warn("Failed to deserialize waypointsJson for flight {}: {}", projection.getFlightId(), ex.getMessage());
            return List.of();
        }
    }

    private void syncActiveFlightRedisCache(String droneId, String flightId, String status) {
        StringRedisTemplate redisTemplate = redisTemplateProvider != null
                ? redisTemplateProvider.getIfAvailable()
                : null;
        if (redisTemplate == null) {
            return;
        }
        String key = activeFlightRedisKey(droneId);
        try {
            if ("ACTIVE".equals(status) || "DIVERTED".equals(status)) {
                redisTemplate.opsForValue().set(key, flightId, ACTIVE_FLIGHT_REDIS_TTL);
            } else if ("COMPLETED".equals(status) || "CANCELLED".equals(status) || "EMERGENCY_LANDING".equals(status)) {
                redisTemplate.delete(key);
            }
        } catch (Exception ex) {
            log.debug("Failed to update Redis active-flight cache key {}: {}", key, ex.getMessage());
        }
    }

    private String serializeQuietly(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            log.warn("Failed to serialize projection route payload: {}", ex.getMessage());
            return null;
        }
    }

    private static String resolveStatus(String eventType, String rawStatus) {
        if (rawStatus != null && !rawStatus.isBlank()) {
            String normalized = rawStatus.trim().toUpperCase(Locale.ROOT);
            if (ALLOWED_STATUSES.contains(normalized)) {
                return normalized;
            }
        }
        return switch (eventType) {
            case FlightLifecycleContractEvent.FLIGHT_CREATED,
                 FlightLifecycleContractEvent.FLIGHT_UPDATED -> "SCHEDULED";
            case FlightLifecycleContractEvent.FLIGHT_AUTHORIZED -> "AUTHORIZED";
            case FlightLifecycleContractEvent.FLIGHT_STARTED -> "ACTIVE";
            case FlightLifecycleContractEvent.FLIGHT_DIVERTED -> "DIVERTED";
            case FlightLifecycleContractEvent.FLIGHT_EMERGENCY_LANDING -> "EMERGENCY_LANDING";
            case FlightLifecycleContractEvent.FLIGHT_COMPLETED -> "COMPLETED";
            case FlightLifecycleContractEvent.FLIGHT_CANCELLED,
                 FlightLifecycleContractEvent.FLIGHT_REJECTED -> "CANCELLED";
            default -> "SCHEDULED";
        };
    }
}
