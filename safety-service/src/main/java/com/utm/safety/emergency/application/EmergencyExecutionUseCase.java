package com.utm.safety.emergency.application;

import com.utm.safety.emergency.api.viewmodel.client.FlightSummaryVm;
import com.utm.safety.emergency.application.ResponseExecutorService.ValidationResult;
import com.utm.safety.emergency.domain.model.IncidentStatus;
import com.utm.safety.emergency.domain.model.ResponseAction;
import com.utm.safety.emergency.infrastructure.client.DroneClientService;
import com.utm.safety.emergency.infrastructure.client.FlightClientService;
import com.utm.safety.emergency.infrastructure.client.HubClientService;
import com.utm.safety.emergency.infrastructure.client.TelemetryClientService;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyIncident;
import com.utm.safety.emergency.infrastructure.persistence.repository.EmergencyIncidentRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.ZonedDateTime;
import java.util.Locale;
import java.util.Map;

@Component
@Slf4j
public class EmergencyExecutionUseCase {

    private static final ThreadLocal<FlightSummaryVm> PRELOADED_FLIGHT = new ThreadLocal<>();

    private final EmergencyIncidentRepository incidentRepo;
    private final DroneClientService droneClient;
    private final FlightClientService flightClient;
    private final HubClientService hubClient;
    private final TelemetryClientService telemetryClient;
    private final EmergencyDiversionPlanner diversionPlanner;
    private final BlackboxRecordingUseCase blackboxUseCase;
    private final EmergencyNotificationBroadcaster broadcaster;
    private final EmergencyTransactionSupport txSupport;

    public EmergencyExecutionUseCase(
            EmergencyIncidentRepository incidentRepo,
            DroneClientService droneClient,
            FlightClientService flightClient,
            HubClientService hubClient,
            TelemetryClientService telemetryClient,
            EmergencyDiversionPlanner diversionPlanner,
            BlackboxRecordingUseCase blackboxUseCase,
            EmergencyNotificationBroadcaster broadcaster,
            EmergencyTransactionSupport txSupport) {
        this.incidentRepo = incidentRepo;
        this.droneClient = droneClient;
        this.flightClient = flightClient;
        this.hubClient = hubClient;
        this.telemetryClient = telemetryClient;
        this.diversionPlanner = diversionPlanner;
        this.blackboxUseCase = blackboxUseCase;
        this.broadcaster = broadcaster;
        this.txSupport = txSupport;
    }

    public static void runWithPreloadedFlight(FlightSummaryVm flight, Runnable action) {
        FlightSummaryVm previous = PRELOADED_FLIGHT.get();
        if (flight != null) PRELOADED_FLIGHT.set(flight); else PRELOADED_FLIGHT.remove();
        try {
            action.run();
        } finally {
            if (previous != null) PRELOADED_FLIGHT.set(previous); else PRELOADED_FLIGHT.remove();
        }
    }

    public ValidationResult validateAction(EmergencyIncident incident, ResponseAction action) {
        return validateAction(incident, action, newCache());
    }

    public void executeResponse(EmergencyIncident incident, ResponseAction action, ResponseAction fallbackAction) {
        log.info("Executing failsafe response for incident {}: action={}", incident.getId(), action);
        EmergencyExecutionCache cache = newCache();
        ResponseAction actionToExecute = resolveExecutableAction(incident, action, fallbackAction, cache);

        incident.setStatus(IncidentStatus.EXECUTING);
        incident.setResponseAction(actionToExecute);
        incident.setActionStartedAt(ZonedDateTime.now());
        txSupport.appendTimeline(incident, "action_executing", Map.of("action", actionToExecute.name()));
        saveIncidentAndSyncVersion(incident);
        broadcaster.broadcastExecutionIncident(incident);

        Map<String, Object> extraParams = diversionPlanner.buildCommandParameters(incident, actionToExecute, cache);
        boolean dispatched = dispatchCommand(incident, actionToExecute, extraParams);
        if (!dispatched && actionToExecute != ResponseAction.NONE) {
            broadcaster.publishP0DroneCommand(incident, actionToExecute, extraParams);
        }
        blackboxUseCase.recordEmergencyBlackbox(incident, actionToExecute, cache);

        incident.setActionCompletedAt(ZonedDateTime.now());
        incident.setActionSuccess(dispatched);
        if (!dispatched) {
            incident.setActionError("Failed to dispatch failsafe command to drone");
        }
        txSupport.appendTimeline(incident, dispatched ? "command_dispatched" : "action_dispatch_failed",
                Map.of("action", actionToExecute.name()));
        saveIncidentAndSyncVersion(incident);
        broadcaster.broadcastExecutionIncident(incident);
        log.info("Failsafe action {} dispatched (success: {}) for incident {}", actionToExecute, dispatched, incident.getId());
    }

    public void recordDelegatedConflictAudit(EmergencyIncident incident, ResponseAction executedAction) {
        ResponseAction recordedAction = executedAction != null ? executedAction : ResponseAction.NONE;
        ZonedDateTime now = ZonedDateTime.now();
        incident.setStatus(IncidentStatus.EXECUTING);
        incident.setResponseAction(recordedAction);
        incident.setActionStartedAt(now);
        incident.setActionCompletedAt(now);
        incident.setActionSuccess(true);
        txSupport.appendTimeline(incident, "conflict_acas_maneuver_recorded",
                Map.of("action", recordedAction.name(), "delegatedBy", "conflict-acas"));
        txSupport.runInTransaction(() -> incidentRepo.save(incident));
        blackboxUseCase.recordEmergencyBlackbox(incident, recordedAction,
                new EmergencyExecutionCache(null, flightClient, hubClient, droneClient, telemetryClient));
        broadcaster.broadcastExecutionIncident(incident);
    }

    private ResponseAction resolveExecutableAction(
            EmergencyIncident incident, ResponseAction action, ResponseAction fallbackAction, EmergencyExecutionCache cache) {
        ValidationResult validation = validateAction(incident, action, cache);
        if (validation.safe()) return action;
        log.warn("Action {} not safe: {}. Evaluating fallback.", action, validation.reason());
        ResponseAction recommended = validation.recommendedAction() != null ? validation.recommendedAction() : ResponseAction.LAND;
        boolean insufficientBattery = validation.reason() != null
                && validation.reason().toLowerCase(Locale.ROOT).contains("insufficient battery");
        if (insufficientBattery && fallbackAction != ResponseAction.DIVERT && recommended == ResponseAction.LAND) {
            return ResponseAction.LAND;
        }
        if (recommended == ResponseAction.DIVERT && fallbackAction == ResponseAction.LAND) {
            return validateAction(incident, ResponseAction.DIVERT, cache).safe() ? ResponseAction.DIVERT : ResponseAction.LAND;
        }
        if (fallbackAction != null && fallbackAction != ResponseAction.NONE && fallbackAction != action) {
            if (validateAction(incident, fallbackAction, cache).safe()) return fallbackAction;
            if (recommended != action && recommended != fallbackAction && recommended != ResponseAction.LAND) {
                return validateAction(incident, recommended, cache).safe() ? recommended : ResponseAction.LAND;
            }
            return ResponseAction.LAND;
        }
        if (recommended != action && recommended != ResponseAction.LAND) {
            return validateAction(incident, recommended, cache).safe() ? recommended : ResponseAction.LAND;
        }
        return recommended;
    }

    private ValidationResult validateAction(EmergencyIncident incident, ResponseAction action, EmergencyExecutionCache cache) {
        if (action == null) return new ValidationResult(false, "Action is null", ResponseAction.LAND);
        return switch (action) {
            case RTH -> diversionPlanner.validateRth(incident, cache);
            case DIVERT -> diversionPlanner.validateDivert(incident, cache);
            case LAND, HOVER, DESCEND, CLIMB, ESTOP, NONE -> new ValidationResult(true, "Action safe", action);
        };
    }

    private boolean dispatchCommand(EmergencyIncident incident, ResponseAction action, Map<String, Object> extraParams) {
        if (action == ResponseAction.NONE) return true;
        return extraParams.isEmpty()
                ? droneClient.sendEmergencyCommand(incident.getDroneId(), action.name(), incident.getFlightId(), incident.getId())
                : droneClient.sendEmergencyCommand(incident.getDroneId(), action.name(), incident.getFlightId(), incident.getId(), extraParams);
    }

    private void saveIncidentAndSyncVersion(EmergencyIncident incident) {
        EmergencyIncident persisted = txSupport.runInTransaction(() -> incidentRepo.save(incident));
        if (persisted != null && persisted != incident && persisted.getVersion() != null) {
            incident.setVersion(persisted.getVersion());
        }
    }

    private EmergencyExecutionCache newCache() {
        return new EmergencyExecutionCache(PRELOADED_FLIGHT.get(), flightClient, hubClient, droneClient, telemetryClient);
    }
}
