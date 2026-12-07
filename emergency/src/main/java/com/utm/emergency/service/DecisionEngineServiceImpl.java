package com.utm.emergency.service;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.kafka.event.EmergencyStateEvent;
import com.utm.emergency.kafka.EmergencyEventPublisher;
import com.utm.emergency.mapper.EmergencyConfigMapper;
import com.utm.emergency.mapper.EmergencyIncidentMapper;
import com.utm.emergency.mapper.EmergencyProtocolMapper;
import com.utm.emergency.model.EmergencyConfig;
import com.utm.emergency.model.EmergencyIncident;
import com.utm.emergency.model.EmergencyProtocol;
import com.utm.emergency.model.IncidentTimelineEntry;
import com.utm.emergency.model.enumeration.EmergencySeverity;
import com.utm.emergency.model.enumeration.EmergencyType;
import com.utm.emergency.model.enumeration.IncidentStatus;
import com.utm.emergency.model.enumeration.InterdictionOrderLevel;
import com.utm.emergency.model.enumeration.OperationMode;
import com.utm.emergency.model.enumeration.OperationalIntentState;
import com.utm.emergency.model.enumeration.ResponseAction;
import com.utm.emergency.model.enumeration.VnAuthorityTier;
import com.utm.emergency.repository.EmergencyConfigRepository;
import com.utm.emergency.repository.EmergencyIncidentRepository;
import com.utm.emergency.repository.EmergencyProtocolRepository;
import com.utm.emergency.service.client.AlertClientService;
import com.utm.emergency.service.client.FlightClientService;
import com.utm.emergency.viewmodel.client.AlertPostVm;
import com.utm.emergency.viewmodel.client.FlightSummaryVm;
import com.utm.emergency.viewmodel.config.OperationModeVm;
import com.utm.emergency.viewmodel.incident.EmergencyIncidentVm;
import com.utm.emergency.viewmodel.incident.EmergencyNotificationVm;
import com.utm.emergency.viewmodel.incident.PendingConfirmationVm;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

@Service
@Slf4j
public class DecisionEngineServiceImpl implements DecisionEngineService {

    private final EmergencyIncidentRepository incidentRepo;
    private final EmergencyProtocolRepository protocolRepo;
    private final EmergencyConfigRepository configRepo;
    private final EmergencyConfigMapper configMapper;
    private final EmergencyIncidentMapper incidentMapper;
    private final EmergencyProtocolMapper protocolMapper;
    private final AlertClientService alertClient;
    private final SimpMessagingTemplate messagingTemplate;
    private final ResponseExecutorService responseExecutorService;
    private final TransactionTemplate transactionTemplate;
    private final EmergencyEventPublisher emergencyEventPublisher;
    private final FlightClientService flightClient;

    public DecisionEngineServiceImpl(
            EmergencyIncidentRepository incidentRepo,
            EmergencyProtocolRepository protocolRepo,
            EmergencyConfigRepository configRepo,
            EmergencyConfigMapper configMapper,
            EmergencyIncidentMapper incidentMapper,
            EmergencyProtocolMapper protocolMapper,
            AlertClientService alertClient,
            SimpMessagingTemplate messagingTemplate,
            ResponseExecutorService responseExecutorService,
            TransactionTemplate transactionTemplate) {
        this(incidentRepo, protocolRepo, configRepo, configMapper, incidentMapper,
                protocolMapper, alertClient, messagingTemplate, responseExecutorService,
                transactionTemplate, null, null);
    }

    public DecisionEngineServiceImpl(
            EmergencyIncidentRepository incidentRepo,
            EmergencyProtocolRepository protocolRepo,
            EmergencyConfigRepository configRepo,
            EmergencyConfigMapper configMapper,
            EmergencyIncidentMapper incidentMapper,
            EmergencyProtocolMapper protocolMapper,
            AlertClientService alertClient,
            SimpMessagingTemplate messagingTemplate,
            ResponseExecutorService responseExecutorService,
            TransactionTemplate transactionTemplate,
            EmergencyEventPublisher emergencyEventPublisher) {
        this(incidentRepo, protocolRepo, configRepo, configMapper, incidentMapper,
                protocolMapper, alertClient, messagingTemplate, responseExecutorService,
                transactionTemplate, emergencyEventPublisher, null);
    }

    @Autowired
    public DecisionEngineServiceImpl(
            EmergencyIncidentRepository incidentRepo,
            EmergencyProtocolRepository protocolRepo,
            EmergencyConfigRepository configRepo,
            EmergencyConfigMapper configMapper,
            EmergencyIncidentMapper incidentMapper,
            EmergencyProtocolMapper protocolMapper,
            AlertClientService alertClient,
            SimpMessagingTemplate messagingTemplate,
            ResponseExecutorService responseExecutorService,
            @Autowired(required = false) TransactionTemplate transactionTemplate,
            @Autowired(required = false) EmergencyEventPublisher emergencyEventPublisher,
            @Autowired(required = false) FlightClientService flightClient) {
        this.incidentRepo = incidentRepo;
        this.protocolRepo = protocolRepo;
        this.configRepo = configRepo;
        this.configMapper = configMapper;
        this.incidentMapper = incidentMapper;
        this.protocolMapper = protocolMapper;
        this.alertClient = alertClient;
        this.messagingTemplate = messagingTemplate;
        this.responseExecutorService = responseExecutorService;
        this.transactionTemplate = transactionTemplate;
        this.emergencyEventPublisher = emergencyEventPublisher;
        this.flightClient = flightClient;
    }

    private volatile OperationMode mode = OperationMode.SUPERVISED;
    private volatile EnumMap<EmergencyType, EnumMap<EmergencySeverity, EmergencyProtocol>> protocolIndex =
            new EnumMap<>(EmergencyType.class);
    private final ReentrantLock protocolReloadLock = new ReentrantLock();
    private final Map<String, PendingItem> pendingConfirmations = new ConcurrentHashMap<>();
    private final Map<String, Set<String>> pendingIncidentIdsByDrone = new ConcurrentHashMap<>();
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(4,
            Thread.ofVirtual().factory());

    public record PendingItem(
            EmergencyIncident incident,
            EmergencyProtocol protocol,
            ZonedDateTime timeoutAt,
            ScheduledFuture<?> timerFuture) {
    }

    private static final Map<EmergencyType, Integer> EMERGENCY_PRIORITY = Map.ofEntries(
            Map.entry(EmergencyType.COLLISION_AIRCRAFT, 1),
            Map.entry(EmergencyType.COLLISION_OBSTACLE, 2),
            Map.entry(EmergencyType.RID_EMERGENCY, 5),
            Map.entry(EmergencyType.MOTOR_FAILURE, 10),
            Map.entry(EmergencyType.MOTOR_ANOMALY, 15),
            Map.entry(EmergencyType.GPS_LOST, 20),
            Map.entry(EmergencyType.GPS_DEGRADED, 25),
            Map.entry(EmergencyType.CONFORMANCE_TIMEOUT, 28),
            Map.entry(EmergencyType.GEOFENCE_BREACH, 30),
            Map.entry(EmergencyType.GEOFENCE_WARNING, 35),
            Map.entry(EmergencyType.BATTERY_CRITICAL, 40),
            Map.entry(EmergencyType.BATTERY_LOW, 45),
            Map.entry(EmergencyType.BATTERY_RAPID_DISCHARGE, 50),
            Map.entry(EmergencyType.SIGNAL_LOST, 55),
            Map.entry(EmergencyType.SIGNAL_WEAK, 60),
            Map.entry(EmergencyType.WEATHER_WIND, 70),
            Map.entry(EmergencyType.WEATHER_VISIBILITY, 75));

    @PostConstruct
    public void init() {
        reloadProtocols();
        configRepo.findByKey("operation_mode").ifPresent(cfg -> {
            try {
                String val = cfg.getValue().replace("\"", "").trim();
                OperationMode parsed = OperationMode.fromValue(val);
                if (parsed != null) {
                    this.mode = parsed;
                    log.info("Loaded emergency operation mode: {}", this.mode);
                }
            } catch (Exception e) {
                log.warn("Invalid operation mode in DB, keeping default: {}", this.mode);
            }
        });
        recoverPendingConfirmations();
    }

    void recoverPendingConfirmations() {
        try {
            List<EmergencyIncident> pending = incidentRepo.findByStatusInOrderByDetectedAtDesc(
                    List.of(IncidentStatus.PENDING_CONFIRMATION));
            if (pending == null || pending.isEmpty()) {
                return;
            }
            ZonedDateTime now = ZonedDateTime.now();
            for (EmergencyIncident incident : pending) {
                EmergencyProtocol protocol = findMatchingProtocol(incident.getEmergencyType(), incident.getSeverity());
                if (protocol == null) {
                    continue;
                }
                ZonedDateTime timeoutAt = incident.getConfirmationTimeoutAt() != null
                        ? incident.getConfirmationTimeoutAt()
                        : now.plusSeconds(Math.max(1, protocol.getConfirmationTimeoutSeconds()));
                long remainingSec = Duration.between(now, timeoutAt).getSeconds();
                long delaySec = Math.max(0L, remainingSec);
                ScheduledFuture<?> timer = scheduler.schedule(() -> {
                    try {
                        handleTimeout(incident.getId());
                    } catch (Exception ex) {
                        log.error("Error executing recovered timeout for incident {}: {}",
                                incident.getId(), ex.getMessage());
                    }
                }, delaySec, TimeUnit.SECONDS);
                registerPendingItem(incident.getId(), new PendingItem(incident, protocol, timeoutAt, timer));
            }
            log.info("Recovered {} pending emergency confirmation(s) on startup", pending.size());
        } catch (Exception ex) {
            log.warn("Failed to recover pending emergency confirmations on startup: {}", ex.getMessage());
        }
    }

    @Override
    public void reloadProtocols() {
        protocolReloadLock.lock();
        try {
            List<EmergencyProtocol> loaded = protocolRepo.findByIsActiveOrderByPriorityAscEmergencyTypeAsc(true);
            List<EmergencyProtocol> safeLoaded = loaded != null ? loaded : List.of();
            EnumMap<EmergencyType, EnumMap<EmergencySeverity, EmergencyProtocol>> rebuilt =
                    new EnumMap<>(EmergencyType.class);
            for (EmergencyProtocol protocol : safeLoaded) {
                if (protocol == null || protocol.getEmergencyType() == null || protocol.getSeverity() == null) {
                    continue;
                }
                rebuilt.computeIfAbsent(protocol.getEmergencyType(), k -> new EnumMap<>(EmergencySeverity.class))
                        .putIfAbsent(protocol.getSeverity(), protocol);
            }
            this.protocolIndex = rebuilt;
            log.info("Decision Engine loaded {} active emergency protocols", safeLoaded.size());
        } finally {
            protocolReloadLock.unlock();
        }
    }

    @Override
    public OperationMode getMode() {
        return this.mode;
    }

    @Override
    @Transactional
    public void setMode(OperationMode mode) {
        this.mode = mode;
        String val = "\"" + mode.getValue() + "\"";
        String desc = "Emergency response operation mode: auto or supervised";
        EmergencyConfig config = configRepo.findByKey("operation_mode")
                .map(existing -> {
                    configMapper.updateEntity(existing, val, desc);
                    return existing;
                })
                .orElseGet(() -> configMapper.toEntity("operation_mode", val, desc));
        configRepo.save(config);
        runAfterCommit(() -> messagingTemplate.convertAndSend("/topic/emergency/mode", new OperationModeVm(mode)));
        log.info("Emergency operation mode updated to: {}", mode);
    }

    @Override
    public List<PendingConfirmationVm> getPendingConfirmations() {
        return pendingConfirmations.entrySet().stream()
                .map(entry -> new PendingConfirmationVm(
                        entry.getKey(),
                        incidentMapper.toVm(entry.getValue().incident()),
                        protocolMapper.toVm(entry.getValue().protocol()),
                        entry.getValue().timeoutAt()))
                .toList();
    }

    @Override
    public void cancelPendingConfirmation(String incidentId) {
        if (incidentId == null || incidentId.isBlank()) {
            return;
        }
        PendingItem item = removePendingItem(incidentId);
        if (item != null && item.timerFuture() != null) {
            item.timerFuture().cancel(false);
        }
        if (item != null) {
            runInTransaction(() -> {
                EmergencyIncident persisted = incidentRepo.findById(incidentId).orElse(item.incident());
                if (persisted != null && persisted.getStatus() == IncidentStatus.PENDING_CONFIRMATION) {
                    persisted.setStatus(IncidentStatus.ACTIVE);
                    persisted.setConfirmationRequired(false);
                    persisted.setConfirmationTimeoutAt(null);
                    appendTimeline(persisted, "pending_confirmation_cancelled", Map.of());
                    incidentRepo.save(persisted);
                }
                return null;
            });
        }
    }

    private void registerPendingItem(String incidentId, PendingItem item) {
        pendingConfirmations.put(incidentId, item);
        if (item != null && item.incident() != null
                && item.incident().getDroneId() != null && !item.incident().getDroneId().isBlank()) {
            pendingIncidentIdsByDrone
                    .computeIfAbsent(item.incident().getDroneId(), k -> ConcurrentHashMap.newKeySet())
                    .add(incidentId);
        }
    }

    private PendingItem removePendingItem(String incidentId) {
        PendingItem removed = pendingConfirmations.remove(incidentId);
        if (removed != null && removed.incident() != null
                && removed.incident().getDroneId() != null && !removed.incident().getDroneId().isBlank()) {
            String droneId = removed.incident().getDroneId();
            Set<String> ids = pendingIncidentIdsByDrone.get(droneId);
            if (ids != null) {
                ids.remove(incidentId);
                if (ids.isEmpty()) {
                    pendingIncidentIdsByDrone.remove(droneId, ids);
                }
            }
        }
        return removed;
    }

    @Override
    public EmergencyIncidentVm confirmAction(String incidentId, boolean approved, String userId) {
        PendingItem item = removePendingItem(incidentId);
        EmergencyIncident incident;
        EmergencyProtocol protocol;

        if (item != null) {
            if (item.timerFuture() != null) {
                item.timerFuture().cancel(true);
            }
            incident = incidentRepo.findById(incidentId).orElse(item.incident());
            protocol = item.protocol();
        } else {
            incident = incidentRepo.findById(incidentId)
                    .filter(existing -> existing.getStatus() == IncidentStatus.PENDING_CONFIRMATION)
                    .orElseThrow(() -> new NotFoundException(MessageCode.PENDING_CONFIRMATION_NOT_FOUND, "id",
                            incidentId));
            protocol = findMatchingProtocol(incident.getEmergencyType(), incident.getSeverity());
        }

        String actor = userId != null && !userId.isBlank() ? userId : "operator";
        incident.setConfirmedBy(actor);
        incident.setConfirmedAt(ZonedDateTime.now());

        if (approved) {
            ResponseAction responseAction = (incident.getLostC2ProcedureApplied() != null && incident.getResponseAction() != null)
                    ? incident.getResponseAction()
                    : (protocol != null ? protocol.getResponseAction()
                            : (incident.getResponseAction() != null ? incident.getResponseAction() : ResponseAction.LAND));
            ResponseAction fallbackAction = protocol != null ? protocol.getFallbackAction() : null;
            if (isSupersededByActiveManeuver(incident, responseAction, protocol)) {
                log.info("Confirmed action {} for incident {} suppressed by active higher-rank maneuver", responseAction, incidentId);
                return incidentMapper.toVm(incident);
            }
            log.info("Action {} confirmed by user {} for incident {}", responseAction, actor, incidentId);
            responseExecutorService.executeResponse(incident, responseAction, fallbackAction);
        } else {
            log.info("Action rejected by user {} for incident {}", actor, incidentId);
            incident.setStatus(IncidentStatus.REJECTED);
            incident.setResolvedAt(ZonedDateTime.now());
            incident.setResolvedBy(actor);
            incident.setResolutionNotes("Action rejected by operator");
            appendTimeline(incident, "action_rejected", Map.of("operator", actor));
            runInTransaction(() -> incidentRepo.save(incident));
            runAfterCommit(() -> {
                if (emergencyEventPublisher != null) {
                    emergencyEventPublisher.publishStateEvent(EmergencyStateEvent.INCIDENT_RESOLVED, incident);
                }
                alertClient.resolveAlertsByIncident(incidentId, "Emergency action rejected by operator " + actor);
            });
        }

        Map<String, Object> confirmPayload = Map.of(
                "incidentId", incidentId,
                "approved", approved,
                "confirmedBy", actor,
                "action", incident.getResponseAction() != null ? incident.getResponseAction().name() : "");
        runAfterCommit(() -> messagingTemplate.convertAndSend("/topic/emergency/confirmed", (Object) confirmPayload));
        broadcastIncident(incident);

        return incidentMapper.toVm(incident);
    }

    @Override
    public EmergencyProtocol findMatchingProtocol(EmergencyType type, EmergencySeverity severity) {
        if (type == null) {
            return null;
        }
        EnumMap<EmergencySeverity, EmergencyProtocol> bySeverity = protocolIndex.get(type);
        if (bySeverity == null || bySeverity.isEmpty()) {
            return null;
        }
        if (severity != null) {
            EmergencyProtocol exact = bySeverity.get(severity);
            if (exact != null) {
                return exact;
            }
            int targetOrd = severity.ordinal();
            EmergencyProtocol best = null;
            int bestDist = Integer.MAX_VALUE;
            for (Map.Entry<EmergencySeverity, EmergencyProtocol> entry : bySeverity.entrySet()) {
                int dist = Math.abs(entry.getKey().ordinal() - targetOrd);
                if (best == null
                        || dist < bestDist
                        || (dist == bestDist && entry.getKey().ordinal() > best.getSeverity().ordinal())) {
                    best = entry.getValue();
                    bestDist = dist;
                }
            }
            return best;
        }
        return bySeverity.values().iterator().next();
    }

    @Override
    public void processEmergency(EmergencyIncident incident) {
        FlightSummaryVm flight = (flightClient != null && incident.getFlightId() != null && !incident.getFlightId().isBlank())
                ? flightClient.getFlightById(incident.getFlightId()).orElse(null)
                : null;
        applyOperationalIntentAndVnCompliance(incident, flight);

        EmergencyProtocol protocol = findMatchingProtocol(incident.getEmergencyType(), incident.getSeverity());
        if (isDelegatedFromConflict(incident.getDetectionData())) {
            if (protocol != null) {
                incident.setProtocolId(protocol.getId());
            }
            incident.setWasAutoExecuted(true);
            incident.setConfirmationRequired(false);
            ResponseAction acasAction = extractDelegatedConflictAction(incident.getDetectionData());
            markContingentNotified(incident);
            responseExecutorService.recordDelegatedConflictAudit(incident, acasAction);
            return;
        }

        ResponseAction primaryAction = protocol != null && protocol.getResponseAction() != null
                ? protocol.getResponseAction()
                : ResponseAction.LAND;
        ResponseAction fallbackAction = protocol != null ? protocol.getFallbackAction() : null;

        if (incident.getEmergencyType() == EmergencyType.SIGNAL_LOST
                && flight != null
                && flight.lostC2LinkProcedure() != null
                && !flight.lostC2LinkProcedure().isBlank()) {
            ResponseAction mappedLostC2 = mapLostC2Procedure(flight.lostC2LinkProcedure());
            if (mappedLostC2 != null) {
                incident.setLostC2ProcedureApplied(flight.lostC2LinkProcedure().trim().toUpperCase(Locale.ROOT));
                primaryAction = mappedLostC2;
                appendTimeline(incident, "lost_c2_procedure_applied", Map.of(
                        "declaredProcedure", incident.getLostC2ProcedureApplied(),
                        "mappedAction", primaryAction.name()));
            }
        }

        boolean estopGateTriggered = shouldTriggerEstopSafetyGate(primaryAction, fallbackAction, flight, incident);
        if (estopGateTriggered) {
            incident.setEstopSafetyGateTriggered(Boolean.TRUE);
            appendTimeline(incident, "estop_safety_gate_triggered", Map.of(
                    "groundRiskBufferM", incident.getGroundRiskBufferM() != null ? incident.getGroundRiskBufferM() : 0.0));
        }

        if (isSupersededByActiveManeuver(incident, primaryAction, protocol)) {
            return;
        }
        if (isRedundantRthForDivertedFlight(incident, primaryAction, protocol, flight)) {
            return;
        }
        cancelLowerRankPendingConfirmations(incident, primaryAction);

        if (protocol == null && !estopGateTriggered) {
            log.warn("No matching protocol for {} (severity: {}). Using action {}.",
                    incident.getEmergencyType(), incident.getSeverity(), primaryAction);
            incident.setWasAutoExecuted(true);
            alertClient.publishAlert(buildFallbackAlertPayload(
                    incident,
                    "AUTO FAILSAFE: " + primaryAction + " executing for "
                            + (incident.getEmergencyType() != null ? incident.getEmergencyType().getValue() : "emergency")
                            + ". " + (incident.getMessage() != null ? incident.getMessage() : ""),
                    "ALERT_AUTO_FAILSAFE",
                    buildAutoFailsafeAlertParams(incident, primaryAction.name())));
            markContingentNotified(incident);
            final ResponseAction fallbackPrimaryAction = primaryAction;
            ResponseExecutorServiceImpl.runWithPreloadedFlight(flight, () -> responseExecutorService.executeResponse(incident, fallbackPrimaryAction, null));
            return;
        }

        if (protocol != null) {
            incident.setProtocolId(protocol.getId());
        }

        boolean immediateBatteryExhaustion = isBatteryBelowCriticalFloor(incident.getDetectionData());
        boolean requiresConfirm = estopGateTriggered
                || ((this.mode == OperationMode.SUPERVISED)
                        && incident.getSeverity() != EmergencySeverity.EMERGENCY
                        && !immediateBatteryExhaustion
                        && (protocol == null || protocol.isRequiresConfirmation()));

        if (!requiresConfirm) {
            incident.setWasAutoExecuted(true);
            alertClient.publishAlert(buildAlertPayload(
                    incident,
                    protocol,
                    "AUTO FAILSAFE: " + primaryAction + " executing for "
                            + incident.getEmergencyType().getValue() + ". " + incident.getMessage(),
                    "ALERT_AUTO_FAILSAFE",
                    buildAutoFailsafeAlertParams(incident, primaryAction.name())));
            markContingentNotified(incident);
            final ResponseAction effectivePrimaryAction = primaryAction;
            ResponseExecutorServiceImpl.runWithPreloadedFlight(flight, () -> responseExecutorService.executeResponse(incident, effectivePrimaryAction, fallbackAction));
        } else {
            EmergencyProtocol confirmationProtocol = protocol != null
                    ? protocol
                    : EmergencyProtocol.builder()
                            .id("sora-estop-safety-gate")
                            .name("SORA GRB ESTOP Safety Gate")
                            .emergencyType(incident.getEmergencyType())
                            .severity(incident.getSeverity())
                            .responseAction(primaryAction)
                            .fallbackAction(ResponseAction.LAND)
                            .requiresConfirmation(true)
                            .confirmationTimeoutSeconds(30)
                            .autoExecuteOnTimeout(true)
                            .priority(1)
                            .build();
            queueForConfirmation(incident, confirmationProtocol, primaryAction);
        }
    }

    private void queueForConfirmation(EmergencyIncident incident, EmergencyProtocol protocol, ResponseAction effectiveAction) {
        int timeoutSec = protocol.getConfirmationTimeoutSeconds() > 0 ? protocol.getConfirmationTimeoutSeconds() : 30;
        ZonedDateTime timeoutAt = ZonedDateTime.now().plusSeconds(timeoutSec);

        incident.setStatus(IncidentStatus.PENDING_CONFIRMATION);
        incident.setConfirmationRequired(true);
        incident.setConfirmationTimeoutAt(timeoutAt);
        incident.setResponseAction(effectiveAction != null ? effectiveAction : protocol.getResponseAction());
        appendTimeline(incident, "awaiting_confirmation", Map.of(
                "action", incident.getResponseAction().name(),
                "timeoutSeconds", timeoutSec));
        markContingentNotified(incident);
        runInTransaction(() -> incidentRepo.save(incident));

        PendingConfirmationVm pendingVm = new PendingConfirmationVm(
                incident.getId(),
                incidentMapper.toVm(incident),
                protocolMapper.toVm(protocol),
                timeoutAt);
        runAfterCommit(() -> messagingTemplate.convertAndSend("/topic/emergency/pending", pendingVm));
        broadcastIncident(incident);

        alertClient.publishAlert(buildAlertPayload(
                incident,
                protocol,
                "CRITICAL EMERGENCY: Action " + incident.getResponseAction() + " awaits confirmation. Timeout in "
                        + timeoutSec + "s",
                "ALERT_CONFIRMATION_REQUIRED",
                Map.of(
                        "action", incident.getResponseAction().name(),
                        "timeoutSec", timeoutSec)));

        ScheduledFuture<?> timer = scheduler.schedule(() -> {
            try {
                handleTimeout(incident.getId());
            } catch (ObjectOptimisticLockingFailureException ex) {
                log.warn("Confirmation timeout skipped for incident {} due to concurrent update: {}",
                        incident.getId(), ex.getMessage());
            } catch (Exception ex) {
                log.error("Error executing confirmation timeout for incident {}: {}", incident.getId(),
                        ex.getMessage());
            }
        }, timeoutSec, TimeUnit.SECONDS);

        registerPendingItem(incident.getId(), new PendingItem(incident, protocol, timeoutAt, timer));
        log.info("Incident {} queued for confirmation (timeout: {}s)", incident.getId(), timeoutSec);
    }

    public void handleTimeout(String incidentId) {
        PendingItem item = removePendingItem(incidentId);
        if (item == null) { return; }

        record TimeoutDecision(EmergencyIncident incident, ResponseAction action, ResponseAction fallback, boolean autoExecute) {}
        TimeoutDecision decision = runInTransaction(() -> {
            EmergencyIncident incident = incidentRepo.findByIdForUpdate(incidentId)
                    .or(() -> incidentRepo.findById(incidentId))
                    .orElse(item.incident());
            if (incident.getStatus() != IncidentStatus.PENDING_CONFIRMATION) { return null; }
            ResponseAction timeoutAction = incident.getResponseAction() != null
                    ? incident.getResponseAction()
                    : item.protocol().getResponseAction();
            ResponseAction timeoutFallback = item.protocol().getFallbackAction();
            if (item.protocol().isAutoExecuteOnTimeout()) {
                if (Boolean.TRUE.equals(incident.getEstopSafetyGateTriggered()) && timeoutAction == ResponseAction.ESTOP) {
                    log.warn("SORA GRB ESTOP safety gate: downgrading unattended timeout for incident {} from ESTOP to LAND", incidentId);
                    timeoutAction = ResponseAction.LAND;
                    timeoutFallback = null;
                    appendTimeline(incident, "estop_safety_gate_timeout_downgraded_to_land", Map.of("originalAction", ResponseAction.ESTOP.name()));
                }
                log.warn("Timeout reached for incident {}. Auto-executing action: {}", incidentId, timeoutAction);
                incident.setWasAutoExecuted(true);
                appendTimeline(incident, "confirmation_timeout_auto_executed", Map.of("action", timeoutAction != null ? timeoutAction.name() : ResponseAction.LAND.name()));
                return new TimeoutDecision(incident, timeoutAction, timeoutFallback, true);
            }
            log.warn("Timeout reached for incident {}. Protocol requires escalation.", incidentId);
            incident.setStatus(IncidentStatus.ESCALATED);
            appendTimeline(incident, "confirmation_timeout_escalated", Map.of());
            incidentRepo.save(incident);
            return new TimeoutDecision(incident, null, null, false);
        });

        if (decision == null) { return; }
        if (decision.autoExecute()) {
            responseExecutorService.executeResponse(decision.incident(), decision.action(), decision.fallback());
        } else {
            broadcastIncident(decision.incident());
        }
    }

    private <T> T runInTransaction(Supplier<T> work) {
        return transactionTemplate != null ? transactionTemplate.execute(status -> work.get()) : work.get();
    }

    private void applyOperationalIntentAndVnCompliance(EmergencyIncident incident, FlightSummaryVm flight) {
        if (incident.getContingentDeclaredAt() == null) {
            incident.setContingentDeclaredAt(ZonedDateTime.now());
        }
        incident.setOperationalIntentState(OperationalIntentState.CONTINGENT);
        double resolvedGrb = resolveGroundRiskBuffer(flight, incident);
        if (incident.getGroundRiskBufferM() == null) {
            incident.setGroundRiskBufferM(resolvedGrb);
        }
        if (incident.getVnAuthorityTier() == null) {
            incident.setVnAuthorityTier(resolveVnAuthorityTier(flight, incident));
        }
        if (incident.getInterdictionOrderLevel() == null) {
            incident.setInterdictionOrderLevel(resolveInterdictionOrderLevel(incident));
        }
    }

    private void markContingentNotified(EmergencyIncident incident) {
        ZonedDateTime now = ZonedDateTime.now();
        incident.setErpNotified(Boolean.TRUE);
        if (incident.getContingentDeclaredAt() == null) {
            incident.setContingentDeclaredAt(now);
        }
        incident.setContingentNotifiedAt(now);
        long slaMs = Duration.between(incident.getContingentDeclaredAt(), now).toMillis();
        if (slaMs > 5000L) {
            log.warn("CONTINGENT notification SLA exceeded 5s ({}ms) for incident {}", slaMs, incident.getId());
        }
    }

    private boolean isSupersededByActiveManeuver(
            EmergencyIncident incident,
            ResponseAction primaryAction,
            EmergencyProtocol protocol) {
        if (incident == null || incident.getDroneId() == null || incident.getDroneId().isBlank()
                || primaryAction == null || primaryAction == ResponseAction.NONE) {
            return false;
        }
        List<EmergencyIncident> executing = incidentRepo.findByDroneIdAndStatusInOrderByDetectedAtDesc(
                incident.getDroneId(), List.of(IncidentStatus.EXECUTING));
        if (executing == null || executing.isEmpty()) {
            return false;
        }
        EmergencyIncident dominantExecuting = executing.stream()
                .filter(existing -> existing != null
                        && !java.util.Objects.equals(existing.getId(), incident.getId())
                        && existing.getResponseAction() != null
                        && existing.getResponseAction() != ResponseAction.NONE)
                .max(Comparator.comparingInt(existing -> actionSafetyRank(existing.getResponseAction())))
                .orElse(null);
        if (dominantExecuting == null) {
            return false;
        }

        boolean imminentCollision = incident.getEmergencyType() == EmergencyType.COLLISION_AIRCRAFT
                || incident.getEmergencyType() == EmergencyType.COLLISION_OBSTACLE;
        if (imminentCollision) {
            return false;
        }
        boolean geofenceDivertOverRth = incident.getEmergencyType() == EmergencyType.GEOFENCE_BREACH
                && primaryAction == ResponseAction.DIVERT
                && dominantExecuting.getResponseAction() == ResponseAction.RTH;
        if (geofenceDivertOverRth) {
            return false;
        }

        int existingRank = actionSafetyRank(dominantExecuting.getResponseAction());
        int incomingRank = actionSafetyRank(primaryAction);
        boolean existingCollisionManeuver = dominantExecuting.getEmergencyType() == EmergencyType.COLLISION_AIRCRAFT
                || dominantExecuting.getEmergencyType() == EmergencyType.COLLISION_OBSTACLE;
        boolean shouldSuppress = existingRank >= incomingRank
                || (existingCollisionManeuver && incident.getSeverity() == EmergencySeverity.WARNING);
        if (!shouldSuppress) {
            return false;
        }

        log.info("Suppressing {} ({}) for drone {}: already executing {} via incident {}",
                primaryAction, incident.getEmergencyType(), incident.getDroneId(),
                dominantExecuting.getResponseAction(), dominantExecuting.getId());
        if (protocol != null) {
            incident.setProtocolId(protocol.getId());
        }
        incident.setStatus(IncidentStatus.ACTIVE);
        incident.setResponseAction(ResponseAction.NONE);
        incident.setConfirmationRequired(false);
        incident.setWasAutoExecuted(false);
        appendTimeline(incident, "superseded_by_active_maneuver", Map.of(
                "activeIncidentId", dominantExecuting.getId() != null ? dominantExecuting.getId() : "",
                "activeAction", dominantExecuting.getResponseAction().name(),
                "suppressedAction", primaryAction.name()));
        markContingentNotified(incident);
        runInTransaction(() -> incidentRepo.save(incident));

        AlertPostVm alert = protocol != null
                ? buildAlertPayload(
                        incident,
                        protocol,
                        "ACTIVE MANEUVER RETAINED (" + dominantExecuting.getResponseAction()
                                + "): Suppressed competing " + primaryAction + " for "
                                + incident.getEmergencyType().getValue(),
                        "ALERT_MANEUVER_RETAINED",
                        Map.of(
                                "activeAction", dominantExecuting.getResponseAction().name(),
                                "suppressedAction", primaryAction.name()))
                : buildFallbackAlertPayload(
                        incident,
                        "ACTIVE MANEUVER RETAINED (" + dominantExecuting.getResponseAction()
                                + "): Suppressed competing " + primaryAction,
                        "ALERT_MANEUVER_RETAINED",
                        Map.of(
                                "activeAction", dominantExecuting.getResponseAction().name(),
                                "suppressedAction", primaryAction.name()));
        alertClient.publishAlert(alert);
        broadcastIncident(incident);
        return true;
    }

    private boolean isRedundantRthForDivertedFlight(
            EmergencyIncident incident,
            ResponseAction primaryAction,
            EmergencyProtocol protocol,
            FlightSummaryVm flight) {
        if (incident == null || primaryAction != ResponseAction.RTH || flight == null
                || flight.status() == null || !"diverted".equalsIgnoreCase(flight.status().trim())) {
            return false;
        }
        EmergencyType type = incident.getEmergencyType();
        if (type == EmergencyType.COLLISION_AIRCRAFT
                || type == EmergencyType.COLLISION_OBSTACLE
                || type == EmergencyType.MOTOR_FAILURE
                || type == EmergencyType.BATTERY_CRITICAL
                || type == EmergencyType.RID_EMERGENCY) {
            return false;
        }

        log.info("Suppressing redundant RTH ({}) for flight {}: flight is already executing active DIVERTED contingency",
                type, flight.id());
        if (protocol != null) {
            incident.setProtocolId(protocol.getId());
        }
        incident.setStatus(IncidentStatus.ACTIVE);
        incident.setResponseAction(ResponseAction.NONE);
        incident.setConfirmationRequired(false);
        incident.setWasAutoExecuted(false);
        appendTimeline(incident, "superseded_by_active_contingency", Map.of(
                "flightId", flight.id() != null ? flight.id() : "",
                "flightStatus", flight.status(),
                "suppressedAction", primaryAction.name()));
        markContingentNotified(incident);
        runInTransaction(() -> incidentRepo.save(incident));

        AlertPostVm alert = protocol != null
                ? buildAlertPayload(
                        incident,
                        protocol,
                        "ACTIVE CONTINGENCY RETAINED: Flight is already executing RTH/diversion; suppressed duplicate RTH for "
                                + (type != null ? type.getValue() : "emergency"),
                        "ALERT_MANEUVER_RETAINED",
                        Map.of(
                                "activeAction", "RTH",
                                "suppressedAction", primaryAction.name()))
                : buildFallbackAlertPayload(
                        incident,
                        "ACTIVE CONTINGENCY RETAINED: Suppressed duplicate RTH while flight is diverted",
                        "ALERT_MANEUVER_RETAINED",
                        Map.of(
                                "activeAction", "RTH",
                                "suppressedAction", primaryAction.name()));
        alertClient.publishAlert(alert);
        broadcastIncident(incident);
        return true;
    }

    private void cancelLowerRankPendingConfirmations(EmergencyIncident incoming, ResponseAction primaryAction) {
        if (incoming == null || incoming.getDroneId() == null || incoming.getDroneId().isBlank()) {
            return;
        }
        Set<String> dronePendingIds = pendingIncidentIdsByDrone.get(incoming.getDroneId());
        if (dronePendingIds == null || dronePendingIds.isEmpty()) {
            return;
        }
        int incomingRank = actionSafetyRank(primaryAction);
        for (String pendingId : List.copyOf(dronePendingIds)) {
            if (java.util.Objects.equals(pendingId, incoming.getId())) {
                continue;
            }
            PendingItem item = pendingConfirmations.get(pendingId);
            if (item == null || item.incident() == null) {
                continue;
            }
            if (actionSafetyRank(item.incident().getResponseAction()) < incomingRank) {
                PendingItem removed = removePendingItem(pendingId);
                if (removed != null && removed.timerFuture() != null) {
                    removed.timerFuture().cancel(false);
                }
                if (removed != null) {
                    EmergencyIncident superseded = runInTransaction(() -> {
                        EmergencyIncident target = incidentRepo.findById(pendingId).orElse(removed.incident());
                        if (target != null && target.getStatus() == IncidentStatus.PENDING_CONFIRMATION) {
                            target.setStatus(IncidentStatus.RESOLVED);
                            target.setConfirmationRequired(false);
                            target.setConfirmationTimeoutAt(null);
                            target.setResolvedAt(ZonedDateTime.now());
                            target.setResolvedBy("system");
                            target.setResolutionNotes("Superseded by higher-priority emergency "
                                    + (incoming.getEmergencyType() != null ? incoming.getEmergencyType().name() : "")
                                    + " (" + primaryAction + ")");
                            appendTimeline(target, "pending_confirmation_superseded", Map.of(
                                    "supersedingIncidentId", incoming.getId() != null ? incoming.getId() : "",
                                    "supersedingAction", primaryAction != null ? primaryAction.name() : ""));
                            incidentRepo.save(target);
                            return target;
                        }
                        return null;
                    });
                    if (superseded != null) {
                        broadcastIncident(superseded);
                    }
                }
            }
        }
    }

    private static int actionSafetyRank(ResponseAction action) {
        if (action == null) {
            return 0;
        }
        return switch (action) {
            case NONE -> 0;
            case HOVER -> 1;
            case CLIMB, DESCEND -> 2;
            case RTH, DIVERT -> 3;
            case LAND -> 4;
            case ESTOP -> 5;
        };
    }

    private static ResponseAction mapLostC2Procedure(String rawProcedure) {
        if (rawProcedure == null || rawProcedure.isBlank()) {
            return null;
        }
        return switch (rawProcedure.trim().toUpperCase(Locale.ROOT)) {
            case "RETURN_TO_HOME", "RTH", "RTL" -> ResponseAction.RTH;
            case "LAND_IMMEDIATELY", "LAND_NOW", "DESCEND_AND_LAND", "LAND" -> ResponseAction.LAND;
            case "HOVER_AND_WAIT", "HOVER" -> ResponseAction.HOVER;
            case "DIVERT_TO_ALTERNATE", "DIVERT" -> ResponseAction.DIVERT;
            case "CONTINUE_MISSION" -> ResponseAction.NONE;
            default -> null;
        };
    }

    private static boolean shouldTriggerEstopSafetyGate(
            ResponseAction primary,
            ResponseAction fallback,
            FlightSummaryVm flight,
            EmergencyIncident incident) {
        boolean estopReachable = primary == ResponseAction.ESTOP
                || (fallback == ResponseAction.ESTOP
                        && (primary == ResponseAction.RTH || primary == ResponseAction.DIVERT));
        if (!estopReachable) {
            return false;
        }
        boolean controlledGround = flight != null
                && flight.populationDensityClass() != null
                && "CONTROLLED_GROUND".equalsIgnoreCase(flight.populationDensityClass().trim());
        if (controlledGround) {
            return false;
        }
        if (flight != null && flight.populationDensityClass() != null) {
            String pop = flight.populationDensityClass().trim().toUpperCase(Locale.ROOT);
            if (!"SPARSELY_POPULATED".equals(pop)) {
                return true;
            }
        }
        double grb = resolveGroundRiskBuffer(flight, incident);
        if (grb > 0.0) {
            return true;
        }
        return incident.getAltitude() != null && incident.getAltitude() > 15.0;
    }

    private static double resolveGroundRiskBuffer(FlightSummaryVm flight, EmergencyIncident incident) {
        if (flight != null && flight.groundRiskBufferM() != null && flight.groundRiskBufferM() > 0.0) {
            return flight.groundRiskBufferM();
        }
        return incident.getAltitude() != null && incident.getAltitude() > 0.0
                ? Math.max(15.0, incident.getAltitude())
                : 0.0;
    }

    private static VnAuthorityTier resolveVnAuthorityTier(FlightSummaryVm flight, EmergencyIncident incident) {
        if (flight != null && flight.flightType() != null
                && ("EMERGENCY".equalsIgnoreCase(flight.flightType()) || "RESCUE".equalsIgnoreCase(flight.flightType()))) {
            return VnAuthorityTier.URGENT_RESCUE_EXEMPT;
        }
        double alt = flight != null && flight.cruisingAltitudeM() != null
                ? flight.cruisingAltitudeM()
                : (incident.getAltitude() != null ? incident.getAltitude() : 0.0);
        if (alt >= 120.0) {
            return VnAuthorityTier.CUC_TAC_CHIEN;
        }
        if (alt >= 50.0) {
            return VnAuthorityTier.BO_TU_LENH_QUAN_KHU;
        }
        return VnAuthorityTier.BO_CHQS_TINH;
    }

    private static InterdictionOrderLevel resolveInterdictionOrderLevel(EmergencyIncident incident) {
        if (incident.getEmergencyType() == null) {
            return InterdictionOrderLevel.NONE;
        }
        boolean airspaceViolation = incident.getEmergencyType() == EmergencyType.GEOFENCE_BREACH
                || incident.getEmergencyType() == EmergencyType.GEOFENCE_WARNING
                || incident.getEmergencyType() == EmergencyType.COLLISION_AIRCRAFT;
        if (!airspaceViolation && incident.getSeverity() != EmergencySeverity.EMERGENCY) {
            return InterdictionOrderLevel.NONE;
        }
        if (incident.getSeverity() == EmergencySeverity.EMERGENCY) {
            return InterdictionOrderLevel.FORCED_LANDING;
        }
        if (incident.getSeverity() == EmergencySeverity.CRITICAL) {
            return InterdictionOrderLevel.FLIGHT_SUSPENSION;
        }
        return InterdictionOrderLevel.PERMIT_CANCELLATION;
    }

    private AlertPostVm buildAlertPayload(
            EmergencyIncident incident,
            EmergencyProtocol protocol,
            String message,
            String messageKey,
            Map<String, Object> messageParams) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("emergencyType", incident.getEmergencyType() != null ? incident.getEmergencyType().getValue() : null);
        details.put("responseAction", protocol.getResponseAction() != null ? protocol.getResponseAction().name() : null);
        details.put("protocolId", protocol.getId());
        attachAlertMessageMetadata(details, messageKey, messageParams);
        return new AlertPostVm(
                mapEmergencyTypeToAlertType(incident.getEmergencyType()),
                mapToAlertSeverity(incident.getSeverity()),
                incident.getFlightId(),
                incident.getDroneId(),
                null,
                null,
                incident.getId(),
                message,
                details);
    }

    private AlertPostVm buildFallbackAlertPayload(
            EmergencyIncident incident,
            String message,
            String messageKey,
            Map<String, Object> messageParams) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("emergencyType", incident.getEmergencyType() != null ? incident.getEmergencyType().getValue() : null);
        details.put("responseAction", ResponseAction.LAND.name());
        attachAlertMessageMetadata(details, messageKey, messageParams);
        return new AlertPostVm(
                mapEmergencyTypeToAlertType(incident.getEmergencyType()),
                mapToAlertSeverity(incident.getSeverity()),
                incident.getFlightId(),
                incident.getDroneId(),
                null,
                null,
                incident.getId(),
                message,
                details);
    }

    private static void attachAlertMessageMetadata(
            Map<String, Object> details,
            String messageKey,
            Map<String, Object> messageParams) {
        if (details == null || messageKey == null || messageKey.isBlank()) {
            return;
        }
        details.put("messageKey", messageKey);
        details.put("messageParams", messageParams != null ? new LinkedHashMap<>(messageParams) : Map.of());
    }

    private static Map<String, Object> buildAutoFailsafeAlertParams(EmergencyIncident incident, String actionName) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("action", actionName);
        params.put("incidentMessage", incident.getMessage() != null ? incident.getMessage() : "");
        Map<String, Object> detectionData = incident.getDetectionData();
        if (detectionData != null && detectionData.get("messageKey") instanceof String incKey && !incKey.isBlank()) {
            params.put("incidentMessageKey", incKey);
            Object incParams = detectionData.get("messageParams");
            if (incParams instanceof Map<?, ?>) {
                params.put("incidentMessageParams", incParams);
            }
        }
        return params;
    }

    private String mapEmergencyTypeToAlertType(EmergencyType type) {
        if (type == null) {
            return "EMERGENCY_INCIDENT";
        }
        return switch (type) {
            case BATTERY_CRITICAL -> "BATTERY_CRITICAL";
            case BATTERY_LOW, BATTERY_RAPID_DISCHARGE -> "BATTERY_LOW";
            case SIGNAL_LOST -> "C2_LINK_LOST_CONTINGENT";
            case SIGNAL_WEAK -> "SIGNAL_LOSS";
            case GEOFENCE_BREACH -> "GEOFENCE_BREACH";
            case GEOFENCE_WARNING -> "GEOFENCE_VIOLATION";
            case COLLISION_AIRCRAFT, COLLISION_OBSTACLE -> "COLLISION_WARNING";
            case MOTOR_FAILURE, MOTOR_ANOMALY -> "MOTOR_FAILURE";
            case GPS_LOST, GPS_DEGRADED -> "GPS_FAILURE";
            case WEATHER_WIND, WEATHER_VISIBILITY -> "WEATHER_HAZARD";
            case RID_EMERGENCY -> "RID_EMERGENCY";
            case CONFORMANCE_TIMEOUT -> "CONFORMANCE_TIMEOUT";
        };
    }

    private void broadcastIncident(EmergencyIncident incident) {
        EmergencyIncidentVm vm = incidentMapper.toVm(incident);
        String droneId = incident.getDroneId();
        String flightId = incident.getFlightId();
        int priority = EMERGENCY_PRIORITY.getOrDefault(incident.getEmergencyType(), 50);
        boolean playAlarm = incident.getSeverity() == EmergencySeverity.EMERGENCY
                || incident.getSeverity() == EmergencySeverity.CRITICAL;
        EmergencyNotificationVm notificationVm = new EmergencyNotificationVm(
                incident.getId(),
                incident.getIncidentNumber(),
                droneId,
                flightId,
                incident.getEmergencyType() != null ? incident.getEmergencyType().getValue() : null,
                incident.getSeverity() != null ? incident.getSeverity().getValue() : null,
                incident.getStatus() != null ? incident.getStatus().getValue() : null,
                incident.getResponseAction() != null ? incident.getResponseAction().name() : null,
                priority,
                playAlarm,
                incident.getStatus() == IncidentStatus.PENDING_CONFIRMATION,
                incident.getConfirmationTimeoutAt(),
                incident.getId() != null ? "/emergency/incidents/" + incident.getId() : "/emergency",
                incident.getMessage(),
                ZonedDateTime.now());
        boolean publishCreated = emergencyEventPublisher != null
                && EmergencyIncidentServiceImpl.OPEN_STATUSES.contains(incident.getStatus());
        runAfterCommit(() -> {
            if (publishCreated) {
                emergencyEventPublisher.publishStateEvent(EmergencyStateEvent.INCIDENT_CREATED, incident);
            }
            messagingTemplate.convertAndSend("/topic/emergency/incidents", vm);
            messagingTemplate.convertAndSend("/topic/emergency/notifications", notificationVm);
            if (droneId != null && !droneId.isBlank()) {
                messagingTemplate.convertAndSend("/topic/emergency/drone/" + droneId, vm);
            }
            if (flightId != null && !flightId.isBlank()) {
                messagingTemplate.convertAndSend("/topic/emergency/flight/" + flightId, vm);
            }
        });
    }

    private void runAfterCommit(Runnable task) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
        }
    }

    @Override
    public List<EmergencyIncident> prioritizeEmergencies(List<EmergencyIncident> incidents) {
        if (incidents == null) {
            return List.of();
        }
        return incidents.stream()
                .sorted(Comparator.comparingInt(i -> EMERGENCY_PRIORITY.getOrDefault(i.getEmergencyType(), 100)))
                .toList();
    }

    private void appendTimeline(EmergencyIncident incident, String event, Map<String, Object> data) {
        List<IncidentTimelineEntry> timeline = incident.getTimeline() != null
                ? new ArrayList<>(incident.getTimeline())
                : new ArrayList<>();
        timeline.add(new IncidentTimelineEntry(ZonedDateTime.now().toString(), event, data));
        incident.setTimeline(timeline);
    }

    private static boolean isDelegatedFromConflict(Map<String, Object> detectionData) {
        if (detectionData == null || detectionData.isEmpty()) {
            return false;
        }
        Object val = detectionData.get("delegatedFromConflict");
        if (val instanceof Boolean b) {
            return b;
        }
        return val instanceof String s && "true".equalsIgnoreCase(s.trim());
    }

    private static ResponseAction extractDelegatedConflictAction(Map<String, Object> detectionData) {
        if (detectionData != null && detectionData.get("executedAction") instanceof String raw && !raw.isBlank()) {
            ResponseAction parsed = ResponseAction.fromValue(raw.trim());
            if (parsed != null) {
                return parsed;
            }
        }
        return ResponseAction.CLIMB;
    }

    private static boolean isBatteryBelowCriticalFloor(Map<String, Object> detectionData) {
        if (detectionData == null || detectionData.isEmpty()) {
            return false;
        }
        for (String key : List.of("batteryPercentage", "batteryPercent", "batteryLevel", "batteryPct")) {
            Object value = detectionData.get(key);
            if (value instanceof Number num) {
                return num.doubleValue() <= 5.0;
            }
            if (value instanceof String str) {
                try {
                    return Double.parseDouble(str.trim()) <= 5.0;
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return false;
    }

    private String mapToAlertSeverity(EmergencySeverity severity) {
        if (severity == null) {
            return "HIGH";
        }
        return switch (severity) {
            case EMERGENCY, CRITICAL -> "CRITICAL";
            case WARNING -> "MEDIUM";
        };
    }

    @PreDestroy
    public void destroy() {
        scheduler.shutdownNow();
    }
}
