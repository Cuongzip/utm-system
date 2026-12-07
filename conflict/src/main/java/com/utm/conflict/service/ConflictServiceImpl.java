package com.utm.conflict.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.ai.LlmReasoningClient;
import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.utils.LocaleUtils;
import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;
import com.utm.conflict.config.ServiceUrlConfig;
import com.utm.conflict.mapper.ConflictMapper;
import com.utm.conflict.model.Conflict;
import com.utm.conflict.model.enumeration.ConflictSeverity;
import com.utm.conflict.model.enumeration.ConflictStatus;
import com.utm.conflict.model.enumeration.ResolutionStrategy;
import com.utm.conflict.repository.ConflictRepository;
import com.utm.conflict.model.enumeration.ConflictType;
import com.utm.conflict.model.enumeration.EncounterGeometry;
import com.utm.conflict.viewmodel.client.AirspaceCheckPostVm;
import com.utm.conflict.viewmodel.client.AirspaceCheckResponseVm;
import com.utm.conflict.viewmodel.client.AlertTriggerPostVm;
import com.utm.conflict.viewmodel.client.FlightBriefVm;
import com.utm.conflict.viewmodel.client.TelemetryBriefVm;
import com.utm.conflict.viewmodel.conflict.ConflictPostVm;
import com.utm.conflict.viewmodel.conflict.ConflictResolutionAdviceVm;
import com.utm.conflict.viewmodel.conflict.ConflictResolvePostVm;
import com.utm.conflict.viewmodel.conflict.ConflictVm;
import com.utm.conflict.viewmodel.conflict.ResolutionAdviceOptionVm;
import jakarta.annotation.PreDestroy;
import jakarta.persistence.criteria.Predicate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.i18n.LocaleContext;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.client.RestClient;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

@Service
@Slf4j
public class ConflictServiceImpl implements ConflictService {

    private static final double EARTH_RADIUS_M = 6_371_000.0;
    private static final double RESUME_SAFE_HORIZ_BUFFER_M = 200.0;
    private static final double RESUME_CONVERGENCE_HORIZ_M = 150.0;
    private static final double RESUME_CONVERGENCE_LOOKAHEAD_SEC = 60.0;
    private static final int AUTO_RESUME_MAX_DEFERRALS = 3;
    private static final int AUTO_RESUME_DEFER_SECONDS = 15;
    private static final List<ConflictStatus> ACTIVE_STATUSES = List.of(
            ConflictStatus.DETECTED,
            ConflictStatus.NOTIFIED,
            ConflictStatus.ACKNOWLEDGED,
            ConflictStatus.RESOLVING);

    private final ConflictRepository conflictRepository;
    private final ConflictMapper conflictMapper;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;
    private final ServiceUrlConfig serviceUrlConfig;
    private final LlmReasoningClient llmReasoningClient;
    private final ConflictDetectionService conflictDetectionService;
    private final ScheduledExecutorService resumeScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "conflict-resume-timer");
        t.setDaemon(true);
        return t;
    });
    private final ExecutorService resumeExecutor = Executors.newVirtualThreadPerTaskExecutor();

    public ConflictServiceImpl(
            ConflictRepository conflictRepository,
            ConflictMapper conflictMapper,
            ObjectMapper objectMapper,
            RestClient restClient,
            ServiceUrlConfig serviceUrlConfig,
            LlmReasoningClient llmReasoningClient) {
        this(conflictRepository, conflictMapper, objectMapper, restClient, serviceUrlConfig, llmReasoningClient, null);
    }

    @Autowired
    public ConflictServiceImpl(
            ConflictRepository conflictRepository,
            ConflictMapper conflictMapper,
            ObjectMapper objectMapper,
            @Autowired(required = false) RestClient restClient,
            @Autowired(required = false) ServiceUrlConfig serviceUrlConfig,
            @Autowired(required = false) LlmReasoningClient llmReasoningClient,
            @Autowired(required = false) ConflictDetectionService conflictDetectionService) {
        this.conflictRepository = conflictRepository;
        this.conflictMapper = conflictMapper;
        this.objectMapper = objectMapper;
        this.restClient = restClient;
        this.serviceUrlConfig = serviceUrlConfig;
        this.llmReasoningClient = llmReasoningClient;
        this.conflictDetectionService = conflictDetectionService;
    }

    @PreDestroy
    public void shutdownScheduler() {
        resumeScheduler.shutdownNow();
        resumeExecutor.shutdownNow();
    }

    @Override
    @Transactional(readOnly = true)
    public List<ConflictVm> getAllConflicts(String status, String severity, String flightId) {
        ConflictStatus statusEnum = null;
        if (status != null && !status.isBlank()) {
            statusEnum = ConflictStatus.fromValue(status.trim());
            if (statusEnum == null) {
                throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                        "Unsupported conflict status filter: " + status);
            }
        }
        ConflictSeverity severityEnum = null;
        if (severity != null && !severity.isBlank()) {
            severityEnum = ConflictSeverity.fromValue(severity.trim());
            if (severityEnum == null) {
                throw new BadRequestException(MessageCode.INVALID_ALERT_SEVERITY,
                        "Unsupported conflict severity filter: " + severity);
            }
        }
        String cleanFlightId = (flightId != null && !flightId.isBlank()) ? flightId.trim() : null;

        if (statusEnum == null && severityEnum == null && cleanFlightId == null) {
            return conflictMapper.toVmList(conflictRepository.findAllByOrderByDetectedAtDesc());
        }

        final ConflictStatus resolvedStatus = statusEnum;
        final ConflictSeverity resolvedSeverity = severityEnum;
        Specification<Conflict> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (resolvedStatus != null) {
                predicates.add(cb.equal(root.get("status"), resolvedStatus));
            }
            if (resolvedSeverity != null) {
                predicates.add(cb.equal(root.get("severity"), resolvedSeverity));
            }
            if (cleanFlightId != null) {
                predicates.add(cb.or(
                        cb.equal(root.get("primaryFlightId"), cleanFlightId),
                        cb.equal(root.get("secondaryFlightId"), cleanFlightId)));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        return conflictMapper.toVmList(conflictRepository.findAll(spec, Sort.by(Sort.Direction.DESC, "detectedAt")));
    }

    @Override
    @Transactional(readOnly = true)
    public List<ConflictVm> getActiveConflicts() {
        return conflictMapper.toVmList(conflictRepository.findActivePrioritized(ACTIVE_STATUSES));
    }

    @Override
    @Transactional(readOnly = true)
    public ConflictVm getConflictById(String id) {
        Conflict conflict = conflictRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.CONFLICT_NOT_FOUND, "id", id));
        return conflictMapper.toVm(conflict);
    }

    @Override
    @Transactional
    public ConflictVm createConflict(ConflictPostVm postVm, String createdBy) {
        ConflictType typeEnum = ConflictType.fromValue(postVm.conflictType());
        if (typeEnum == null) {
            typeEnum = ConflictType.GEOFENCE_VIOLATION;
        }

        String secondaryFlightId = (postVm.secondaryFlightId() != null && !postVm.secondaryFlightId().isBlank())
                ? postVm.secondaryFlightId().trim()
                : null;
        String airspaceZoneId = (postVm.airspaceZoneId() != null && !postVm.airspaceZoneId().isBlank())
                ? postVm.airspaceZoneId().trim()
                : null;

        ConflictType finalTypeEnum = typeEnum;
        Optional<Conflict> matched;
        if (secondaryFlightId != null) {
            if (secondaryFlightId.equals(postVm.primaryFlightId().trim())) {
                throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                        "Primary and secondary flight IDs must be distinct");
            }
            matched = conflictRepository.findActiveBetweenFlights(
                    postVm.primaryFlightId().trim(), secondaryFlightId, ACTIVE_STATUSES)
                    .stream()
                    .findFirst();
        } else {
            List<Conflict> existingActive = conflictRepository.findByPrimaryFlightIdAndStatusIn(
                    postVm.primaryFlightId(), ACTIVE_STATUSES);
            matched = existingActive.stream()
                    .filter(c -> c.getSecondaryFlightId() == null)
                    .filter(c -> c.getConflictType() == finalTypeEnum)
                    .filter(c -> airspaceZoneId == null || Objects.equals(airspaceZoneId, c.getAirspaceZoneId()))
                    .findFirst();
        }

        if (matched.isPresent()) {
            Conflict existing = matched.get();
            ConflictSeverity previousSeverity = existing.getSeverity();
            conflictMapper.updateEntityFromPostVm(existing, postVm);
            if (postVm.hubId() != null && !postVm.hubId().isBlank() && existing.getHubId() == null) {
                existing.setHubId(postVm.hubId().trim());
            }
            if (airspaceZoneId != null && existing.getAirspaceZoneId() == null) {
                existing.setAirspaceZoneId(airspaceZoneId);
            }
            Conflict saved = conflictRepository.save(existing);
            notifyDetectorOfActiveConflict(saved);
            log.info("Updated existing active conflict {} ({}) for flight {}", saved.getId(), saved.getConflictType(),
                    saved.getPrimaryFlightId());
            if (previousSeverity != saved.getSeverity() || extractExplicitAlertType(postVm) != null) {
                runAfterCommit(() -> publishConflictAlert(saved, postVm));
            }
            return conflictMapper.toVm(saved);
        }

        Conflict entity = conflictMapper.toEntity(postVm,
                createdBy != null && !createdBy.isBlank() ? createdBy : "system");
        Conflict saved = conflictRepository.save(entity);
        notifyDetectorOfActiveConflict(saved);
        log.warn("Created new conflict {} [{}-{}] for flight {}", saved.getId(), saved.getConflictType(),
                saved.getSeverity(), saved.getPrimaryFlightId());
        runAfterCommit(() -> publishConflictAlert(saved, postVm));
        return conflictMapper.toVm(saved);
    }

    @Override
    @Transactional
    public ConflictVm acknowledgeConflict(String id, String acknowledgedBy) {
        Conflict conflict = conflictRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.CONFLICT_NOT_FOUND, "id", id));

        if (conflict.getStatus() == ConflictStatus.DETECTED || conflict.getStatus() == ConflictStatus.NOTIFIED) {
            conflict.setStatus(ConflictStatus.ACKNOWLEDGED);
            log.info("Conflict {} acknowledged by {}", id, acknowledgedBy != null ? acknowledgedBy : "operator");
        }
        Conflict saved = conflictRepository.save(conflict);
        return conflictMapper.toVm(saved);
    }

    @Override
    @Transactional
    public ConflictVm resolveConflict(String id, ConflictResolvePostVm resolveVm, String resolvedBy) {
        Conflict conflict = conflictRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.CONFLICT_NOT_FOUND, "id", id));

        if (conflict.getStatus() == ConflictStatus.RESOLVED) {
            throw new BadRequestException(MessageCode.CONFLICT_ALREADY_RESOLVED, "id", id);
        }

        ResolutionStrategy parsedStrategy = ResolutionStrategy.fromValue(resolveVm.strategy());
        if (parsedStrategy == null) {
            throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                    "Unsupported conflict resolution strategy: " + resolveVm.strategy());
        }

        boolean wasAcasResolving = conflict.getStatus() == ConflictStatus.RESOLVING
                || (conflict.getResolutionActions() != null
                        && "ACAS_COORDINATED_VERTICAL".equals(conflict.getResolutionActions().get("mode")));
        Map<String, Object> prevActions = conflict.getResolutionActions() != null
                ? new LinkedHashMap<>(conflict.getResolutionActions())
                : Map.of();

        Map<String, Object> actionsCopy = resolveVm.actions() != null
                ? new LinkedHashMap<>(resolveVm.actions())
                : Map.of();

        conflictMapper.markResolved(
                conflict,
                parsedStrategy,
                actionsCopy,
                resolvedBy != null && !resolvedBy.isBlank() ? resolvedBy : "operator",
                ZonedDateTime.now());

        Conflict saved = conflictRepository.save(conflict);
        log.info("Conflict {} successfully marked as resolved by {} with strategy {}", id, conflict.getResolvedBy(),
                conflict.getResolutionStrategy());

        ResolutionStrategy strategy = saved.getResolutionStrategy() != null ? saved.getResolutionStrategy() : parsedStrategy;
        String primaryFlightId = saved.getPrimaryFlightId();
        String secondaryFlightId = saved.getSecondaryFlightId();
        String resolvedByActor = saved.getResolvedBy() != null ? saved.getResolvedBy() : "operator";
        int tcpaSec = saved.getTimeToConflictSec() != null && saved.getTimeToConflictSec() > 0
                ? saved.getTimeToConflictSec()
                : 35;
        int clearanceSec = computeClearanceDelaySeconds(strategy, actionsCopy, tcpaSec);

        if (conflictDetectionService != null
                && strategy != ResolutionStrategy.AUTO_CLEARED
                && secondaryFlightId != null
                && !secondaryFlightId.isBlank()) {
            conflictDetectionService.registerResolutionGraceWindow(
                    primaryFlightId,
                    secondaryFlightId,
                    Math.max(45L, clearanceSec + 30L));
        }

        boolean appliedByForesight = actionsCopy != null
                && "foresight_4d".equalsIgnoreCase(String.valueOf(actionsCopy.get("appliedBy")).trim());

        Runnable afterCommitActions = () -> {
            if (!appliedByForesight) {
                Object targetObj = actionsCopy.get("targetFlightId");
                String dispatchFlightId = targetObj != null && !String.valueOf(targetObj).isBlank()
                        ? String.valueOf(targetObj).trim()
                        : (saved.getGiveWayFlightId() != null && !saved.getGiveWayFlightId().isBlank()
                                ? saved.getGiveWayFlightId().trim()
                                : primaryFlightId);
                String partnerFlightId = (secondaryFlightId != null && secondaryFlightId.equals(dispatchFlightId))
                        ? primaryFlightId
                        : secondaryFlightId;
                DispatchedCommandContext dispatched = dispatchResolutionCommand(
                        saved.getId(), dispatchFlightId, strategy, actionsCopy);
                if (dispatched != null && shouldScheduleAutoResume(strategy)) {
                    scheduleAutoResume(
                            saved.getId(),
                            dispatchFlightId,
                            partnerFlightId,
                            dispatched.droneId(),
                            strategy,
                            dispatched.arrivalHubId(),
                            clearanceSec,
                            AUTO_RESUME_MAX_DEFERRALS);
                }
                if (wasAcasResolving) {
                    scheduleSecondaryAcasPartnerResume(
                            saved.getId(), dispatchFlightId, partnerFlightId, prevActions, clearanceSec);
                }
            } else if (wasAcasResolving) {
                Object actingObj = actionsCopy.get("actingFlightId");
                String rawActingFlightId = actingObj != null ? String.valueOf(actingObj).trim() : "";
                String actingFlightId = !rawActingFlightId.isEmpty() ? rawActingFlightId : primaryFlightId;
                String partnerFlightId = (secondaryFlightId != null && secondaryFlightId.equals(actingFlightId))
                        ? primaryFlightId
                        : secondaryFlightId;
                scheduleSecondaryAcasPartnerResume(
                        saved.getId(), actingFlightId, partnerFlightId, prevActions, clearanceSec);
            }
            String resolutionNotes = "Conflict resolved by " + resolvedByActor;
            autoResolveLinkedAlerts(saved.getId(), resolutionNotes);
            autoResolveLinkedEmergencyIncidents(saved.getId(), resolutionNotes);
        };
        runAfterCommit(afterCommitActions);

        return conflictMapper.toVm(saved);
    }

    @Override
    @Transactional
    public int resolveConformanceConflictsByFlight(String flightId, String reason) {
        if (flightId == null || flightId.isBlank()) {
            return 0;
        }
        List<Conflict> active = conflictRepository.findByPrimaryFlightIdAndStatusIn(flightId.trim(), ACTIVE_STATUSES)
                .stream()
                .filter(c -> c.getSecondaryFlightId() == null)
                .filter(c -> c.getConflictType() == ConflictType.GEOFENCE_VIOLATION
                        || c.getConflictType() == ConflictType.EQUIPMENT_FAILURE)
                .toList();
        if (active.isEmpty()) {
            return 0;
        }
        ZonedDateTime now = ZonedDateTime.now();
        for (Conflict conflict : active) {
            conflictMapper.markResolved(conflict, ResolutionStrategy.AUTO_CLEARED, conflict.getResolutionActions(),
                    "SYSTEM_AUTO", now);
        }
        List<Conflict> savedConflicts = conflictRepository.saveAll(active);
        List<String> resolvedIds = new ArrayList<>();
        for (Conflict saved : (savedConflicts != null ? savedConflicts : active)) {
            if (saved.getId() != null) {
                resolvedIds.add(saved.getId());
            }
        }
        String effectiveReason = (reason != null && !reason.isBlank())
                ? reason.trim()
                : "Flight returned to 4D corridor conformance";
        runAfterCommit(() -> {
            for (String resolvedId : resolvedIds) {
                autoResolveLinkedAlerts(resolvedId, effectiveReason);
            }
        });
        log.info("Auto-resolved {} conformance conflict(s) for flight '{}'", active.size(), flightId);
        return active.size();
    }

    @Override
    public ConflictResolutionAdviceVm getResolutionAdvice(String conflictId) {
        Conflict conflict = conflictRepository.findById(conflictId)
                .orElseThrow(() -> new NotFoundException(MessageCode.CONFLICT_NOT_FOUND, "id", conflictId));

        boolean vi = LocaleUtils.isVietnamese();
        FlightBriefVm primaryFlight = null;
        FlightBriefVm secondaryFlight = null;
        TelemetryBriefVm primaryTel = null;
        TelemetryBriefVm secondaryTel = null;
        if (restClient != null && serviceUrlConfig != null) {
            SecurityContext sc = SecurityContextHolder.getContext();
            LocaleContext lc = LocaleContextHolder.getLocaleContext();
            String pId = conflict.getPrimaryFlightId();
            String sId = conflict.getSecondaryFlightId();
            try (ExecutorService ex = Executors.newVirtualThreadPerTaskExecutor()) {
                Future<FlightBriefVm> pf = submitWithContext(ex, sc, lc, () -> fetchFlightBrief(pId));
                Future<FlightBriefVm> sf = sId != null ? submitWithContext(ex, sc, lc, () -> fetchFlightBrief(sId)) : null;
                Future<TelemetryBriefVm> pt = submitWithContext(ex, sc, lc, () -> fetchLatestTelemetry(pId));
                Future<TelemetryBriefVm> st = sId != null ? submitWithContext(ex, sc, lc, () -> fetchLatestTelemetry(sId)) : null;
                primaryFlight = awaitOrNull(pf, "primary flight brief");
                secondaryFlight = sf != null ? awaitOrNull(sf, "secondary flight brief") : null;
                primaryTel = awaitOrNull(pt, "primary telemetry");
                secondaryTel = st != null ? awaitOrNull(st, "secondary telemetry") : null;
            }
        }

        boolean isAirspaceOrGeofence = conflict.getConflictType() == ConflictType.AIRSPACE_BREACH
                || conflict.getConflictType() == ConflictType.GEOFENCE_VIOLATION
                || conflict.getSecondaryFlightId() == null;

        SeraRightOfWayEvaluator.Decision sera = null;
        String encounterGeometryVal = conflict.getEncounterGeometry() != null
                ? conflict.getEncounterGeometry().getValue()
                : (isAirspaceOrGeofence ? EncounterGeometry.AIRSPACE_OR_SINGLE.getValue() : null);
        String giveWayFlightId = conflict.getGiveWayFlightId();
        String rightOfWayRule = conflict.getRightOfWayRule();

        if (!isAirspaceOrGeofence) {
            FlightBriefVm pBrief = primaryFlight != null
                    ? primaryFlight
                    : new FlightBriefVm(conflict.getPrimaryFlightId(), conflict.getPrimaryFlightId(), null, conflict.getHubId());
            FlightBriefVm sBrief = secondaryFlight != null
                    ? secondaryFlight
                    : new FlightBriefVm(conflict.getSecondaryFlightId(), conflict.getSecondaryFlightId(), null, conflict.getHubId());
            sera = SeraRightOfWayEvaluator.evaluate(
                    SeraRightOfWayEvaluator.participant(pBrief, primaryTel, false),
                    SeraRightOfWayEvaluator.participant(sBrief, secondaryTel, false));
            if (sera.encounterGeometry() != EncounterGeometry.UNKNOWN) {
                encounterGeometryVal = sera.encounterGeometry().getValue();
                giveWayFlightId = sera.giveWayFlightId();
                rightOfWayRule = sera.rightOfWayRule();
            } else if (giveWayFlightId == null) {
                giveWayFlightId = conflict.getPrimaryFlightId();
                rightOfWayRule = sera.rightOfWayRule();
            }
        } else {
            encounterGeometryVal = EncounterGeometry.AIRSPACE_OR_SINGLE.getValue();
            giveWayFlightId = conflict.getPrimaryFlightId();
            rightOfWayRule = rightOfWayRule != null ? rightOfWayRule : "AIRSPACE_COMPLIANCE";
        }

        boolean secondaryYields = !isAirspaceOrGeofence
                && conflict.getSecondaryFlightId() != null
                && conflict.getSecondaryFlightId().equals(giveWayFlightId);
        FlightBriefVm actingFlight = secondaryYields ? secondaryFlight : primaryFlight;
        TelemetryBriefVm actingTel = secondaryYields ? secondaryTel : primaryTel;
        TelemetryBriefVm partnerTel = secondaryYields ? primaryTel : secondaryTel;
        String actingFlightId = giveWayFlightId != null ? giveWayFlightId : conflict.getPrimaryFlightId();

        double currentAlt = (actingTel != null && actingTel.effectiveAltitudeM() != null && actingTel.effectiveAltitudeM() > 5.0)
                ? actingTel.effectiveAltitudeM()
                : (conflict.getAltitude() != null ? conflict.getAltitude() : 60.0);
        double recommendedAlt = chooseSafeVerticalTarget(currentAlt, partnerTel);
        double altDelta = Math.round((recommendedAlt - currentAlt) * 10.0) / 10.0;
        int vertDelaySec = Math.max(8, (int) Math.round(Math.abs(altDelta) / 4.0));

        double baseLat = (actingTel != null && actingTel.latitude() != null)
                ? actingTel.latitude()
                : (conflict.getLocationLat() != null ? conflict.getLocationLat() : 10.7769);
        double baseLon = (actingTel != null && actingTel.longitude() != null)
                ? actingTel.longitude()
                : (conflict.getLocationLon() != null ? conflict.getLocationLon() : 106.7009);
        double headingDeg = (actingTel != null && actingTel.heading() != null)
                ? actingTel.heading()
                : extractRouteHeadingDeg(actingFlight, 90.0);
        double speedMps = (actingTel != null && actingTel.speed() != null && actingTel.speed() >= 5.0)
                ? actingTel.speed()
                : 15.0;

        int tcpa = (conflict.getTimeToConflictSec() != null && conflict.getTimeToConflictSec() > 0)
                ? conflict.getTimeToConflictSec()
                : 45;
        int holdDurationSec = Math.max(45, Math.min(120, tcpa + 35));
        double holdGainM = Math.round(Math.min(400.0, Math.max(160.0, speedMps * 12.0)));

        EncounterGeometry effectiveGeom = sera != null
                ? sera.encounterGeometry()
                : conflict.getEncounterGeometry();
        LateralBypassPlan bypass = computeOptimalLateralBypass(
                conflict, baseLat, baseLon, currentAlt, headingDeg, speedMps, partnerTel,
                isAirspaceOrGeofence, effectiveGeom);

        String dirKey = bypass.rightTurn() ? "right" : "left";
        String offsetStr = String.format(Locale.US, "%.0f", bypass.offsetMeters());
        String headingStr = String.format(Locale.US, "%.0f", headingDeg);

        List<ResolutionAdviceOptionVm> options = new ArrayList<>();
        if (isAirspaceOrGeofence) {
            String bypassText = String.format(Locale.US,
                    "Lateral bypass %.0fm %s perpendicular to track (%.0f°) to clear restricted boundary.",
                    bypass.offsetMeters(), dirKey, headingDeg);
            Map<String, Object> airBypassActions = new LinkedHashMap<>();
            airBypassActions.put("latitude", bypass.lat());
            airBypassActions.put("longitude", bypass.lon());
            airBypassActions.put("altitude", currentAlt);
            airBypassActions.put("offsetMeters", bypass.offsetMeters());
            airBypassActions.put("targetFlightId", actingFlightId);
            options.add(new ResolutionAdviceOptionVm(
                    "reroute",
                    1,
                    "GOTO",
                    airBypassActions,
                    bypass.expectedGainM(),
                    bypass.delaySeconds(),
                    bypassText,
                    new LocalizedMessageVm(
                            "CONFLICT_OPT_AIRSPACE_BYPASS",
                            Map.of("offsetM", offsetStr, "direction", dirKey, "headingDeg", headingStr),
                            bypassText)));
            String holdText = String.format(Locale.US,
                    "Hold position in hover for %ds while ATC issues updated corridor clearance.",
                    holdDurationSec);
            options.add(new ResolutionAdviceOptionVm(
                    "hold",
                    2,
                    "HOVER",
                    Map.of("durationSeconds", holdDurationSec, "targetFlightId", actingFlightId),
                    holdGainM,
                    holdDurationSec,
                    holdText,
                    new LocalizedMessageVm(
                            "CONFLICT_OPT_AIRSPACE_HOLD",
                            Map.of("durationSec", holdDurationSec),
                            holdText)));
            String rtlText = "Abort active segment and return directly to departure hub (RTL).";
            options.add(new ResolutionAdviceOptionVm(
                    "return_to_base",
                    3,
                    "RTL",
                    Map.of("reason", "AIRSPACE_CONFLICT_RTL", "targetFlightId", actingFlightId),
                    500.0,
                    Math.max(90, holdDurationSec + 30),
                    rtlText,
                    new LocalizedMessageVm("CONFLICT_OPT_AIRSPACE_RTL", rtlText)));
        } else {
            String curAltStr = String.format(Locale.US, "%.0f", currentAlt);
            String targetAltStr = String.format(Locale.US, "%.0f", recommendedAlt);
            String deltaStr = String.format(Locale.US, "%.0f", Math.abs(altDelta));
            String altText = String.format(Locale.US,
                    "Adjust cruise altitude from %.0fm to %.0fm for %.0fm vertical separation (>30m buffer) with zero route detour.",
                    currentAlt, recommendedAlt, Math.abs(altDelta));
            Map<String, Object> altActions = new LinkedHashMap<>();
            altActions.put("targetAltitude", recommendedAlt);
            altActions.put("targetAltitudeM", recommendedAlt);
            altActions.put("deltaM", altDelta);
            altActions.put("targetFlightId", actingFlightId);
            options.add(new ResolutionAdviceOptionVm(
                    "altitude_change",
                    1,
                    "SET_ALTITUDE",
                    altActions,
                    Math.abs(altDelta),
                    vertDelaySec,
                    altText,
                    new LocalizedMessageVm(
                            "CONFLICT_OPT_ALTITUDE_CHANGE",
                            Map.of("currentAltM", curAltStr, "targetAltM", targetAltStr, "deltaM", deltaStr),
                            altText)));
            String holdGainStr = String.format(Locale.US, "%.0f", holdGainM);
            String holdText = String.format(Locale.US,
                    "Hold give-way flight in hover for %ds until conflicting traffic clears CPA (~%.0fm separation).",
                    holdDurationSec, holdGainM);
            options.add(new ResolutionAdviceOptionVm(
                    "hold",
                    2,
                    "HOVER",
                    Map.of("durationSeconds", holdDurationSec, "targetFlightId", actingFlightId),
                    holdGainM,
                    holdDurationSec,
                    holdText,
                    new LocalizedMessageVm(
                            "CONFLICT_OPT_TRAFFIC_HOLD",
                            Map.of("durationSec", holdDurationSec, "gainM", holdGainStr),
                            holdText)));
            String bypassGainStr = String.format(Locale.US, "%.0f", bypass.expectedGainM());
            String bypassText = String.format(Locale.US,
                    "Apply %.0fm %s perpendicular offset along track %.0f° for ~%.0fm horizontal clearance%s.",
                    bypass.offsetMeters(), dirKey, headingDeg, bypass.expectedGainM(),
                    bypass.airspaceSafe() ? "" : " (verify airspace zone)");
            Map<String, Object> bypassActions = new LinkedHashMap<>();
            bypassActions.put("latitude", bypass.lat());
            bypassActions.put("longitude", bypass.lon());
            bypassActions.put("altitude", currentAlt);
            bypassActions.put("offsetMeters", bypass.offsetMeters());
            bypassActions.put("targetFlightId", actingFlightId);
            if (sera != null && sera.bothMustAlterRight() && bypass.rightTurn()) {
                bypassActions.put("bothAlterRight", true);
            }
            options.add(new ResolutionAdviceOptionVm(
                    "reroute",
                    3,
                    "GOTO",
                    bypassActions,
                    bypass.expectedGainM(),
                    bypass.delaySeconds(),
                    bypassText,
                    new LocalizedMessageVm(
                            bypass.airspaceSafe() ? "CONFLICT_OPT_TRAFFIC_BYPASS" : "CONFLICT_OPT_TRAFFIC_BYPASS_CAUTION",
                            Map.of(
                                    "offsetM", offsetStr,
                                    "direction", dirKey,
                                    "headingDeg", headingStr,
                                    "gainM", bypassGainStr),
                            bypassText)));
        }

        LocalizedMessageVm defaultSummaryMsg = buildGeometrySummary(conflict, currentAlt, headingDeg, speedMps, tcpa);
        LlmAdviceEnrichment aiEnrichment = refineConflictAdviceWithLlm(conflict, options, defaultSummaryMsg, vi);
        List<ResolutionAdviceOptionVm> finalOptions = aiEnrichment != null ? aiEnrichment.options() : options;
        String finalSummary = aiEnrichment != null ? aiEnrichment.summary() : defaultSummaryMsg.defaultMessage();
        LocalizedMessageVm finalSummaryMessage = aiEnrichment != null ? aiEnrichment.summaryMessage() : defaultSummaryMsg;
        String source = aiEnrichment != null ? "ai" : "deterministic";

        return new ConflictResolutionAdviceVm(
                conflict.getId(),
                conflict.getPrimaryFlightId(),
                conflict.getSecondaryFlightId(),
                conflict.getConflictType() != null ? conflict.getConflictType().getValue() : null,
                conflict.getSeverity() != null ? conflict.getSeverity().getValue() : null,
                finalOptions,
                ZonedDateTime.now(),
                source,
                finalSummary,
                finalSummaryMessage,
                encounterGeometryVal,
                giveWayFlightId,
                rightOfWayRule);
    }

    private FlightBriefVm fetchFlightBrief(String flightId) {
        if (restClient == null || serviceUrlConfig == null || flightId == null || flightId.isBlank()) {
            return null;
        }
        try {
            String url = serviceUrlConfig.getFlightUrl() + "/api/v1/flights/" + flightId;
            return restClient.get().uri(url).retrieve().body(FlightBriefVm.class);
        } catch (Exception ex) {
            log.warn("Could not fetch flight {} for conflict advice: {}", flightId, ex.getMessage());
            return null;
        }
    }

    private TelemetryBriefVm fetchLatestTelemetry(String flightId) {
        if (restClient == null || serviceUrlConfig == null || flightId == null || flightId.isBlank()) {
            return null;
        }
        try {
            String url = serviceUrlConfig.getTelemetryUrl() + "/api/v1/telemetry/flight/" + flightId + "/latest";
            return restClient.get().uri(url).retrieve().body(TelemetryBriefVm.class);
        } catch (Exception ex) {
            log.debug("Could not fetch latest telemetry for flight {}: {}", flightId, ex.getMessage());
            return null;
        }
    }

    private Boolean checkPathOrPointAirspaceSafe(
            double startLat, double startLon, double endLat, double endLon, double alt) {
        if (restClient == null || serviceUrlConfig == null) {
            return null;
        }
        try {
            String pathUrl = serviceUrlConfig.getAirspaceUrl() + "/api/v1/airspace/check-path";
            Map<String, Object> pathPayload = Map.of(
                    "points", List.of(
                            new AirspaceCheckPostVm(startLat, startLon, alt),
                            new AirspaceCheckPostVm(endLat, endLon, alt)),
                    "spacingM", 100.0);
            AirspaceCheckResponseVm pathRes = restClient.post()
                    .uri(pathUrl)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(pathPayload)
                    .retrieve()
                    .body(AirspaceCheckResponseVm.class);
            if (pathRes != null) {
                return pathRes.safe();
            }
        } catch (Exception ex) {
            log.debug("Could not verify bypass path via check-path, falling back to endpoint check: {}", ex.getMessage());
        }
        return checkPointAirspaceSafe(endLat, endLon, alt);
    }

    private Boolean checkPointAirspaceSafe(double lat, double lon, double alt) {
        if (restClient == null || serviceUrlConfig == null) {
            return null;
        }
        try {
            String url = serviceUrlConfig.getAirspaceUrl() + "/api/v1/airspace/check";
            AirspaceCheckResponseVm res = restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new AirspaceCheckPostVm(lat, lon, alt))
                    .retrieve()
                    .body(AirspaceCheckResponseVm.class);
            return res != null ? res.safe() : null;
        } catch (Exception ex) {
            log.debug("Could not verify airspace safety for bypass candidate: {}", ex.getMessage());
            return null;
        }
    }

    private double chooseSafeVerticalTarget(double currentAlt, TelemetryBriefVm secondaryTel) {
        double upAlt = Math.min(140.0, Math.round(currentAlt + 45.0));
        double downAlt = Math.max(30.0, Math.round(currentAlt - 45.0));
        boolean preferUp = currentAlt <= 75.0;

        Double secondaryEffAlt = secondaryTel != null ? secondaryTel.effectiveAltitudeM() : null;
        if (secondaryEffAlt != null) {
            double secAlt = secondaryEffAlt;
            double upSep = Math.abs(upAlt - secAlt);
            double downSep = Math.abs(downAlt - secAlt);
            boolean upMovesEnough = (upAlt - currentAlt) >= 35.0;
            boolean downMovesEnough = (currentAlt - downAlt) >= 35.0;
            if (upMovesEnough && (!downMovesEnough || upSep > downSep)) {
                return upAlt;
            }
            if (downMovesEnough) {
                return downAlt;
            }
        }
        return preferUp ? upAlt : downAlt;
    }

    private LateralBypassPlan computeOptimalLateralBypass(
            Conflict conflict,
            double baseLat,
            double baseLon,
            double currentAlt,
            double headingDeg,
            double speedMps,
            TelemetryBriefVm secondaryTel,
            boolean isAirspaceOrGeofence,
            EncounterGeometry encounterGeometry) {
        double forwardM = Math.max(250.0, Math.min(600.0, speedMps * 25.0));
        double offsetM = isAirspaceOrGeofence ? 350.0 : 300.0;
        double interceptTimeSec = Math.hypot(forwardM, offsetM) / Math.max(1.0, speedMps);
        GeoPoint ahead = moveAlongBearing(baseLat, baseLon, headingDeg, forwardM);
        GeoPoint rightPt = moveAlongBearing(ahead.lat(), ahead.lon(), (headingDeg + 90.0) % 360.0, offsetM);
        GeoPoint leftPt = moveAlongBearing(ahead.lat(), ahead.lon(), (headingDeg + 270.0) % 360.0, offsetM);

        Boolean rightSafe = null;
        Boolean leftSafe = null;
        if (restClient != null && serviceUrlConfig != null) {
            SecurityContext sc = SecurityContextHolder.getContext();
            LocaleContext lc = LocaleContextHolder.getLocaleContext();
            try (ExecutorService ex = Executors.newVirtualThreadPerTaskExecutor()) {
                Future<Boolean> rf = submitWithContext(ex, sc, lc,
                        () -> checkPathOrPointAirspaceSafe(baseLat, baseLon, rightPt.lat(), rightPt.lon(), currentAlt));
                Future<Boolean> lf = submitWithContext(ex, sc, lc,
                        () -> checkPathOrPointAirspaceSafe(baseLat, baseLon, leftPt.lat(), leftPt.lon(), currentAlt));
                rightSafe = awaitOrNull(rf, "right bypass airspace check");
                leftSafe = awaitOrNull(lf, "left bypass airspace check");
                // When escaping an active airspace breach, start lies inside the restricted zone;
                // fall back to destination endpoint safety so the exit direction outside the zone is preferred.
                if (isAirspaceOrGeofence && Boolean.FALSE.equals(rightSafe) && Boolean.FALSE.equals(leftSafe)) {
                    Future<Boolean> rEnd = submitWithContext(ex, sc, lc,
                            () -> checkPointAirspaceSafe(rightPt.lat(), rightPt.lon(), currentAlt));
                    Future<Boolean> lEnd = submitWithContext(ex, sc, lc,
                            () -> checkPointAirspaceSafe(leftPt.lat(), leftPt.lon(), currentAlt));
                    rightSafe = awaitOrNull(rEnd, "right bypass endpoint check");
                    leftSafe = awaitOrNull(lEnd, "left bypass endpoint check");
                }
            }
        }

        double rightClearance = scoreCandidateClearance(rightPt, conflict, secondaryTel, interceptTimeSec);
        double leftClearance = scoreCandidateClearance(leftPt, conflict, secondaryTel, interceptTimeSec);

        double rightScore = rightClearance + (Boolean.TRUE.equals(rightSafe) ? 10_000.0 : (Boolean.FALSE.equals(rightSafe) ? -10_000.0 : 0.0));
        double leftScore = leftClearance + (Boolean.TRUE.equals(leftSafe) ? 10_000.0 : (Boolean.FALSE.equals(leftSafe) ? -10_000.0 : 0.0));

        boolean preferSeraRight = !isAirspaceOrGeofence
                && (encounterGeometry == EncounterGeometry.HEAD_ON || encounterGeometry == EncounterGeometry.OVERTAKING)
                && !Boolean.FALSE.equals(rightSafe)
                && rightClearance >= 150.0;
        boolean chooseRight = preferSeraRight || rightScore >= leftScore;
        GeoPoint chosen = chooseRight ? rightPt : leftPt;
        boolean chosenAirspaceSafe = chooseRight ? !Boolean.FALSE.equals(rightSafe) : !Boolean.FALSE.equals(leftSafe);
        double chosenClearance = chooseRight ? rightClearance : leftClearance;

        double roundedLat = Math.round(chosen.lat() * 1e6) / 1e6;
        double roundedLon = Math.round(chosen.lon() * 1e6) / 1e6;
        double extraDistM = Math.hypot(forwardM, offsetM) - forwardM;
        int delaySec = Math.max(12, (int) Math.round(extraDistM / Math.max(5.0, speedMps)));
        double gainM = Math.round(Math.max(offsetM, Math.min(900.0, chosenClearance)));

        return new LateralBypassPlan(roundedLat, roundedLon, offsetM, gainM, delaySec, chooseRight, chosenAirspaceSafe);
    }

    private double scoreCandidateClearance(
            GeoPoint candidate, Conflict conflict, TelemetryBriefVm secondaryTel, double interceptTimeSec) {
        if (secondaryTel != null && secondaryTel.latitude() != null && secondaryTel.longitude() != null) {
            double dNow = haversineMeters(candidate.lat(), candidate.lon(), secondaryTel.latitude(), secondaryTel.longitude());
            double secSpeed = secondaryTel.speed() != null && secondaryTel.speed() > 1.0 ? secondaryTel.speed() : 15.0;
            double secHeading = secondaryTel.heading() != null ? secondaryTel.heading() : 0.0;
            double lookaheadSec = Math.max(1.0, interceptTimeSec);
            GeoPoint secFuture = moveAlongBearing(
                    secondaryTel.latitude(), secondaryTel.longitude(), secHeading, secSpeed * lookaheadSec);
            double dFuture = haversineMeters(candidate.lat(), candidate.lon(), secFuture.lat(), secFuture.lon());
            return Math.min(dNow, dFuture);
        }
        if (conflict.getLocationLat() != null && conflict.getLocationLon() != null) {
            return haversineMeters(candidate.lat(), candidate.lon(), conflict.getLocationLat(), conflict.getLocationLon());
        }
        return 300.0;
    }

    private LlmAdviceEnrichment refineConflictAdviceWithLlm(
            Conflict conflict,
            List<ResolutionAdviceOptionVm> verifiedOptions,
            LocalizedMessageVm fallbackSummary,
            boolean vi) {
        if (llmReasoningClient == null || !llmReasoningClient.isEnabled()) {
            return null;
        }
        String system = "You are the ATC Conflict Advisor for DROPS-UTM Vietnam. "
                + "The candidate maneuvers have already been computed from live heading and airspace checks. "
                + "Return JSON with keys: summary and options (array of {rank, rationale}). "
                + "Do NOT invent new coordinates, altitudes, or delays."
                + (vi ? " Write concise aviation Vietnamese (Tiếng Việt)." : " Write concise English.");

        StringBuilder prompt = new StringBuilder();
        prompt.append(String.format(Locale.US,
                "Conflict %s, severity=%s, summary=%s.%nVerified options:%n",
                conflict.getConflictType() != null ? conflict.getConflictType().getValue() : "conflict",
                conflict.getSeverity() != null ? conflict.getSeverity().getValue() : "high",
                fallbackSummary.defaultMessage()));
        for (ResolutionAdviceOptionVm opt : verifiedOptions) {
            prompt.append(String.format(Locale.US, "rank=%d strategy=%s gain=%.0fm delay=%ds rationale=%s%n",
                    opt.rank(), opt.strategy(), opt.expectedSeparationGainM(), opt.estimatedDelaySeconds(), opt.rationale()));
        }

        LlmConflictOverlay overlay = llmReasoningClient.generateStructuredJson(
                system, prompt.toString(), LlmConflictOverlay.class, 700).orElse(null);
        if (overlay == null) {
            return null;
        }

        Map<Integer, String> rationaleByRank = new LinkedHashMap<>();
        if (overlay.options() != null) {
            for (LlmConflictOptionText item : overlay.options()) {
                if (item != null && item.rationale() != null && !item.rationale().isBlank()) {
                    rationaleByRank.put(item.rank(), item.rationale().trim());
                }
            }
        }
        List<ResolutionAdviceOptionVm> refined = verifiedOptions.stream()
                .map(opt -> {
                    String llmRationale = rationaleByRank.get(opt.rank());
                    if (llmRationale != null) {
                        return new ResolutionAdviceOptionVm(
                                opt.strategy(),
                                opt.rank(),
                                opt.commandType(),
                                opt.recommendedActions(),
                                opt.expectedSeparationGainM(),
                                opt.estimatedDelaySeconds(),
                                llmRationale,
                                null);
                    }
                    return opt;
                })
                .toList();
        boolean hasLlmSummary = overlay.summary() != null && !overlay.summary().isBlank();
        String summary = hasLlmSummary ? overlay.summary().trim() : fallbackSummary.defaultMessage();
        LocalizedMessageVm summaryMessage = hasLlmSummary ? null : fallbackSummary;
        return new LlmAdviceEnrichment(summary, summaryMessage, refined);
    }

    private LocalizedMessageVm buildGeometrySummary(
            Conflict conflict,
            double currentAlt,
            double headingDeg,
            double speedMps,
            int tcpa) {
        double sepM = conflict.getSeparationDistance() != null ? conflict.getSeparationDistance() : 100.0;
        String sepStr = String.format(Locale.US, "%.0f", sepM);
        String altStr = String.format(Locale.US, "%.0f", currentAlt);
        String headingStr = String.format(Locale.US, "%.0f", headingDeg);
        String speedStr = String.format(Locale.US, "%.0f", speedMps);
        String text = String.format(Locale.US,
                "Separation %.0fm at %.0fm alt · Track %.0f° · Speed %.0fm/s · CPA ~%ds.",
                sepM, currentAlt, headingDeg, speedMps, tcpa);
        return new LocalizedMessageVm(
                "CONFLICT_GEOMETRY_SUMMARY",
                Map.of(
                        "sepM", sepStr,
                        "currentAltM", altStr,
                        "headingDeg", headingStr,
                        "speedMps", speedStr,
                        "tcpaSec", tcpa),
                text);
    }

    private double extractRouteHeadingDeg(FlightBriefVm flight, double fallbackHeadingDeg) {
        if (flight == null || flight.plannedRoute() == null || flight.plannedRoute().coordinates() == null) {
            return fallbackHeadingDeg;
        }
        List<List<Double>> coords = flight.plannedRoute().coordinates();
        if (coords.size() < 2) {
            return fallbackHeadingDeg;
        }
        List<Double> first = coords.get(0);
        if (first == null || first.size() < 2 || first.get(0) == null || first.get(1) == null) {
            return fallbackHeadingDeg;
        }
        double lon1 = first.get(0);
        double lat1 = first.get(1);
        for (int i = 1; i < coords.size(); i++) {
            List<Double> next = coords.get(i);
            if (next != null && next.size() >= 2 && next.get(0) != null && next.get(1) != null) {
                double lon2 = next.get(0);
                double lat2 = next.get(1);
                if (haversineMeters(lat1, lon1, lat2, lon2) > 15.0) {
                    return bearingDeg(lat1, lon1, lat2, lon2);
                }
            }
        }
        return fallbackHeadingDeg;
    }

    private static GeoPoint moveAlongBearing(double latDeg, double lonDeg, double bearingDegVal, double distanceM) {
        double angular = distanceM / EARTH_RADIUS_M;
        double brng = Math.toRadians(bearingDegVal);
        double lat1 = Math.toRadians(latDeg);
        double lon1 = Math.toRadians(lonDeg);
        double lat2 = Math.asin(Math.sin(lat1) * Math.cos(angular)
                + Math.cos(lat1) * Math.sin(angular) * Math.cos(brng));
        double lon2 = lon1 + Math.atan2(
                Math.sin(brng) * Math.sin(angular) * Math.cos(lat1),
                Math.cos(angular) - Math.sin(lat1) * Math.sin(lat2));
        return new GeoPoint(Math.toDegrees(lat2), ((Math.toDegrees(lon2) + 540.0) % 360.0) - 180.0);
    }

    private static double bearingDeg(double lat1, double lon1, double lat2, double lon2) {
        double phi1 = Math.toRadians(lat1);
        double phi2 = Math.toRadians(lat2);
        double dLon = Math.toRadians(lon2 - lon1);
        double y = Math.sin(dLon) * Math.cos(phi2);
        double x = Math.cos(phi1) * Math.sin(phi2)
                - Math.sin(phi1) * Math.cos(phi2) * Math.cos(dLon);
        return (Math.toDegrees(Math.atan2(y, x)) + 360.0) % 360.0;
    }

    private static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        double rLat1 = Math.toRadians(lat1);
        double rLat2 = Math.toRadians(lat2);
        double dLat = rLat2 - rLat1;
        double dLon = Math.toRadians(lon2 - lon1);
        double h = Math.sin(dLat / 2.0) * Math.sin(dLat / 2.0)
                + Math.cos(rLat1) * Math.cos(rLat2) * Math.sin(dLon / 2.0) * Math.sin(dLon / 2.0);
        return 2.0 * EARTH_RADIUS_M * Math.asin(Math.min(1.0, Math.sqrt(h)));
    }

    private record GeoPoint(double lat, double lon) {
    }

    private record LateralBypassPlan(
            double lat,
            double lon,
            double offsetMeters,
            double expectedGainM,
            int delaySeconds,
            boolean rightTurn,
            boolean airspaceSafe) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record LlmConflictOptionText(int rank, String rationale) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record LlmConflictOverlay(String summary, List<LlmConflictOptionText> options) {
    }

    private record LlmAdviceEnrichment(
            String summary,
            LocalizedMessageVm summaryMessage,
            List<ResolutionAdviceOptionVm> options) {
    }

    private record DispatchedCommandContext(String droneId, String arrivalHubId) {
    }

    private DispatchedCommandContext dispatchResolutionCommand(String conflictId, String flightId,
            ResolutionStrategy strategy, Map<String, Object> actions) {
        if (restClient == null || serviceUrlConfig == null || flightId == null || flightId.isBlank()
                || strategy == null) {
            return null;
        }
        String commandType = mapStrategyToCommandType(strategy);
        if (commandType == null) {
            return null;
        }
        try {
            String flightUrl = serviceUrlConfig.getFlightUrl() + "/api/v1/flights/" + flightId;
            FlightBriefVm flight = restClient.get().uri(flightUrl).retrieve().body(FlightBriefVm.class);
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
            String cmdUrl = serviceUrlConfig.getDroneUrl() + "/api/v1/drones/" + flight.droneId() + "/commands";
            restClient.post()
                    .uri(cmdUrl)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "commandType", commandType,
                            "flightId", flightId,
                            "priority", 1,
                            "parameters", paramsJson))
                    .retrieve()
                    .toBodilessEntity();
            log.info("Dispatched closed-loop C2 command {} to drone {} for resolved conflict {}",
                    commandType, flight.droneId(), conflictId);
            return new DispatchedCommandContext(flight.droneId().trim(), flight.arrivalHubId());
        } catch (Exception ex) {
            log.warn("Failed to dispatch C2 command {} for resolved conflict {}: {}",
                    commandType, conflictId, ex.getMessage());
            return null;
        }
    }

    private void scheduleSecondaryAcasPartnerResume(
            String conflictId,
            String primaryFlightId,
            String secondaryFlightId,
            Map<String, Object> prevActions,
            int clearanceSec) {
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
        FlightBriefVm partnerFlight = fetchFlightBrief(partnerFlightId);
        String resolvedDroneId = partnerDroneId != null
                ? partnerDroneId
                : (partnerFlight != null ? partnerFlight.droneId() : null);
        if (resolvedDroneId == null || resolvedDroneId.isBlank()) {
            return;
        }
        scheduleAutoResume(
                conflictId,
                partnerFlightId,
                primaryFlightId,
                resolvedDroneId.trim(),
                ResolutionStrategy.ALTITUDE_CHANGE,
                partnerFlight != null ? partnerFlight.arrivalHubId() : null,
                clearanceSec,
                AUTO_RESUME_MAX_DEFERRALS);
    }

    private int computeClearanceDelaySeconds(ResolutionStrategy strategy, Map<String, Object> actions, int tcpaSec) {
        if (strategy == null) {
            return 45;
        }
        return switch (strategy) {
            case HOVER, HOLD -> extractPositiveInt(actions, "durationSeconds", Math.max(45, Math.min(120, tcpaSec + 35)));
            case REROUTE -> 45;
            case ALTITUDE_CHANGE, DIVERT_ALTITUDE -> Math.max(35, Math.min(90, tcpaSec + 25));
            default -> 45;
        };
    }

    private static int extractPositiveInt(Map<String, Object> map, String key, int fallback) {
        if (map == null || map.isEmpty()) {
            return fallback;
        }
        Object raw = map.get(key);
        if (raw instanceof Number n && n.intValue() > 0) {
            return n.intValue();
        }
        if (raw instanceof String s) {
            try {
                int parsed = Integer.parseInt(s.trim());
                if (parsed > 0) {
                    return parsed;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return fallback;
    }

    private static boolean shouldScheduleAutoResume(ResolutionStrategy strategy) {
        if (strategy == null) {
            return false;
        }
        return switch (strategy) {
            case HOVER, HOLD, REROUTE, ALTITUDE_CHANGE, DIVERT_ALTITUDE -> true;
            default -> false;
        };
    }

    private void scheduleAutoResume(
            String conflictId,
            String flightId,
            String partnerFlightId,
            String droneId,
            ResolutionStrategy strategy,
            String expectedArrivalHubId,
            int delaySeconds,
            int remainingDeferrals) {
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

    void executeAutoResume(
            String conflictId,
            String flightId,
            String partnerFlightId,
            String droneId,
            ResolutionStrategy strategy,
            String expectedArrivalHubId,
            int delaySeconds,
            int remainingDeferrals) {
        try {
            FlightBriefVm flight = fetchFlightBrief(flightId);
            if (flight == null || flight.status() == null) {
                return;
            }
            String st = flight.status().trim().toLowerCase(Locale.ROOT);
            boolean canResumeFromActive = "active".equals(st)
                    && Objects.equals(flight.arrivalHubId(), expectedArrivalHubId);
            boolean canResumeFromTacticalReroute = "diverted".equals(st)
                    && strategy == ResolutionStrategy.REROUTE
                    && Objects.equals(flight.arrivalHubId(), expectedArrivalHubId);
            if (!canResumeFromActive && !canResumeFromTacticalReroute) {
                return;
            }
            if (partnerFlightId != null && !partnerFlightId.isBlank() && remainingDeferrals > 0
                    && !isLiveSeparationSafeForResume(flightId, partnerFlightId)) {
                log.info("Deferring Clear-of-Conflict RESUME for flight {} (conflict {}) by {}s: traffic still converging or inside buffer (retries remaining={})",
                        flightId, conflictId, AUTO_RESUME_DEFER_SECONDS, remainingDeferrals - 1);
                scheduleAutoResume(
                        conflictId, flightId, partnerFlightId, droneId, strategy,
                        expectedArrivalHubId, AUTO_RESUME_DEFER_SECONDS, remainingDeferrals - 1);
                return;
            }
            String cmdUrl = serviceUrlConfig.getDroneUrl() + "/api/v1/drones/" + droneId + "/commands";
            String paramsJson = String.format(Locale.US,
                    "{\"conflictId\":\"%s\",\"reason\":\"CLEAR_OF_CONFLICT\"}", conflictId);
            restClient.post()
                    .uri(cmdUrl)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "commandType", "RESUME",
                            "flightId", flightId,
                            "priority", 1,
                            "parameters", paramsJson))
                    .retrieve()
                    .toBodilessEntity();
            log.info("Auto-dispatched Clear-of-Conflict RESUME to drone {} (flight {}) after {}s clearance for conflict {}",
                    droneId, flightId, delaySeconds, conflictId);
        } catch (Exception ex) {
            log.debug("Could not auto-dispatch RESUME for conflict {}: {}", conflictId, ex.getMessage());
        }
    }

    private boolean isLiveSeparationSafeForResume(String flightId, String partnerFlightId) {
        TelemetryBriefVm selfTel = fetchLatestTelemetry(flightId);
        TelemetryBriefVm partnerTel = fetchLatestTelemetry(partnerFlightId);
        if (selfTel == null || partnerTel == null
                || selfTel.latitude() == null || selfTel.longitude() == null
                || partnerTel.latitude() == null || partnerTel.longitude() == null) {
            return true;
        }
        Double partnerAlt = partnerTel.effectiveAltitudeM();
        String partnerMode = partnerTel.flightMode() != null ? partnerTel.flightMode().trim().toUpperCase(Locale.ROOT) : "";
        if ((partnerAlt != null && partnerAlt <= 5.0)
                || "LANDED".equals(partnerMode)
                || "IDLE".equals(partnerMode)
                || "EMERGENCY_STOP".equals(partnerMode)) {
            return true;
        }
        double midLatRad = Math.toRadians(0.5 * (selfTel.latitude() + partnerTel.latitude()));
        double dx = Math.toRadians(partnerTel.longitude() - selfTel.longitude()) * EARTH_RADIUS_M * Math.cos(midLatRad);
        double dy = Math.toRadians(partnerTel.latitude() - selfTel.latitude()) * EARTH_RADIUS_M;
        double distHoriz = Math.hypot(dx, dy);
        if (distHoriz < RESUME_SAFE_HORIZ_BUFFER_M) {
            return false;
        }
        double speed1 = selfTel.speed() != null ? selfTel.speed() : 0.0;
        double speed2 = partnerTel.speed() != null ? partnerTel.speed() : 0.0;
        double heading1 = selfTel.heading() != null ? selfTel.heading() : 0.0;
        double heading2 = partnerTel.heading() != null ? partnerTel.heading() : 0.0;
        double dvx = speed2 * Math.sin(Math.toRadians(heading2)) - speed1 * Math.sin(Math.toRadians(heading1));
        double dvy = speed2 * Math.cos(Math.toRadians(heading2)) - speed1 * Math.cos(Math.toRadians(heading1));
        double vrelSq = dvx * dvx + dvy * dvy;
        if (vrelSq >= 1e-6) {
            double tcpa = -(dx * dvx + dy * dvy) / vrelSq;
            if (tcpa > 0.0 && tcpa <= RESUME_CONVERGENCE_LOOKAHEAD_SEC) {
                double dcpa = Math.hypot(dx + dvx * tcpa, dy + dvy * tcpa);
                if (dcpa < RESUME_CONVERGENCE_HORIZ_M) {
                    return false;
                }
            }
        }
        return true;
    }

    private void autoResolveLinkedEmergencyIncidents(String conflictId, String resolutionNotes) {
        if (restClient == null || serviceUrlConfig == null || conflictId == null || conflictId.isBlank()) {
            return;
        }
        String emergencyUrl = serviceUrlConfig.getEmergencyUrl();
        if (emergencyUrl == null || emergencyUrl.isBlank()) {
            return;
        }
        try {
            String url = emergencyUrl + "/api/v1/emergency/incidents/resolve-by-conflict/" + conflictId.trim();
            restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("resolutionNotes", resolutionNotes))
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ex) {
            log.debug("Could not auto-resolve emergency incidents for conflict {}: {}", conflictId, ex.getMessage());
        }
    }

    private void notifyDetectorOfActiveConflict(Conflict saved) {
        if (conflictDetectionService == null || saved == null) {
            return;
        }
        String primaryId = saved.getPrimaryFlightId();
        String secondaryId = saved.getSecondaryFlightId();
        boolean airspaceBreach = secondaryId == null && saved.getConflictType() == ConflictType.AIRSPACE_BREACH;
        runAfterCommit(() -> conflictDetectionService.trackActiveConflict(primaryId, secondaryId, airspaceBreach));
    }

    private static <T> Future<T> submitWithContext(
            ExecutorService executor, SecurityContext sc, LocaleContext lc, Callable<T> task) {
        return executor.submit(() -> {
            SecurityContextHolder.setContext(sc);
            LocaleContextHolder.setLocaleContext(lc);
            try {
                return task.call();
            } finally {
                SecurityContextHolder.clearContext();
                LocaleContextHolder.resetLocaleContext();
            }
        });
    }

    private <T> T awaitOrNull(Future<T> future, String label) {
        try {
            return future.get();
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            log.debug("Interrupted waiting for {}", label);
            return null;
        } catch (ExecutionException ee) {
            log.debug("Parallel {} failed: {}", label, ee.getCause() != null ? ee.getCause().getMessage() : ee.getMessage());
            return null;
        }
    }

    private void runAfterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    private String extractExplicitAlertType(ConflictPostVm postVm) {
        if (postVm == null || postVm.data() == null) {
            return null;
        }
        Object raw = postVm.data().get("alertType");
        if (raw instanceof String str && !str.isBlank()) {
            return str.trim();
        }
        return null;
    }

    private void publishConflictAlert(Conflict conflict, ConflictPostVm postVm) {
        if (restClient == null || serviceUrlConfig == null || conflict == null || conflict.getId() == null) {
            return;
        }
        try {
            String droneId = null;
            if (postVm != null && postVm.data() != null && postVm.data().get("droneId") instanceof String d
                    && !d.isBlank()) {
                droneId = d.trim();
            }
            if (droneId == null && conflict.getPrimaryFlightId() != null && !conflict.getPrimaryFlightId().isBlank()) {
                try {
                    String flightUrl = serviceUrlConfig.getFlightUrl() + "/api/v1/flights/" + conflict.getPrimaryFlightId();
                    FlightBriefVm flight = restClient.get().uri(flightUrl).retrieve().body(FlightBriefVm.class);
                    if (flight != null && flight.droneId() != null && !flight.droneId().isBlank()) {
                        droneId = flight.droneId().trim();
                    }
                } catch (Exception ex) {
                    log.debug("Could not resolve droneId for flight '{}': {}",
                            conflict.getPrimaryFlightId(), ex.getMessage());
                }
            }

            String alertType = extractExplicitAlertType(postVm);
            if (alertType == null) {
                alertType = mapConflictToAlertType(conflict.getConflictType(), conflict.getSeverity());
            }
            String alertSeverity = mapConflictToAlertSeverity(conflict.getSeverity());
            String message = (conflict.getDescription() != null && !conflict.getDescription().isBlank())
                    ? conflict.getDescription()
                    : String.format("Operational conflict [%s] detected for flight %s",
                            conflict.getConflictType() != null ? conflict.getConflictType().getValue() : "conflict",
                            conflict.getPrimaryFlightId());

            Map<String, Object> details = new LinkedHashMap<>();
            if (conflict.getConflictType() != null) {
                details.put("conflictType", conflict.getConflictType().getValue());
            }
            if (conflict.getLocationLat() != null) {
                details.put("latitude", conflict.getLocationLat());
            }
            if (conflict.getLocationLon() != null) {
                details.put("longitude", conflict.getLocationLon());
            }
            if (conflict.getAltitude() != null) {
                details.put("altitude", conflict.getAltitude());
            }
            if (conflict.getSeparationDistance() != null) {
                details.put("separationDistance", conflict.getSeparationDistance());
            }

            AlertTriggerPostVm payload = new AlertTriggerPostVm(
                    alertType,
                    alertSeverity,
                    conflict.getPrimaryFlightId(),
                    droneId,
                    conflict.getHubId(),
                    conflict.getId(),
                    null,
                    message,
                    details.isEmpty() ? null : details);

            String url = serviceUrlConfig.getAlertUrl() + "/api/v1/alerts";
            restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .toBodilessEntity();
            log.info("Published alert [type={}, severity={}] for conflict {} (flight {})",
                    alertType, alertSeverity, conflict.getId(), conflict.getPrimaryFlightId());
        } catch (Exception ex) {
            log.warn("Failed to publish alert for conflict {}: {}", conflict.getId(), ex.getMessage());
        }
    }

    private static String mapConflictToAlertType(ConflictType type, ConflictSeverity severity) {
        if (type == null) {
            return "CONFLICT";
        }
        return switch (type) {
            case EQUIPMENT_FAILURE -> (severity == ConflictSeverity.CRITICAL || severity == ConflictSeverity.EMERGENCY)
                    ? "C2_LINK_LOST_CONTINGENT"
                    : "C2_LINK_LOST";
            case GEOFENCE_VIOLATION -> "GEOFENCE_VIOLATION";
            case AIRSPACE_BREACH, RESTRICTED_ZONE -> "AIRSPACE_BREACH";
            case WEATHER -> "WEATHER_HAZARD";
            case TERRAIN_PROXIMITY -> "VERTICAL_ALTITUDE_BREACH";
            default -> "CONFLICT_PROXIMITY";
        };
    }

    private static String mapConflictToAlertSeverity(ConflictSeverity severity) {
        if (severity == null) {
            return "HIGH";
        }
        return switch (severity) {
            case EMERGENCY, CRITICAL -> "CRITICAL";
            case HIGH -> "HIGH";
            case WARNING, MEDIUM -> "MEDIUM";
            case LOW -> "LOW";
        };
    }

    private void autoResolveLinkedAlerts(String conflictId, String resolutionNotes) {
        if (restClient == null || serviceUrlConfig == null || conflictId == null || conflictId.isBlank()) {
            return;
        }
        try {
            String url = serviceUrlConfig.getAlertUrl() + "/api/v1/alerts/resolve-by-conflict/" + conflictId;
            restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("resolutionNotes", resolutionNotes))
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ex) {
            log.debug("Could not auto-resolve alerts for conflict {}: {}", conflictId, ex.getMessage());
        }
    }

    private String mapStrategyToCommandType(ResolutionStrategy strategy) {
        return switch (strategy) {
            case HOVER, HOLD -> "HOVER";
            case ALTITUDE_CHANGE, DIVERT_ALTITUDE -> "SET_ALTITUDE";
            case REROUTE -> "GOTO";
            case RETURN_TO_BASE -> "RTL";
            case SPEED_ADJUSTMENT, AUTO_CLEARED -> null;
        };
    }
}
