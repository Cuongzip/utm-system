package com.utm.safety.emergency.application;

import com.utm.safety.emergency.api.viewmodel.client.FlightSummaryVm;
import com.utm.safety.emergency.api.viewmodel.config.OperationModeVm;
import com.utm.safety.emergency.api.viewmodel.incident.EmergencyIncidentVm;
import com.utm.safety.emergency.api.viewmodel.incident.PendingConfirmationVm;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.ComplianceContext;
import com.utm.safety.emergency.domain.model.EmergencySeverity;
import com.utm.safety.emergency.domain.model.EmergencyType;
import com.utm.safety.emergency.domain.model.OperationMode;
import com.utm.safety.emergency.domain.model.ResponseAction;
import com.utm.safety.emergency.domain.policy.EmergencyProtocolMatcher;
import com.utm.safety.alert.api.AlertCommandPort;
import com.utm.safety.emergency.infrastructure.client.FlightClientService;
import com.utm.safety.emergency.infrastructure.mapper.EmergencyConfigMapper;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyConfig;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyIncident;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyProtocol;
import com.utm.safety.emergency.infrastructure.persistence.repository.EmergencyConfigRepository;
import com.utm.safety.emergency.infrastructure.persistence.repository.EmergencyProtocolRepository;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;

@Component
@Slf4j
public class EmergencyDecisionUseCase {

    private final EmergencyProtocolRepository protocolRepo;
    private final EmergencyConfigRepository configRepo;
    private final EmergencyConfigMapper configMapper;
    private final AlertCommandPort alertPort;
    private final SimpMessagingTemplate messagingTemplate;
    private final ResponseExecutorService responseExecutorService;
    private final FlightClientService flightClient;
    private final EmergencyProtocolMatcher protocolMatcher;
    private final EmergencyAlertPayloadBuilder alertPayloadBuilder;
    private final EmergencyManeuverArbitrator maneuverArbitrator;
    private final PendingConfirmationUseCase pendingConfirmationUseCase;
    private final EmergencyTransactionSupport txSupport;

    private volatile OperationMode mode = OperationMode.SUPERVISED;
    private volatile EnumMap<EmergencyType, EnumMap<EmergencySeverity, EmergencyProtocol>> protocolIndex =
            new EnumMap<>(EmergencyType.class);
    private final ReentrantLock protocolReloadLock = new ReentrantLock();

    public EmergencyDecisionUseCase(
            EmergencyProtocolRepository protocolRepo,
            EmergencyConfigRepository configRepo,
            EmergencyConfigMapper configMapper,
            AlertCommandPort alertPort,
            SimpMessagingTemplate messagingTemplate,
            ResponseExecutorService responseExecutorService,
            ObjectProvider<FlightClientService> flightClientProvider,
            EmergencyProtocolMatcher protocolMatcher,
            EmergencyAlertPayloadBuilder alertPayloadBuilder,
            EmergencyManeuverArbitrator maneuverArbitrator,
            PendingConfirmationUseCase pendingConfirmationUseCase,
            EmergencyTransactionSupport txSupport) {
        this.protocolRepo = protocolRepo;
        this.configRepo = configRepo;
        this.configMapper = configMapper;
        this.alertPort = alertPort;
        this.messagingTemplate = messagingTemplate;
        this.responseExecutorService = responseExecutorService;
        this.flightClient = flightClientProvider != null ? flightClientProvider.getIfAvailable() : null;
        this.protocolMatcher = protocolMatcher;
        this.alertPayloadBuilder = alertPayloadBuilder;
        this.maneuverArbitrator = maneuverArbitrator;
        this.pendingConfirmationUseCase = pendingConfirmationUseCase;
        this.txSupport = txSupport;
    }

    @PostConstruct
    public void init() {
        reloadProtocols();
        configRepo.findByKey("operation_mode").ifPresent(cfg -> {
            try {
                OperationMode parsed = OperationMode.fromValue(cfg.getValue().replace("\"", "").trim());
                if (parsed != null) this.mode = parsed;
            } catch (Exception e) {
                log.warn("Invalid operation mode in DB, keeping default: {}", this.mode);
            }
        });
        pendingConfirmationUseCase.recoverPendingConfirmations(this::findMatchingProtocol);
    }

    public void reloadProtocols() {
        protocolReloadLock.lock();
        try {
            List<EmergencyProtocol> loaded = protocolRepo.findByIsActiveOrderByPriorityAscEmergencyTypeAsc(true);
            EnumMap<EmergencyType, EnumMap<EmergencySeverity, EmergencyProtocol>> rebuilt = new EnumMap<>(EmergencyType.class);
            if (loaded != null) {
                for (EmergencyProtocol protocol : loaded) {
                    if (protocol == null || protocol.getEmergencyType() == null || protocol.getSeverity() == null) continue;
                    rebuilt.computeIfAbsent(protocol.getEmergencyType(), k -> new EnumMap<>(EmergencySeverity.class))
                            .putIfAbsent(protocol.getSeverity(), protocol);
                }
            }
            this.protocolIndex = rebuilt;
        } finally {
            protocolReloadLock.unlock();
        }
    }

    public OperationMode getMode() {
        return this.mode;
    }

    @Transactional
    public void setMode(OperationMode mode) {
        this.mode = mode;
        String val = "\"" + mode.getValue() + "\"";
        String desc = "Emergency response operation mode: auto or supervised";
        EmergencyConfig config = configRepo.findByKey("operation_mode")
                .map(existing -> { configMapper.updateEntity(existing, val, desc); return existing; })
                .orElseGet(() -> configMapper.toEntity("operation_mode", val, desc));
        configRepo.save(config);
        txSupport.runAfterCommit(() -> messagingTemplate.convertAndSend("/topic/emergency/mode", new OperationModeVm(mode)));
    }

    public List<PendingConfirmationVm> getPendingConfirmations() {
        return pendingConfirmationUseCase.getPendingConfirmations(this::findMatchingProtocol);
    }

    public void cancelPendingConfirmation(String incidentId) {
        pendingConfirmationUseCase.cancelPendingConfirmation(incidentId);
    }

    public EmergencyIncidentVm confirmAction(String incidentId, boolean approved, String userId) {
        return pendingConfirmationUseCase.confirmAction(incidentId, approved, userId, this::findMatchingProtocol,
                incident -> maneuverArbitrator.isSupersededByActiveManeuver(incident, incident.getResponseAction(),
                        findMatchingProtocol(incident.getEmergencyType(), incident.getSeverity())));
    }

    public void handleTimeout(String incidentId) {
        pendingConfirmationUseCase.handleTimeout(incidentId);
    }

    public EmergencyProtocol findMatchingProtocol(EmergencyType type, EmergencySeverity severity) {
        return protocolMatcher.findMatching(protocolIndex, type, severity);
    }

    public List<EmergencyIncident> prioritizeEmergencies(List<EmergencyIncident> incidents) {
        if (incidents == null) return List.of();
        return incidents.stream()
                .sorted(Comparator.comparingInt(i -> protocolMatcher.priorityFor(i.getEmergencyType())))
                .toList();
    }

    public void processEmergency(EmergencyIncident incident) {
        FlightSummaryVm flight = (flightClient != null && incident.getFlightId() != null && !incident.getFlightId().isBlank())
                ? flightClient.getFlightById(incident.getFlightId()).orElse(null) : null;
        ComplianceContext ctx = toComplianceContext(flight);
        maneuverArbitrator.applyOperationalIntentAndVnCompliance(incident, ctx);

        EmergencyProtocol protocol = findMatchingProtocol(incident.getEmergencyType(), incident.getSeverity());
        if (protocolMatcher.isDelegatedFromConflict(incident.getDetectionData())) {
            if (protocol != null) incident.setProtocolId(protocol.getId());
            incident.setWasAutoExecuted(true);
            incident.setConfirmationRequired(false);
            maneuverArbitrator.markContingentNotified(incident);
            responseExecutorService.recordDelegatedConflictAudit(
                    incident, protocolMatcher.extractDelegatedConflictAction(incident.getDetectionData()));
            return;
        }

        ResponseAction primaryAction = protocol != null && protocol.getResponseAction() != null
                ? protocol.getResponseAction() : ResponseAction.LAND;
        ResponseAction fallbackAction = protocol != null ? protocol.getFallbackAction() : null;
        if (incident.getEmergencyType() == EmergencyType.SIGNAL_LOST && ctx != null && ctx.lostC2LinkProcedure() != null) {
            ResponseAction mapped = protocolMatcher.mapLostC2Procedure(ctx.lostC2LinkProcedure());
            if (mapped != null) {
                incident.setLostC2ProcedureApplied(ctx.lostC2LinkProcedure().trim().toUpperCase(Locale.ROOT));
                primaryAction = mapped;
                txSupport.appendTimeline(incident, "lost_c2_procedure_applied",
                        Map.of("declaredProcedure", incident.getLostC2ProcedureApplied(), "mappedAction", primaryAction.name()));
            }
        }
        boolean estopGateTriggered = protocolMatcher.shouldTriggerEstopSafetyGate(primaryAction, fallbackAction, ctx, incident.getAltitude());
        if (estopGateTriggered) {
            incident.setEstopSafetyGateTriggered(Boolean.TRUE);
            txSupport.appendTimeline(incident, "estop_safety_gate_triggered",
                    Map.of("groundRiskBufferM", incident.getGroundRiskBufferM() != null ? incident.getGroundRiskBufferM() : 0.0));
        }
        if (maneuverArbitrator.isSupersededByActiveManeuver(incident, primaryAction, protocol)) return;
        if (maneuverArbitrator.suppressIfRedundantRthForDivertedFlight(incident, primaryAction, protocol, ctx)) return;
        pendingConfirmationUseCase.cancelLowerRankPendingConfirmations(incident, primaryAction);

        if (protocol == null && !estopGateTriggered) {
            incident.setWasAutoExecuted(true);
            alertPort.triggerAlert(alertPayloadBuilder.buildFallbackAlert(incident,
                    "AUTO FAILSAFE: " + primaryAction + " executing for "
                            + (incident.getEmergencyType() != null ? incident.getEmergencyType().getValue() : "emergency")
                            + ". " + (incident.getMessage() != null ? incident.getMessage() : ""),
                    "ALERT_AUTO_FAILSAFE", alertPayloadBuilder.buildAutoFailsafeAlertParams(incident, primaryAction.name())));
            maneuverArbitrator.markContingentNotified(incident);
            ResponseAction chosen = primaryAction;
            EmergencyExecutionUseCase.runWithPreloadedFlight(flight, () -> responseExecutorService.executeResponse(incident, chosen, null));
            return;
        }
        if (protocol != null) incident.setProtocolId(protocol.getId());
        boolean requiresConfirm = estopGateTriggered || (this.mode == OperationMode.SUPERVISED
                && incident.getSeverity() != EmergencySeverity.EMERGENCY
                && !protocolMatcher.isBatteryBelowCriticalFloor(incident.getDetectionData())
                && (protocol == null || protocol.isRequiresConfirmation()));
        if (!requiresConfirm) {
            incident.setWasAutoExecuted(true);
            alertPort.triggerAlert(alertPayloadBuilder.buildProtocolAlert(incident, protocol,
                    "AUTO FAILSAFE: " + primaryAction + " executing for " + incident.getEmergencyType().getValue() + ". " + incident.getMessage(),
                    "ALERT_AUTO_FAILSAFE", alertPayloadBuilder.buildAutoFailsafeAlertParams(incident, primaryAction.name())));
            maneuverArbitrator.markContingentNotified(incident);
            ResponseAction chosen = primaryAction;
            EmergencyExecutionUseCase.runWithPreloadedFlight(flight, () -> responseExecutorService.executeResponse(incident, chosen, fallbackAction));
        } else {
            maneuverArbitrator.markContingentNotified(incident);
            EmergencyProtocol confirmProtocol = protocol != null ? protocol : buildSoraSafetyGateProtocol(incident, primaryAction);
            pendingConfirmationUseCase.queueForConfirmation(incident, confirmProtocol, primaryAction);
        }
    }

    private static ComplianceContext toComplianceContext(FlightSummaryVm f) {
        return f == null ? null : new ComplianceContext(f.id(), f.flightType(), f.status(),
                f.cruisingAltitudeM(), f.groundRiskBufferM(), f.populationDensityClass(), f.lostC2LinkProcedure());
    }

    private static EmergencyProtocol buildSoraSafetyGateProtocol(EmergencyIncident incident, ResponseAction primaryAction) {
        return EmergencyProtocol.builder().id("sora-estop-safety-gate").name("SORA GRB ESTOP Safety Gate")
                .emergencyType(incident.getEmergencyType()).severity(incident.getSeverity())
                .responseAction(primaryAction).fallbackAction(ResponseAction.LAND).requiresConfirmation(true)
                .confirmationTimeoutSeconds(30).autoExecuteOnTimeout(true).priority(1).build();
    }
}
