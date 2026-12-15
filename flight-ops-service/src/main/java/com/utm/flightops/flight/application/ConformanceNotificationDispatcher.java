package com.utm.flightops.flight.application;

import com.utm.commonlibrary.kafka.event.FlightLifecycleEvent;
import com.utm.flightops.flight.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightAbortVm;
import com.utm.flightops.flight.application.ConformanceOutcomeModels.ConflictNotice;
import com.utm.flightops.flight.application.ConformanceOutcomeModels.EmergencyNotice;
import com.utm.flightops.flight.application.ConformanceOutcomeModels.EvaluationOutcome;
import com.utm.flightops.flight.application.ConformanceOutcomeModels.ExternalLandingCompletion;
import com.utm.flightops.flight.domain.engine.ConformanceEnvelopeEvaluator;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.infrastructure.client.DroneClientService;
import com.utm.flightops.flight.infrastructure.client.HubClientService;
import com.utm.flightops.flight.infrastructure.kafka.FlightEventPublisher;
import com.utm.flightops.flight.infrastructure.redis.ConformanceStateStore;
import com.utm.starter.math.GeoMath;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Component
@Slf4j
public class ConformanceNotificationDispatcher {

    private final ObjectProvider<FlightEventPublisher> eventPublisherProvider;
    private final ObjectProvider<DroneClientService> droneClientProvider;
    private final ObjectProvider<HubClientService> hubClientProvider;
    private final ObjectProvider<FlightLandingExecutor> landingExecutorProvider;
    private final ConformanceStateStore stateStore;
    private final ConformanceEnvelopeEvaluator envelopeEvaluator;
    private final ExecutorService notificationExecutor = Executors.newVirtualThreadPerTaskExecutor();

    public ConformanceNotificationDispatcher(
            ObjectProvider<FlightEventPublisher> eventPublisherProvider,
            ObjectProvider<DroneClientService> droneClientProvider,
            ObjectProvider<HubClientService> hubClientProvider,
            ObjectProvider<FlightLandingExecutor> landingExecutorProvider,
            ConformanceStateStore stateStore,
            ConformanceEnvelopeEvaluator envelopeEvaluator) {
        this.eventPublisherProvider = eventPublisherProvider;
        this.droneClientProvider = droneClientProvider;
        this.hubClientProvider = hubClientProvider;
        this.landingExecutorProvider = landingExecutorProvider;
        this.stateStore = stateStore;
        this.envelopeEvaluator = envelopeEvaluator;
    }

    @PreDestroy
    void shutdownNotificationExecutor() {
        notificationExecutor.shutdown();
    }

    void publishOutboxEventsInTransaction(EvaluationOutcome outcome) {
        FlightEventPublisher publisher = resolve(eventPublisherProvider);
        if (publisher == null || outcome == null) {
            return;
        }
        for (ConflictNotice notice : outcome.conflictNotices()) {
            publisher.publishConformanceConflictBreach(
                    notice.flight(), notice.conformance(), notice.telemetry(),
                    notice.message(), notice.conflictType(), notice.alertType());
        }
        if (outcome.recoveredToConformant() && outcome.flight() != null && outcome.flight().getId() != null) {
            publisher.publishConformanceResolved(
                    outcome.flight(),
                    "Flight returned to planned 4D corridor and C2 link nominal");
        }
        for (EmergencyNotice notice : outcome.emergencyNotices()) {
            publisher.publishConformanceEmergencyBreach(
                    notice.flight(), notice.emergencyType(), notice.severity(),
                    notice.message(), notice.telemetry(), notice.detectionData());
        }
        if (outcome.reachedWaypointIndex() != null) {
            if (outcome.waitForConfirmation()) {
                publisher.publish(
                        FlightLifecycleEvent.FLIGHT_WAYPOINT_REACHED,
                        outcome.flight(),
                        null,
                        outcome.reachedWaypointIndex(),
                        "Reached waypoint #" + outcome.reachedWaypointIndex() + " (awaiting operator confirmation)",
                        true);
            } else {
                publisher.publish(
                        FlightLifecycleEvent.FLIGHT_WAYPOINT_REACHED,
                        outcome.flight(),
                        null,
                        outcome.reachedWaypointIndex(),
                        "Reached route waypoint #" + outcome.reachedWaypointIndex());
            }
        }
    }

    void dispatchPostTxNotifications(EvaluationOutcome outcome) {
        DroneClientService droneClient = resolve(droneClientProvider);
        if (outcome.reachedWaypointIndex() != null
                && outcome.waitForConfirmation()
                && droneClient != null
                && outcome.flight().getDroneId() != null) {
            droneClient.sendDroneCommand(
                    outcome.flight().getDroneId(),
                    "HOVER",
                    outcome.flight().getId(),
                    String.format("{\"reason\":\"Waypoint #%d requires operator confirmation\",\"waypointIndex\":%d}",
                            outcome.reachedWaypointIndex(), outcome.reachedWaypointIndex()));
        }
        if (outcome.landingCompletion() != null) {
            finalizeExternalLanding(outcome.landingCompletion());
        }
    }

    void dispatchPostTxNotificationsAsync(EvaluationOutcome outcome) {
        SecurityContext callerContext = SecurityContextHolder.getContext();
        String flightId = outcome.flight() != null ? outcome.flight().getId() : null;
        try {
            notificationExecutor.execute(() -> {
                SecurityContext previous = SecurityContextHolder.getContext();
                try {
                    if (callerContext != null) SecurityContextHolder.setContext(callerContext);
                    else SecurityContextHolder.clearContext();
                    dispatchPostTxNotifications(outcome);
                } catch (Exception ex) {
                    log.warn("Async conformance post-TX notification failed for flight '{}': {}", flightId, ex.getMessage());
                } finally {
                    if (previous == null || previous.getAuthentication() == null) SecurityContextHolder.clearContext();
                    else SecurityContextHolder.setContext(previous);
                }
            });
        } catch (Exception ex) {
            log.warn("Failed to schedule async conformance notification for flight '{}': {}", flightId, ex.getMessage());
        }
    }

    private void finalizeExternalLanding(ExternalLandingCompletion completion) {
        FlightLandingExecutor landingExecutor = resolve(landingExecutorProvider);
        if (landingExecutor == null || completion == null || completion.flightId() == null) {
            return;
        }
        String flightId = completion.flightId();
        if (!stateStore.tryAcquireLandingLock(flightId)) {
            return;
        }
        try {
            String landingHubId = resolveLandingHubId(completion);
            if (landingHubId != null) {
                landingExecutor.completeFlight(flightId, landingHubId);
                log.info("Auto-completed external flight '{}' upon sustained touchdown at hub '{}'",
                        flightId, landingHubId);
            } else {
                landingExecutor.abortFlight(flightId,
                        new FlightAbortVm("External aircraft completed off-hub landing at ground level"));
                log.warn("Auto-transitioned external flight '{}' to EMERGENCY_LANDING after off-hub touchdown",
                        flightId);
            }
            stateStore.clearTouchdownState(flightId);
        } catch (Exception ex) {
            log.warn("Failed to auto-finalize external landing for flight '{}': {}", flightId, ex.getMessage());
        } finally {
            stateStore.releaseLandingLock(flightId);
        }
    }

    private String resolveLandingHubId(ExternalLandingCompletion completion) {
        Double lat = completion.latitude();
        Double lon = completion.longitude();
        if (lat == null || lon == null) {
            return completion.status() == FlightStatus.DIVERTED
                    ? completion.departureHubId()
                    : completion.arrivalHubId();
        }
        List<Double> depFallbackPt = completion.plannedCoords() != null && !completion.plannedCoords().isEmpty()
                ? completion.plannedCoords().getFirst()
                : null;
        double distToDep = distanceToHubMeters(lat, lon, completion.departureHubId(), depFallbackPt);

        List<Double> arrivalFallbackPt = completion.plannedCoords() != null && !completion.plannedCoords().isEmpty()
                ? completion.plannedCoords().getLast()
                : null;
        if (completion.status() == FlightStatus.DIVERTED
                && completion.contingencyCoords() != null && !completion.contingencyCoords().isEmpty()) {
            List<Double> contLast = completion.contingencyCoords().getLast();
            if (contLast != null && contLast.size() >= 2 && contLast.get(0) != null && contLast.get(1) != null) {
                boolean contEndsAtDep = depFallbackPt != null && depFallbackPt.size() >= 2
                        && depFallbackPt.get(0) != null && depFallbackPt.get(1) != null
                        && GeoMath.haversineMeters(contLast.get(1), contLast.get(0),
                                depFallbackPt.get(1), depFallbackPt.get(0))
                                <= ConformanceEnvelopeEvaluator.HUB_TOUCHDOWN_RADIUS_M;
                if (!contEndsAtDep) {
                    arrivalFallbackPt = contLast;
                }
            }
        }
        double distToArr = distanceToHubMeters(lat, lon, completion.arrivalHubId(), arrivalFallbackPt);
        return envelopeEvaluator.selectLandingHubId(
                completion.status(), completion.departureHubId(), completion.arrivalHubId(), distToDep, distToArr);
    }

    private double distanceToHubMeters(double lat, double lon, String hubId, List<Double> fallbackCoord) {
        HubClientService hubClient = resolve(hubClientProvider);
        if (hubId != null && !hubId.isBlank() && hubClient != null) {
            try {
                Optional<HubBriefVm> hubOpt = hubClient.getHubById(hubId.trim());
                if (hubOpt.isPresent() && FlightRouteAndTelemetrySupport.hasValidCoordinates(hubOpt.get())) {
                    return GeoMath.haversineMeters(lat, lon, hubOpt.get().location().lat(), hubOpt.get().location().lng());
                }
            } catch (Exception ex) {
                log.debug("Could not fetch hub {} coordinates during landing check: {}", hubId, ex.getMessage());
            }
        }
        if (fallbackCoord != null && fallbackCoord.size() >= 2
                && fallbackCoord.get(0) != null && fallbackCoord.get(1) != null) {
            return GeoMath.haversineMeters(lat, lon, fallbackCoord.get(1), fallbackCoord.get(0));
        }
        return Double.POSITIVE_INFINITY;
    }

    private static <T> T resolve(ObjectProvider<T> provider) {
        return provider != null ? provider.getIfAvailable() : null;
    }
}
