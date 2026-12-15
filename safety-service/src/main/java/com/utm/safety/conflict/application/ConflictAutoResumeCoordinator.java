package com.utm.safety.conflict.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.safety.conflict.api.viewmodel.client.FlightBriefVm;
import com.utm.safety.conflict.api.viewmodel.client.TelemetryBriefVm;
import com.utm.safety.conflict.domain.model.ResolutionStrategy;
import com.utm.safety.conflict.domain.policy.LiveSeparationEvaluator;
import com.utm.safety.conflict.domain.policy.ResolutionRuleAdvisor;
import com.utm.safety.conflict.infrastructure.client.ConflictDroneCommandClient;
import com.utm.safety.conflict.infrastructure.client.ConflictFlightClient;
import com.utm.safety.conflict.infrastructure.client.ConflictTelemetryClient;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

@Component
@Slf4j
public class ConflictAutoResumeCoordinator {

    public static final int AUTO_RESUME_MAX_DEFERRALS = 3;
    private static final int AUTO_RESUME_DEFER_SECONDS = 15;

    public record DispatchedCommandContext(String droneId, String arrivalHubId) {
    }

    private final ConflictFlightClient flightClient;
    private final ConflictTelemetryClient telemetryClient;
    private final ConflictDroneCommandClient droneCommandClient;
    private final ConflictDomainAdapter domainAdapter;
    private final LiveSeparationEvaluator separationEvaluator;
    private final ResolutionRuleAdvisor resolutionRuleAdvisor;
    private final ObjectMapper objectMapper;

    private final ScheduledExecutorService resumeScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "conflict-resume-timer");
        t.setDaemon(true);
        return t;
    });
    private final ExecutorService resumeExecutor = Executors.newVirtualThreadPerTaskExecutor();

    public ConflictAutoResumeCoordinator(
            ConflictFlightClient flightClient,
            ConflictTelemetryClient telemetryClient,
            ConflictDroneCommandClient droneCommandClient,
            ConflictDomainAdapter domainAdapter,
            LiveSeparationEvaluator separationEvaluator,
            ResolutionRuleAdvisor resolutionRuleAdvisor,
            ObjectMapper objectMapper) {
        this.flightClient = flightClient;
        this.telemetryClient = telemetryClient;
        this.droneCommandClient = droneCommandClient;
        this.domainAdapter = domainAdapter;
        this.separationEvaluator = separationEvaluator;
        this.resolutionRuleAdvisor = resolutionRuleAdvisor;
        this.objectMapper = objectMapper;
    }

    @PreDestroy
    public void shutdownScheduler() {
        resumeScheduler.shutdownNow();
        resumeExecutor.shutdownNow();
    }

    public DispatchedCommandContext dispatchResolutionCommand(
            String conflictId, String flightId, ResolutionStrategy strategy, Map<String, Object> actions) {
        if (flightClient == null || droneCommandClient == null || flightId == null || flightId.isBlank() || strategy == null) {
            return null;
        }
        String commandType = resolutionRuleAdvisor.mapStrategyToCommandType(strategy);
        if (commandType == null) {
            return null;
        }
        try {
            FlightBriefVm flight = flightClient.getFlightById(flightId);
            if (flight == null || flight.droneId() == null || flight.droneId().isBlank()) {
                log.debug("Skipping C2 dispatch for conflict {}: unable to resolve droneId for flight {}",
                        conflictId, flightId);
                return null;
            }
            Map<String, Object> paramsMap = new LinkedHashMap<>();
            paramsMap.put("conflictId", conflictId);
            paramsMap.put("strategy", strategy.getValue());
            if (actions != null && !actions.isEmpty()) {
                paramsMap.putAll(actions);
            }
            String paramsJson = objectMapper.writeValueAsString(paramsMap);
            boolean dispatched = droneCommandClient.dispatchCommand(
                    flight.droneId().trim(), flightId, commandType, 1, paramsJson);
            if (!dispatched) {
                return null;
            }
            return new DispatchedCommandContext(flight.droneId().trim(), flight.arrivalHubId());
        } catch (Exception ex) {
            log.warn("Failed to dispatch C2 command {} for resolved conflict {}: {}",
                    commandType, conflictId, ex.getMessage());
            return null;
        }
    }

    public void scheduleSecondaryAcasPartnerResume(
            String conflictId, String primaryFlightId, String secondaryFlightId,
            Map<String, Object> prevActions, int clearanceSec) {
        if (flightClient == null) {
            return;
        }
        String partnerFlightId = secondaryFlightId;
        String partnerDroneId = null;
        if (prevActions != null && !prevActions.isEmpty()) {
            String climberFlight = prevActions.get("climberFlightId") instanceof String s && !s.isBlank() ? s.trim() : null;
            String descenderFlight = prevActions.get("descenderFlightId") instanceof String s && !s.isBlank() ? s.trim() : null;
            if (climberFlight != null && !climberFlight.equals(primaryFlightId)) {
                partnerFlightId = climberFlight;
                partnerDroneId = prevActions.get("climberDroneId") instanceof String s && !s.isBlank() ? s.trim() : null;
            } else if (descenderFlight != null && !descenderFlight.equals(primaryFlightId)) {
                partnerFlightId = descenderFlight;
                partnerDroneId = prevActions.get("descenderDroneId") instanceof String s && !s.isBlank() ? s.trim() : null;
            }
        }
        if (partnerFlightId == null || partnerFlightId.isBlank() || partnerFlightId.equals(primaryFlightId)) {
            return;
        }
        FlightBriefVm partnerFlight = flightClient.getFlightById(partnerFlightId);
        String resolvedDroneId = partnerDroneId != null
                ? partnerDroneId
                : (partnerFlight != null ? partnerFlight.droneId() : null);
        if (resolvedDroneId == null || resolvedDroneId.isBlank()) {
            return;
        }
        scheduleAutoResume(conflictId, partnerFlightId, primaryFlightId, resolvedDroneId.trim(),
                ResolutionStrategy.ALTITUDE_CHANGE, partnerFlight != null ? partnerFlight.arrivalHubId() : null,
                clearanceSec, AUTO_RESUME_MAX_DEFERRALS);
    }

    public void scheduleAutoResume(
            String conflictId, String flightId, String partnerFlightId, String droneId,
            ResolutionStrategy strategy, String expectedArrivalHubId, int delaySeconds, int remainingDeferrals) {
        resumeScheduler.schedule(() -> {
            try {
                resumeExecutor.execute(() -> executeAutoResume(
                        conflictId, flightId, partnerFlightId, droneId, strategy,
                        expectedArrivalHubId, delaySeconds, remainingDeferrals));
            } catch (RejectedExecutionException ex) {
                log.debug("Could not enqueue auto-resume for conflict {} during shutdown: {}", conflictId, ex.getMessage());
            }
        }, Math.max(5, delaySeconds), TimeUnit.SECONDS);
    }

    public void executeAutoResume(
            String conflictId, String flightId, String partnerFlightId, String droneId,
            ResolutionStrategy strategy, String expectedArrivalHubId, int delaySeconds, int remainingDeferrals) {
        if (flightClient == null || droneCommandClient == null) {
            return;
        }
        try {
            FlightBriefVm flight = flightClient.getFlightById(flightId);
            if (flight == null || flight.status() == null) {
                return;
            }
            String st = flight.status().trim().toLowerCase(Locale.ROOT);
            boolean canResumeFromActive = "active".equals(st) && Objects.equals(flight.arrivalHubId(), expectedArrivalHubId);
            boolean canResumeFromTacticalReroute = "diverted".equals(st)
                    && strategy == ResolutionStrategy.REROUTE
                    && Objects.equals(flight.arrivalHubId(), expectedArrivalHubId);
            if (!canResumeFromActive && !canResumeFromTacticalReroute) {
                return;
            }
            if (partnerFlightId != null && !partnerFlightId.isBlank() && remainingDeferrals > 0) {
                TelemetryBriefVm selfTel = telemetryClient.getLatestTelemetry(flightId);
                TelemetryBriefVm partnerTel = telemetryClient.getLatestTelemetry(partnerFlightId);
                if (!separationEvaluator.isLiveSeparationSafeForResume(
                        domainAdapter.toTelemetrySample(selfTel), domainAdapter.toTelemetrySample(partnerTel))) {
                    log.info("Deferring Clear-of-Conflict RESUME for flight {} (conflict {}) by {}s (retries remaining={})",
                            flightId, conflictId, AUTO_RESUME_DEFER_SECONDS, remainingDeferrals - 1);
                    scheduleAutoResume(conflictId, flightId, partnerFlightId, droneId, strategy,
                            expectedArrivalHubId, AUTO_RESUME_DEFER_SECONDS, remainingDeferrals - 1);
                    return;
                }
            }
            String paramsJson = String.format(Locale.US,
                    "{\"conflictId\":\"%s\",\"reason\":\"CLEAR_OF_CONFLICT\"}", conflictId);
            droneCommandClient.dispatchCommand(droneId, flightId, "RESUME", 1, paramsJson);
            log.info("Auto-dispatched Clear-of-Conflict RESUME to drone {} (flight {}) after {}s clearance for conflict {}",
                    droneId, flightId, delaySeconds, conflictId);
        } catch (Exception ex) {
            log.debug("Could not auto-dispatch RESUME for conflict {}: {}", conflictId, ex.getMessage());
        }
    }
}
