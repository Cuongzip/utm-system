package com.utm.flightops.flight.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.contracts.ais.WeatherGoNoGoSnapshot;
import com.utm.contracts.common.DegradedData;
import com.utm.flightops.flight.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.flight.domain.engine.FlightStateMachine;
import com.utm.flightops.flight.domain.model.FlightType;
import com.utm.flightops.flight.domain.model.IdentificationTechnology;
import com.utm.flightops.flight.domain.model.LostC2LinkProcedure;
import com.utm.flightops.flight.domain.model.OperationCategory;
import com.utm.flightops.flight.domain.model.OperationalIntentState;
import com.utm.flightops.flight.domain.model.PopulationDensityClass;
import com.utm.flightops.flight.domain.model.VisualLineOfSightMode;
import com.utm.flightops.flight.infrastructure.kafka.FlightEventPublisher;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Function;
import java.util.function.Supplier;

@Slf4j
final class FlightApplicationSupport {

    private FlightApplicationSupport() {
    }

    static Flight runFlightMutation(
            TransactionTemplate transactionTemplate,
            FlightRepository flightRepository,
            String id,
            Flight fallbackFlight,
            Function<Flight, Flight> mutator) {
        if (transactionTemplate == null) {
            return mutator.apply(fallbackFlight);
        }
        return transactionTemplate.execute(status -> {
            Flight locked = flightRepository.findByIdForUpdate(id)
                    .or(() -> flightRepository.findById(id))
                    .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", id));
            return mutator.apply(locked);
        });
    }

    static void normalizeOperationProfile(Flight target, DroneBriefVm drone, FlightStateMachine stateMachine) {
        if (target.getOperationCategory() == null) {
            target.setOperationCategory(OperationCategory.SPECIFIC);
        }
        if (target.getVlosMode() == null) {
            target.setVlosMode(VisualLineOfSightMode.BVLOS);
        }
        if (target.getLostC2LinkProcedure() == null) {
            target.setLostC2LinkProcedure(LostC2LinkProcedure.RETURN_TO_HOME);
        }
        if (target.getIdentificationTechnology() == null) {
            target.setIdentificationTechnology(IdentificationTechnology.NETWORK_REMOTE_ID);
        }
        if (target.getPopulationDensityClass() == null) {
            target.setPopulationDensityClass(PopulationDensityClass.SUBURBAN_UNDER_500);
        }
        target.setGroundMitigationScore(stateMachine.clampGroundMitigation(target.getGroundMitigationScore()));
        target.setArcStrategicMitigation(stateMachine.clampArcStrategicMitigation(target.getArcStrategicMitigation()));
        if (target.getOperationalIntentState() == null) {
            target.setOperationalIntentState(OperationalIntentState.PLANNED);
        }
        boolean emergencyOrSpecial = target.getFlightType() == FlightType.EMERGENCY
                || Boolean.TRUE.equals(target.getSpecialOperation());
        target.setSpecialOperation(emergencyOrSpecial);
        target.setPriority(stateMachine.resolveEffectivePriority(
                target.getFlightType(), target.getSpecialOperation(), target.getPriority()));

        if ((target.getAircraftSerialNumber() == null || target.getAircraftSerialNumber().isBlank())
                && drone != null) {
            String resolvedSn = (drone.cta2063SerialNumber() != null && !drone.cta2063SerialNumber().isBlank())
                    ? drone.cta2063SerialNumber()
                    : drone.serialNumber();
            if (resolvedSn != null && !resolvedSn.isBlank()) {
                target.setAircraftSerialNumber(resolvedSn.trim());
            }
        }
        if (target.getEnduranceMinutes() == null && drone != null && drone.maxFlightTimeMin() != null) {
            target.setEnduranceMinutes((int) Math.round(drone.maxFlightTimeMin()));
        }
    }

    static void publishEvent(
            FlightEventPublisher publisher,
            String eventType,
            Flight flight,
            String actualLandingHubId,
            Integer waypointIndex,
            String reason) {
        if (publisher != null) {
            publisher.publish(eventType, flight, actualLandingHubId, waypointIndex, reason);
        }
    }

    static void publishConformanceResolved(FlightEventPublisher publisher, Flight flight, String reason) {
        if (publisher != null) {
            publisher.publishConformanceResolved(flight, reason);
        }
    }

    static void logWeatherDegradation(
            String operation, String hubId, DegradedData<WeatherGoNoGoSnapshot> weatherData) {
        if (weatherData != null && weatherData.isDegraded()) {
            log.warn("Degraded weather feed during {} for hub {}: status={}, sources={}, asOf={}",
                    operation, hubId, weatherData.status(), weatherData.degradedSources(), weatherData.asOf());
        }
    }

    static Map<String, Object> toWeatherSnapshot(DegradedData<WeatherGoNoGoSnapshot> weatherData) {
        if (weatherData == null || !weatherData.isAvailable()) {
            return null;
        }
        WeatherGoNoGoSnapshot w = weatherData.data();
        Map<String, Object> snap = new LinkedHashMap<>();
        snap.put("verdict", w.verdict());
        snap.put("windSpeedMs", w.windSpeedMs());
        snap.put("windGustMs", w.windGustMs());
        snap.put("visibilityM", w.visibilityM());
        snap.put("flightCategory", w.flightCategory());
        snap.put("nearestStation", w.nearestStation());
        snap.put("freshness", weatherData.status().name());
        if (w.qnhHpa() != null) snap.put("qnhHpa", w.qnhHpa());
        if (w.lowestCloudCeilingFtAgl() != null) snap.put("lowestCloudCeilingFtAgl", w.lowestCloudCeilingFtAgl());
        if (w.convectiveActivity() != null) snap.put("convectiveActivity", w.convectiveActivity());
        if (w.precipitationType() != null) snap.put("precipitationType", w.precipitationType());
        if (w.windVariable() != null) snap.put("windVariable", w.windVariable());
        return snap;
    }

    static <T> Supplier<T> withSecurityContext(SecurityContext context, Supplier<T> delegate) {
        return () -> {
            SecurityContext previous = SecurityContextHolder.getContext();
            try {
                if (context != null) SecurityContextHolder.setContext(context);
                else SecurityContextHolder.clearContext();
                return delegate.get();
            } finally {
                if (previous == null || previous.getAuthentication() == null) SecurityContextHolder.clearContext();
                else SecurityContextHolder.setContext(previous);
            }
        };
    }

    static Runnable withSecurityContextRunnable(SecurityContext context, Runnable delegate) {
        return () -> withSecurityContext(context, () -> {
            delegate.run();
            return null;
        }).get();
    }

    static <T> T joinUnchecked(CompletableFuture<T> future) {
        try {
            return future.join();
        } catch (CompletionException ex) {
            if (ex.getCause() instanceof RuntimeException re) {
                throw re;
            }
            throw ex;
        }
    }

    static Instant resolveContingencyTransitionGraceUntil(long graceSeconds) {
        return graceSeconds > 0L ? Instant.now().plusSeconds(graceSeconds) : null;
    }

    static List<List<Double>> sanitizeCorridorCoordinates(List<List<Double>> corridorCoordinates) {
        if (corridorCoordinates == null || corridorCoordinates.size() < 2) {
            return List.of();
        }
        List<List<Double>> sanitized = new ArrayList<>(corridorCoordinates.size());
        for (List<Double> pt : corridorCoordinates) {
            if (pt != null && pt.size() >= 2 && pt.get(0) != null && pt.get(1) != null) {
                sanitized.add(pt.size() >= 3 && pt.get(2) != null
                        ? List.of(pt.get(0), pt.get(1), pt.get(2))
                        : List.of(pt.get(0), pt.get(1)));
            }
        }
        return sanitized.size() >= 2 ? List.copyOf(sanitized) : List.of();
    }
}
