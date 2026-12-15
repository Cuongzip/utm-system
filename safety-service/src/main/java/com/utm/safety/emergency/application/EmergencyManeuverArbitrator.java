package com.utm.safety.emergency.application;

import com.utm.safety.alert.api.AlertCommandPort;
import com.utm.safety.alert.api.AlertTriggerCommand;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.ComplianceContext;
import com.utm.safety.emergency.domain.model.IncidentStatus;
import com.utm.safety.emergency.domain.model.OperationalIntentState;
import com.utm.safety.emergency.domain.model.ResponseAction;
import com.utm.safety.emergency.domain.policy.EmergencyProtocolMatcher;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyIncident;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyProtocol;
import com.utm.safety.emergency.infrastructure.persistence.repository.EmergencyIncidentRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Component
@Slf4j
public class EmergencyManeuverArbitrator {

    private final EmergencyIncidentRepository incidentRepo;
    private final AlertCommandPort alertPort;
    private final EmergencyProtocolMatcher protocolMatcher;
    private final EmergencyAlertPayloadBuilder alertPayloadBuilder;
    private final EmergencyNotificationBroadcaster broadcaster;
    private final EmergencyTransactionSupport txSupport;

    public EmergencyManeuverArbitrator(
            EmergencyIncidentRepository incidentRepo,
            AlertCommandPort alertPort,
            EmergencyProtocolMatcher protocolMatcher,
            EmergencyAlertPayloadBuilder alertPayloadBuilder,
            EmergencyNotificationBroadcaster broadcaster,
            EmergencyTransactionSupport txSupport) {
        this.incidentRepo = incidentRepo;
        this.alertPort = alertPort;
        this.protocolMatcher = protocolMatcher;
        this.alertPayloadBuilder = alertPayloadBuilder;
        this.broadcaster = broadcaster;
        this.txSupport = txSupport;
    }

    public void applyOperationalIntentAndVnCompliance(EmergencyIncident incident, ComplianceContext ctx) {
        if (incident.getContingentDeclaredAt() == null) {
            incident.setContingentDeclaredAt(ZonedDateTime.now());
        }
        incident.setOperationalIntentState(OperationalIntentState.CONTINGENT);
        if (incident.getGroundRiskBufferM() == null) {
            incident.setGroundRiskBufferM(protocolMatcher.resolveGroundRiskBuffer(ctx, incident.getAltitude()));
        }
        if (incident.getVnAuthorityTier() == null) {
            incident.setVnAuthorityTier(protocolMatcher.resolveVnAuthorityTier(ctx, incident.getAltitude()));
        }
        if (incident.getInterdictionOrderLevel() == null) {
            incident.setInterdictionOrderLevel(
                    protocolMatcher.resolveInterdictionOrderLevel(incident.getEmergencyType(), incident.getSeverity()));
        }
    }

    public void markContingentNotified(EmergencyIncident incident) {
        ZonedDateTime now = ZonedDateTime.now();
        incident.setErpNotified(Boolean.TRUE);
        if (incident.getContingentDeclaredAt() == null) {
            incident.setContingentDeclaredAt(now);
        }
        incident.setContingentNotifiedAt(now);
        if (Duration.between(incident.getContingentDeclaredAt(), now).toMillis() > 5000L) {
            log.warn("CONTINGENT notification SLA exceeded 5s for incident {}", incident.getId());
        }
    }

    public boolean isSupersededByActiveManeuver(
            EmergencyIncident incident, ResponseAction primaryAction, EmergencyProtocol protocol) {
        if (incident == null || incident.getDroneId() == null || incident.getDroneId().isBlank()
                || primaryAction == null || primaryAction == ResponseAction.NONE) {
            return false;
        }
        List<EmergencyIncident> executing = incidentRepo.findByDroneIdAndStatusInOrderByDetectedAtDesc(
                incident.getDroneId(), List.of(IncidentStatus.EXECUTING));
        if (executing == null || executing.isEmpty()) {
            return false;
        }
        EmergencyIncident dominant = executing.stream()
                .filter(e -> e != null && !Objects.equals(e.getId(), incident.getId())
                        && e.getResponseAction() != null && e.getResponseAction() != ResponseAction.NONE)
                .max(Comparator.comparingInt(e -> protocolMatcher.actionSafetyRank(e.getResponseAction())))
                .orElse(null);
        if (dominant == null || !protocolMatcher.shouldSuppressForActiveManeuver(
                incident.getEmergencyType(), incident.getSeverity(), primaryAction,
                dominant.getEmergencyType(), dominant.getResponseAction())) {
            return false;
        }
        suppressIncident(incident, protocol, "superseded_by_active_maneuver",
                Map.of("activeIncidentId", dominant.getId() != null ? dominant.getId() : "",
                        "activeAction", dominant.getResponseAction().name(),
                        "suppressedAction", primaryAction.name()),
                "ACTIVE MANEUVER RETAINED (" + dominant.getResponseAction() + "): Suppressed competing " + primaryAction,
                dominant.getResponseAction().name(), primaryAction.name());
        return true;
    }

    public boolean suppressIfRedundantRthForDivertedFlight(
            EmergencyIncident incident, ResponseAction primaryAction, EmergencyProtocol protocol, ComplianceContext ctx) {
        if (!protocolMatcher.isRedundantRthForDivertedFlight(incident.getEmergencyType(), primaryAction, ctx)) {
            return false;
        }
        suppressIncident(incident, protocol, "superseded_by_active_contingency",
                Map.of("flightId", ctx.flightId() != null ? ctx.flightId() : "",
                        "flightStatus", ctx.flightStatus(),
                        "suppressedAction", primaryAction.name()),
                "ACTIVE CONTINGENCY RETAINED: Suppressed duplicate RTH while flight is diverted",
                "RTH", primaryAction.name());
        return true;
    }

    private void suppressIncident(
            EmergencyIncident incident, EmergencyProtocol protocol, String timelineEvent,
            Map<String, Object> timelineData, String message, String activeAction, String suppressedAction) {
        if (protocol != null) incident.setProtocolId(protocol.getId());
        incident.setStatus(IncidentStatus.ACTIVE);
        incident.setResponseAction(ResponseAction.NONE);
        incident.setConfirmationRequired(false);
        incident.setWasAutoExecuted(false);
        txSupport.appendTimeline(incident, timelineEvent, timelineData);
        markContingentNotified(incident);
        txSupport.runInTransaction(() -> incidentRepo.save(incident));
        Map<String, Object> params = Map.of("activeAction", activeAction, "suppressedAction", suppressedAction);
        AlertTriggerCommand alert = protocol != null
                ? alertPayloadBuilder.buildProtocolAlert(incident, protocol, message, "ALERT_MANEUVER_RETAINED", params)
                : alertPayloadBuilder.buildFallbackAlert(incident, message, "ALERT_MANEUVER_RETAINED", params);
        alertPort.triggerAlert(alert);
        broadcaster.broadcastDecisionIncident(incident);
    }
}
