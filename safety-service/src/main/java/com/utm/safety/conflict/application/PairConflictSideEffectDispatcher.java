package com.utm.safety.conflict.application;

import com.utm.safety.alert.api.AlertCommandPort;
import com.utm.safety.conflict.api.viewmodel.client.FlightBriefVm;
import com.utm.safety.conflict.domain.model.AcasVerticalPlan;
import com.utm.safety.conflict.domain.model.ConflictSeverity;
import com.utm.safety.conflict.domain.model.CpaResult;
import com.utm.safety.conflict.domain.policy.ResolutionRuleAdvisor;
import com.utm.safety.conflict.infrastructure.client.ConflictDroneCommandClient;
import com.utm.safety.emergency.api.EmergencyCommandPort;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Component
public class PairConflictSideEffectDispatcher {

    public record ResolvedConflictContext(
            String conflictId,
            String primaryFlightId,
            String secondaryFlightId,
            boolean wasAcasResolving,
            Map<String, Object> resolutionActions) {
    }

    private final ConflictDroneCommandClient droneCommandClient;
    private final AlertCommandPort alertPort;
    private final EmergencyCommandPort emergencyPort;
    private final ConflictDomainAdapter domainAdapter;
    private final ResolutionRuleAdvisor resolutionRuleAdvisor;

    public PairConflictSideEffectDispatcher(
            ConflictDroneCommandClient droneCommandClient,
            AlertCommandPort alertPort,
            EmergencyCommandPort emergencyPort,
            ConflictDomainAdapter domainAdapter,
            ResolutionRuleAdvisor resolutionRuleAdvisor) {
        this.droneCommandClient = droneCommandClient;
        this.alertPort = alertPort;
        this.emergencyPort = emergencyPort;
        this.domainAdapter = domainAdapter;
        this.resolutionRuleAdvisor = resolutionRuleAdvisor;
    }

    public void dispatchAcasAvoidanceCommands(String conflictId, AcasVerticalPlan plan) {
        if (plan == null) {
            return;
        }
        if (plan.climberFlightId() != null && plan.climberDroneId() != null && !plan.climberDroneId().isBlank()) {
            String climbParams = String.format(Locale.US,
                    "{\"targetAltitude\":%.1f,\"targetAltitudeM\":%.1f,\"conflictId\":\"%s\",\"source\":\"ACAS_RA\",\"maneuver\":\"CLIMB\"}",
                    plan.climberTargetAlt(), plan.climberTargetAlt(), conflictId);
            droneCommandClient.dispatchCommand(plan.climberDroneId(), plan.climberFlightId(), "SET_ALTITUDE", 0, climbParams);
        }
        if (plan.descenderFlightId() != null && plan.descenderDroneId() != null && !plan.descenderDroneId().isBlank()) {
            String descendParams = String.format(Locale.US,
                    "{\"targetAltitude\":%.1f,\"targetAltitudeM\":%.1f,\"conflictId\":\"%s\",\"source\":\"ACAS_RA\",\"maneuver\":\"DESCEND\"}",
                    plan.descenderTargetAlt(), plan.descenderTargetAlt(), conflictId);
            droneCommandClient.dispatchCommand(plan.descenderDroneId(), plan.descenderFlightId(), "SET_ALTITUDE", 0, descendParams);
        }
    }

    public void dispatchPairProximityAlert(
            String primaryDroneId, String primaryFlightId, String conflictId, String secondaryLabel,
            ConflictSeverity severity, boolean isSeparationLoss, double distHoriz, CpaResult cpa, double horizThresholdM) {
        String alertMsg = domainAdapter.buildPairAlertMessage(isSeparationLoss, secondaryLabel, distHoriz, cpa, horizThresholdM);
        double breachVal = isSeparationLoss ? distHoriz : cpa.dcpa();
        String alertMsgKey = isSeparationLoss ? "ALERT_LOSS_OF_SEPARATION" : "ALERT_PREDICTED_SEPARATION_LOSS";
        Map<String, Object> alertMsgParams = domainAdapter.buildPairAlertParams(
                isSeparationLoss, secondaryLabel, distHoriz, cpa, horizThresholdM);
        alertPort.triggerAlert(domainAdapter.buildOperationalAlertPayload(
                primaryDroneId, primaryFlightId, conflictId, "CONFLICT_PROXIMITY",
                resolutionRuleAdvisor.mapConflictToAlertSeverity(severity),
                alertMsg, breachVal, horizThresholdM, alertMsgKey, alertMsgParams));
    }

    public void triggerPairNmacAudit(
            String droneAId, String flightAId, String flightALabel,
            String droneBId, String flightBId, String flightBLabel,
            String conflictId, AcasVerticalPlan acasPlan,
            double latA, double lonA, double altA,
            double latB, double lonB, double altB,
            double distHoriz, double distVert) {
        String actionA = acasPlan != null && flightAId != null && flightAId.equals(acasPlan.climberFlightId())
                ? "CLIMB" : "DESCEND";
        String actionB = "CLIMB".equals(actionA) ? "DESCEND" : "CLIMB";
        emergencyPort.reportCollisionIncident(
                domainAdapter.buildCollisionEmergencyPayload(
                        droneAId, flightAId, flightBLabel, conflictId, actionA, latA, lonA, altA, distHoriz, distVert));
        emergencyPort.reportCollisionIncident(
                domainAdapter.buildCollisionEmergencyPayload(
                        droneBId, flightBId, flightALabel, conflictId, actionB, latB, lonB, altB, distHoriz, distVert));
    }

    public void handlePostClearOfConflict(
            ResolvedConflictContext ctx, List<FlightBriefVm> activeFlights, String resolutionNotes) {
        if (ctx == null || ctx.conflictId() == null) {
            return;
        }
        if (ctx.wasAcasResolving()) {
            dispatchAcasClearOfConflictResumes(ctx, activeFlights);
        }
        alertPort.resolveByConflictId(ctx.conflictId(), resolutionNotes);
        emergencyPort.resolveIncidentsByConflict(ctx.conflictId(), resolutionNotes);
    }

    private void dispatchAcasClearOfConflictResumes(ResolvedConflictContext ctx, List<FlightBriefVm> activeFlights) {
        Map<String, String> activeDroneByFlight = new LinkedHashMap<>();
        Map<String, String> activeStatusByFlight = new LinkedHashMap<>();
        if (activeFlights != null) {
            for (FlightBriefVm f : activeFlights) {
                if (f != null && f.id() != null) {
                    if (f.droneId() != null && !f.droneId().isBlank()) {
                        activeDroneByFlight.put(f.id(), f.droneId());
                    }
                    if (f.status() != null && !f.status().isBlank()) {
                        activeStatusByFlight.put(f.id(), f.status().trim());
                    }
                }
            }
        }
        String resumeParams = String.format(Locale.US,
                "{\"conflictId\":\"%s\",\"reason\":\"CLEAR_OF_CONFLICT\"}", ctx.conflictId());
        String climberFlight = asNonBlankString(ctx.resolutionActions().get("climberFlightId"));
        String climberDrone = asNonBlankString(ctx.resolutionActions().get("climberDroneId"));
        String descenderFlight = asNonBlankString(ctx.resolutionActions().get("descenderFlightId"));
        String descenderDrone = asNonBlankString(ctx.resolutionActions().get("descenderDroneId"));

        if (climberFlight != null && activeDroneByFlight.containsKey(climberFlight)
                && isResumeAllowed(activeStatusByFlight.get(climberFlight))) {
            droneCommandClient.dispatchCommand(
                    climberDrone != null ? climberDrone : activeDroneByFlight.get(climberFlight),
                    climberFlight, "RESUME", 1, resumeParams);
        }
        if (descenderFlight != null && activeDroneByFlight.containsKey(descenderFlight)
                && isResumeAllowed(activeStatusByFlight.get(descenderFlight))) {
            droneCommandClient.dispatchCommand(
                    descenderDrone != null ? descenderDrone : activeDroneByFlight.get(descenderFlight),
                    descenderFlight, "RESUME", 1, resumeParams);
        }
        if (climberFlight == null && descenderFlight == null) {
            if (ctx.primaryFlightId() != null && activeDroneByFlight.containsKey(ctx.primaryFlightId())
                    && isResumeAllowed(activeStatusByFlight.get(ctx.primaryFlightId()))) {
                droneCommandClient.dispatchCommand(activeDroneByFlight.get(ctx.primaryFlightId()),
                        ctx.primaryFlightId(), "RESUME", 1, resumeParams);
            }
            if (ctx.secondaryFlightId() != null && activeDroneByFlight.containsKey(ctx.secondaryFlightId())
                    && isResumeAllowed(activeStatusByFlight.get(ctx.secondaryFlightId()))) {
                droneCommandClient.dispatchCommand(activeDroneByFlight.get(ctx.secondaryFlightId()),
                        ctx.secondaryFlightId(), "RESUME", 1, resumeParams);
            }
        }
    }

    private static boolean isResumeAllowed(String status) {
        return status == null || status.isBlank()
                || (!"diverted".equalsIgnoreCase(status) && !"emergency_landing".equalsIgnoreCase(status));
    }

    private static String asNonBlankString(Object val) {
        return val instanceof String s && !s.isBlank() ? s.trim() : null;
    }
}
