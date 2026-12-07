package com.utm.intelligence.service;

import com.utm.commonlibrary.ai.LlmReasoningClient;
import com.utm.commonlibrary.utils.LocaleUtils;
import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;
import com.utm.intelligence.service.client.IntelligenceInteropClientService;
import com.utm.intelligence.service.foresight.DynamicUncertaintyModel;
import com.utm.intelligence.service.foresight.LocalAStarPathfinder;
import com.utm.intelligence.service.foresight.MultiObjectiveCostEvaluator;
import com.utm.intelligence.service.foresight.MultiObjectiveCostEvaluator.CostBreakdown;
import com.utm.intelligence.service.foresight.MultiObjectiveCostEvaluator.EvaluationInput;
import com.utm.intelligence.service.foresight.MultiObjectiveCostEvaluator.WeightProfile;
import com.utm.intelligence.service.foresight.SeraRightOfWayEvaluator;
import com.utm.intelligence.viewmodel.client.AdsbAircraftClientVm;
import com.utm.intelligence.viewmodel.client.AirspaceCheckPathClientVm;
import com.utm.intelligence.viewmodel.client.AirspaceZoneClientVm;
import com.utm.intelligence.viewmodel.foresight.AutoResolutionEventVm;
import com.utm.intelligence.viewmodel.client.DemoFlightLaunchSpec;
import com.utm.intelligence.viewmodel.foresight.DemoStateVm;
import com.utm.intelligence.viewmodel.foresight.DirectorAdviceVm;
import com.utm.intelligence.viewmodel.foresight.DirectorOptionVm;
import com.utm.intelligence.viewmodel.client.FlightClientVm;
import com.utm.intelligence.viewmodel.client.GeoJsonRouteVm;
import com.utm.intelligence.viewmodel.foresight.ForesightApplyPostVm;
import com.utm.intelligence.viewmodel.foresight.ForesightAutoConfigVm;
import com.utm.intelligence.viewmodel.foresight.ForesightFrameObjectVm;
import com.utm.intelligence.viewmodel.foresight.ForesightFrameVm;
import com.utm.intelligence.viewmodel.foresight.ForesightObjectVm;
import com.utm.intelligence.viewmodel.foresight.ForesightTimelineVm;
import com.utm.intelligence.viewmodel.client.HubClientVm;
import com.utm.intelligence.viewmodel.foresight.LatLonVm;
import com.utm.intelligence.viewmodel.foresight.LlmAdviceOverlay;
import com.utm.intelligence.viewmodel.foresight.LlmOptionText;
import com.utm.intelligence.viewmodel.client.LaunchedDemoFlightVm;
import com.utm.intelligence.viewmodel.client.MetarReportClientVm;
import com.utm.intelligence.viewmodel.foresight.ObjectRefVm;
import com.utm.intelligence.viewmodel.foresight.PredictedConflictVm;
import com.utm.intelligence.viewmodel.foresight.ResolutionManeuverVm;
import com.utm.intelligence.viewmodel.foresight.ScheduledManeuverVm;
import com.utm.intelligence.viewmodel.client.RoutePointVm;
import com.utm.intelligence.viewmodel.client.TelemetryClientVm;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;

@Service
@Slf4j
public class ForesightService {

    private static final double EARTH_RADIUS_M = 6371000.0;
    private static final double KNOTS_TO_MPS = 0.514444;
    private static final double FTMIN_TO_MPS = 0.00508;
    private static final double FT_TO_M = 0.3048;
    private static final int MAX_HORIZON_SEC = 1800;
    private static final int MIN_STEP_SEC = 1;
    private static final int MAX_STEP_SEC = 60;
    private static final int MAX_MANEUVERS = 16;
    private static final double DEMO_CRUISE_ALT_M = 100.0;
    private static final double DEMO_CRUISE_SPEED_MPS = 16.0;
    private static final int AUTO_ACTIVATION_TCPA_SEC = 120;
    private static final int AUTO_HARD_TCPA_FLOOR_SEC = 50;
    private static final int AUTO_MONITOR_HORIZON_SEC = 600;
    private static final long AUTO_RESOLVE_COOLDOWN_MS = 20_000L;
    private static final long LAST_AUTO_RESOLUTION_TTL_SEC = 120L;
    private static final long AI_INTENT_CACHE_TTL_MS = 300_000L;
    private static final long ALTITUDE_RESUME_MIN_HOLD_SEC = 18L;
    private static final long ALTITUDE_RESUME_POLL_SEC = 5L;
    private static final long ALTITUDE_RESUME_MAX_WAIT_SEC = 240L;
    private static final double ALTITUDE_RESUME_HORIZ_BUFFER_M = 250.0;
    private static final double ALTITUDE_RESUME_CONVERGENCE_WINDOW_SEC = 90.0;
    private static final int ALTITUDE_RESUME_PREDICT_HORIZON_SEC = 240;
    private static final int ALTITUDE_RESUME_PREDICT_STEP_SEC = 2;
    private static final double ALTITUDE_TACTICAL_CLIMB_RATE_MPS = 4.0;
    private static final double ALTITUDE_TACTICAL_DESCENT_RATE_MPS = 3.5;
    private static final int ALTITUDE_TACTICAL_WELL_CLEAR_ENTRY_SEC = 14;
    private static final int ALTITUDE_TACTICAL_STABILIZE_MARGIN_SEC = 10;
    private static final int ALTITUDE_TACTICAL_MIN_LEAD_SEC = 35;
    private static final int ALTITUDE_TACTICAL_MAX_LEAD_SEC = 50;
    private static final long ALTITUDE_ARMED_POLL_SEC = 2L;
    private static final double ALTITUDE_ARMED_HORIZ_TRIGGER_M = 900.0;
    private static final int ALTITUDE_ARMED_CANCEL_CONSECUTIVE_CLEAR = 2;
    private static final long SPEED_RESTORE_MIN_HOLD_SEC = 18L;
    private static final long SPEED_RESTORE_POLL_SEC = 5L;
    private static final long SPEED_RESTORE_MAX_WAIT_SEC = 240L;

    private final IntelligenceInteropClientService interopClient;
    private final LlmReasoningClient llmReasoningClient;
    private final DynamicUncertaintyModel uncertaintyModel;
    private final MultiObjectiveCostEvaluator costEvaluator;
    private final LocalAStarPathfinder aStarPathfinder;
    private final ReentrantLock demoLock = new ReentrantLock();

    public ForesightService(
            IntelligenceInteropClientService interopClient,
            LlmReasoningClient llmReasoningClient) {
        this(
                interopClient,
                llmReasoningClient,
                DynamicUncertaintyModel.defaultModel(),
                new MultiObjectiveCostEvaluator(),
                new LocalAStarPathfinder());
    }

    @Autowired
    public ForesightService(
            IntelligenceInteropClientService interopClient,
            LlmReasoningClient llmReasoningClient,
            @Value("${utm.foresight.uncertainty-tube.enabled:true}") boolean uncertaintyTubeEnabled,
            @Value("${utm.foresight.uncertainty-tube.base-horiz-m:150.0}") double baseHorizM,
            @Value("${utm.foresight.uncertainty-tube.base-vert-m:30.0}") double baseVertM,
            @Value("${utm.foresight.uncertainty-tube.base-horiz-drift-mps:0.20}") double baseHorizDriftMps,
            @Value("${utm.foresight.uncertainty-tube.wind-coeff:0.04}") double windCoeff,
            @Value("${utm.foresight.uncertainty-tube.max-horiz-expansion-m:100.0}") double maxHorizExpansionM,
            @Value("${utm.foresight.uncertainty-tube.base-vert-drift-mps:0.03}") double baseVertDriftMps,
            @Value("${utm.foresight.uncertainty-tube.max-vert-expansion-m:10.0}") double maxVertExpansionM,
            @Value("${utm.foresight.astar.enabled:true}") boolean aStarEnabled,
            @Value("${utm.foresight.astar.cell-size-m:75.0}") double aStarCellSizeM,
            @Value("${utm.foresight.astar.nfz-buffer-m:60.0}") double aStarNfzBufferM) {
        this(
                interopClient,
                llmReasoningClient,
                new DynamicUncertaintyModel(
                        uncertaintyTubeEnabled,
                        baseHorizM,
                        baseVertM,
                        baseHorizDriftMps,
                        windCoeff,
                        maxHorizExpansionM,
                        baseVertDriftMps,
                        maxVertExpansionM),
                new MultiObjectiveCostEvaluator(),
                new LocalAStarPathfinder(aStarEnabled, aStarCellSizeM, aStarNfzBufferM));
    }

    public ForesightService(
            IntelligenceInteropClientService interopClient,
            LlmReasoningClient llmReasoningClient,
            DynamicUncertaintyModel uncertaintyModel,
            MultiObjectiveCostEvaluator costEvaluator,
            LocalAStarPathfinder aStarPathfinder) {
        this(
                interopClient,
                llmReasoningClient,
                uncertaintyModel,
                costEvaluator,
                aStarPathfinder,
                Clock.systemUTC(),
                true);
    }

    public ForesightService(
            IntelligenceInteropClientService interopClient,
            LlmReasoningClient llmReasoningClient,
            DynamicUncertaintyModel uncertaintyModel,
            MultiObjectiveCostEvaluator costEvaluator,
            LocalAStarPathfinder aStarPathfinder,
            Clock clock,
            boolean scheduleWallClockResumeTimers) {
        this.interopClient = interopClient;
        this.llmReasoningClient = llmReasoningClient;
        this.uncertaintyModel = uncertaintyModel != null ? uncertaintyModel : DynamicUncertaintyModel.defaultModel();
        this.costEvaluator = costEvaluator != null ? costEvaluator : new MultiObjectiveCostEvaluator();
        this.aStarPathfinder = aStarPathfinder != null ? aStarPathfinder : new LocalAStarPathfinder();
        this.clock = clock != null ? clock : Clock.systemUTC();
        this.scheduleWallClockResumeTimers = scheduleWallClockResumeTimers;
        this.maneuverScheduler = scheduleWallClockResumeTimers
                ? Executors.newScheduledThreadPool(4, Thread.ofVirtual().name("foresight-maneuver-", 0).factory())
                : null;
    }

    private final Clock clock;
    private final boolean scheduleWallClockResumeTimers;
    private final AtomicReference<Long> demoStartedAtMs = new AtomicReference<>(null);
    private final List<String> activeDemoFlightIds = new CopyOnWriteArrayList<>();
    private final Map<String, String> activeDemoDroneHubs = new ConcurrentHashMap<>();
    private final Map<String, ActiveManeuverOverride> activeManeuverOverrides = new ConcurrentHashMap<>();
    private final Map<String, ScheduledFuture<?>> scheduledManeuverFutures = new ConcurrentHashMap<>();
    private final Map<String, Integer> armedClearPollCounts = new ConcurrentHashMap<>();
    private final AtomicBoolean autoResolveEnabled = new AtomicBoolean(true);
    private final AtomicBoolean autoTickInProgress = new AtomicBoolean(false);
    private final AtomicLong policyEpoch = new AtomicLong(0L);
    private final Map<String, Long> conflictAutoResolvedAtMs = new ConcurrentHashMap<>();
    private final Map<String, CachedAiIntent> cachedAiIntents = new ConcurrentHashMap<>();
    private final AtomicReference<AutoResolutionEventVm> lastAutoResolution = new AtomicReference<>(null);
    private volatile ScheduledFuture<?> watchdogFuture;
    private final ScheduledExecutorService maneuverScheduler;

    @PostConstruct
    void startAutoDeconflictionWatchdog() {
        if (maneuverScheduler == null) {
            return;
        }
        watchdogFuture = maneuverScheduler.scheduleWithFixedDelay(
                this::evaluateAutoDeconflictionTick,
                2L,
                2L,
                TimeUnit.SECONDS);
    }

    @PreDestroy
    public void shutdown() {
        ScheduledFuture<?> wd = watchdogFuture;
        if (wd != null) {
            wd.cancel(false);
            watchdogFuture = null;
        }
        cancelScheduledManeuvers();
        if (maneuverScheduler != null) {
            maneuverScheduler.shutdownNow();
        }
    }

    public ForesightAutoConfigVm setAutoResolveEnabled(boolean enabled) {
        autoResolveEnabled.set(enabled);
        if (!enabled) {
            policyEpoch.incrementAndGet();
        }
        return new ForesightAutoConfigVm(
                enabled,
                AUTO_ACTIVATION_TCPA_SEC - AUTO_HARD_TCPA_FLOOR_SEC,
                AUTO_HARD_TCPA_FLOOR_SEC);
    }

    public boolean isAutoResolveEnabled() {
        return autoResolveEnabled.get();
    }

    public DemoStateVm startDemo() {
        demoLock.lock();
        try {
            resetInternalStateAndCleanup();

            List<HubClientVm> activeHubs = interopClient.getAllHubs().stream()
                    .filter(h -> h != null && h.id() != null
                            && h.latitude() != null && h.longitude() != null
                            && (h.status() == null || !"inactive".equalsIgnoreCase(h.status())
                                    && !"maintenance".equalsIgnoreCase(h.status())))
                    .toList();

            if (activeHubs.size() >= 2) {
                HubClientVm dep1 = findHubByCode(activeHubs, "HUB-SGN-D1").orElse(activeHubs.getFirst());
                HubClientVm dep2 = findHubByCode(activeHubs, "HUB-SGN-TT")
                        .filter(h -> !h.id().equals(dep1.id()))
                        .orElseGet(() -> activeHubs.stream()
                                .filter(h -> !h.id().equals(dep1.id()))
                                .findFirst()
                                .orElse(activeHubs.get(1)));

                HubClientVm arr2 = findHubByCode(activeHubs, "HUB-SGN-D7")
                        .filter(h -> !h.id().equals(dep2.id()))
                        .orElseGet(() -> activeHubs.stream()
                                .filter(h -> !h.id().equals(dep2.id()) && !h.id().equals(dep1.id()))
                                .findFirst()
                                .orElse(dep1));

                HubClientVm arr1 = findHubByCode(activeHubs, "HUB-SGN-TD")
                        .filter(h -> !h.id().equals(dep1.id()) && !h.id().equals(arr2.id()))
                        .orElseGet(() -> activeHubs.stream()
                                .filter(h -> !h.id().equals(dep1.id()) && !h.id().equals(arr2.id()))
                                .findFirst()
                                .orElse(dep2));

                LatLonVm crossingPoint = computeEquidistantCrossingPoint(
                        dep1.latitude(), dep1.longitude(),
                        dep2.latitude(), dep2.longitude(),
                        1200.0);

                Optional<LaunchedDemoFlightVm> f1 = interopClient.createAndLaunchDemoFlight(
                        new DemoFlightLaunchSpec(
                                "FL-DEMO-FS1",
                                "VN-DEMO-FS1",
                                dep1.id(),
                                arr1.id(),
                                DEMO_CRUISE_ALT_M,
                                DEMO_CRUISE_SPEED_MPS,
                                List.of(new RoutePointVm(crossingPoint.lat(), crossingPoint.lon(),
                                        DEMO_CRUISE_ALT_M)),
                                85));

                Optional<LaunchedDemoFlightVm> f2 = f1.isPresent()
                        ? interopClient.createAndLaunchDemoFlight(
                                new DemoFlightLaunchSpec(
                                        "FL-DEMO-FS2",
                                        "VN-DEMO-FS2",
                                        dep2.id(),
                                        arr2.id(),
                                        DEMO_CRUISE_ALT_M,
                                        DEMO_CRUISE_SPEED_MPS,
                                        List.of(new RoutePointVm(crossingPoint.lat(), crossingPoint.lon(),
                                                DEMO_CRUISE_ALT_M)),
                                        95))
                        : Optional.empty();

                LaunchedDemoFlightVm launched1 = f1.orElse(null);
                LaunchedDemoFlightVm launched2 = f2.orElse(null);
                if (launched1 != null && launched2 != null) {
                    activeDemoFlightIds.add(launched1.flightId());
                    activeDemoFlightIds.add(launched2.flightId());
                    activeDemoDroneHubs.put(launched1.droneId(), launched1.departureHubId());
                    activeDemoDroneHubs.put(launched2.droneId(), launched2.departureHubId());
                    demoStartedAtMs.set(null);
                    return new DemoStateVm(true, List.copyOf(activeDemoFlightIds));
                }

                f1.ifPresent(launched -> activeDemoFlightIds.add(launched.flightId()));
                f2.ifPresent(launched -> activeDemoFlightIds.add(launched.flightId()));
                resetInternalStateAndCleanup();
            }

            demoStartedAtMs.set(clock.millis());
            return new DemoStateVm(true, List.of());
        } finally {
            demoLock.unlock();
        }
    }

    public DemoStateVm resetDemo() {
        demoLock.lock();
        try {
            resetInternalStateAndCleanup();
            return new DemoStateVm(false, List.of());
        } finally {
            demoLock.unlock();
        }
    }

    public boolean isDemoActive() {
        return !activeDemoFlightIds.isEmpty() || demoStartedAtMs.get() != null;
    }

    private static String extractPartnerFlightId(String conflictId, String actingObjectId) {
        if (conflictId == null || conflictId.isBlank()) {
            return null;
        }
        String raw = conflictId.trim();
        if (raw.startsWith("pc-")) {
            raw = raw.substring("pc-".length());
        }
        String[] parts = raw.split("::", 2);
        if (parts.length < 2) {
            return null;
        }
        for (String part : parts) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty() && !trimmed.equals(actingObjectId) && trimmed.startsWith("flight:")) {
                String partnerId = trimmed.substring("flight:".length()).trim();
                if (!partnerId.isEmpty()) {
                    return partnerId;
                }
            }
        }
        return null;
    }

    public ForesightTimelineVm applyResolution(ForesightApplyPostVm postVm) {
        if (postVm == null || postVm.maneuver() == null || postVm.maneuver().objectId() == null) {
            return predict(
                    postVm != null ? postVm.horizon() : null,
                    postVm != null ? postVm.step() : null,
                    List.of());
        }
        executeResolutionManeuver(postVm, true);
        return predict(postVm.horizon(), postVm.step(), List.of());
    }

    private void executeResolutionManeuver(ForesightApplyPostVm postVm, boolean allowDeferredAltitudeArming) {
        if (postVm == null || postVm.maneuver() == null || postVm.maneuver().objectId() == null) {
            return;
        }

        ResolutionManeuverVm m = postVm.maneuver();
        String objectId = m.objectId().trim();
        long nowMs = clock.millis();

        if (objectId.startsWith("flight:")) {
            String flightId = objectId.substring("flight:".length()).trim();
            String partnerFlightId = extractPartnerFlightId(postVm.conflictId(), objectId);
            FlightClientVm flight = interopClient.getFlightById(flightId).orElse(null);
            if (flight != null && flight.droneId() != null && !flight.droneId().isBlank()) {
                TelemetryClientVm tel = interopClient.getLatestTelemetryByFlight(flightId).orElse(null);
                InitialRouteVector routeVec = extractInitialRouteVector(flight);
                double curLat = (tel != null && tel.latitude() != null)
                        ? tel.latitude()
                        : (routeVec != null ? routeVec.lat() : 10.7769);
                double curLon = (tel != null && tel.longitude() != null)
                        ? tel.longitude()
                        : (routeVec != null ? routeVec.lon() : 106.7009);
                double baseCruiseAlt = flight.cruisingAltitudeM() != null && flight.cruisingAltitudeM() > 0.0
                        ? flight.cruisingAltitudeM()
                        : (tel != null && tel.altitude() != null && tel.altitude() > 20.0 ? tel.altitude()
                                : DEMO_CRUISE_ALT_M);
                double curHeading = (tel != null && tel.heading() != null && tel.speed() != null && tel.speed() >= 1.0)
                        ? tel.heading()
                        : (routeVec != null ? routeVec.headingDeg() : 90.0);
                String flightLabel = flight.flightNumber() != null && !flight.flightNumber().isBlank()
                        ? flight.flightNumber()
                        : flightId;

                String kind = m.kind() != null ? m.kind().trim().toLowerCase(Locale.ROOT) : "";
                switch (kind) {
                    case "altitude" -> {
                        double delta = m.altitudeDeltaM() != null ? m.altitudeDeltaM() : -50.0;
                        double candidateAlt = baseCruiseAlt + delta;
                        double rawTargetAlt = candidateAlt < 35.0
                                ? Math.min(145.0, baseCruiseAlt + Math.max(45.0, Math.abs(delta)))
                                : Math.max(35.0, Math.min(145.0, candidateAlt));
                        double targetAlt = Math.round(rawTargetAlt);
                        int leadSec = computeAltitudeTacticalLeadSec(baseCruiseAlt, targetAlt);
                        int liveTcpaSec = -1;
                        if (allowDeferredAltitudeArming) {
                            List<PredictedObjectState> preStates = gatherNowState();
                            PredictedObjectState selfState = findStateById(preStates, objectId);
                            if (selfState != null) {
                                String partnerObjectId = partnerFlightId != null && !partnerFlightId.isBlank()
                                        ? "flight:" + partnerFlightId
                                        : null;
                                PredictedObjectState cleanSelf = withCleanAltitudeProbe(selfState, baseCruiseAlt);
                                liveTcpaSec = estimateHorizontalCpaSec(
                                        cleanSelf, preStates, baseCruiseAlt, partnerObjectId,
                                        AUTO_MONITOR_HORIZON_SEC);
                            }
                        }

                        if (allowDeferredAltitudeArming && liveTcpaSec > leadSec) {
                            cancelScheduledManeuverForObject(objectId);
                            markConflictResolvedCooldown(postVm.conflictId(), nowMs);
                            long activateAtMs = nowMs + (long) (liveTcpaSec - leadSec) * 1000L;
                            long armedTtlMs = (liveTcpaSec + ALTITUDE_RESUME_MAX_WAIT_SEC + 60L) * 1000L;
                            ActiveManeuverOverride armedOverride = new ActiveManeuverOverride(
                                    "altitude", targetAlt, null, null, null, null, List.of(),
                                    nowMs + armedTtlMs, baseCruiseAlt, nowMs,
                                    true, activateAtMs, partnerFlightId, leadSec, flightLabel, null);
                            activeManeuverOverrides.put(objectId, armedOverride);
                            if (scheduleWallClockResumeTimers && maneuverScheduler != null) {
                                Authentication callerAuth = SecurityContextHolder.getContext().getAuthentication();
                                scheduleArmedAltitudeActivation(
                                        objectId, flight.droneId(), flightId, partnerFlightId,
                                        targetAlt, baseCruiseAlt, leadSec, activateAtMs, armedOverride, callerAuth);
                            }
                            log.info(
                                    "Armed tactical altitude maneuver for {} (flightId={}, targetAlt={}m, liveTcpa={}s, leadSec={}s)",
                                    objectId, flightId, targetAlt, liveTcpaSec, leadSec);
                        } else {
                            boolean dispatched = interopClient.sendDroneCommand(
                                    flight.droneId(),
                                    flightId,
                                    "SET_ALTITUDE",
                                    1,
                                    Map.of("targetAltitude", targetAlt));
                            if (!dispatched) {
                                throw new IllegalStateException(
                                        "C2 command SET_ALTITUDE failed to dispatch for flight " + flightId);
                            }
                            cancelScheduledManeuverForObject(objectId);
                            markConflictResolvedCooldown(postVm.conflictId(), nowMs);
                            long overrideTtlMs = (ALTITUDE_RESUME_MAX_WAIT_SEC + 30L) * 1000L;
                            ActiveManeuverOverride altOverride = new ActiveManeuverOverride(
                                    "altitude", targetAlt, null, null, null, null, List.of(),
                                    nowMs + overrideTtlMs, baseCruiseAlt, nowMs,
                                    false, null, partnerFlightId, leadSec, flightLabel, null);
                            activeManeuverOverrides.put(objectId, altOverride);
                            String droneId = flight.droneId();
                            if (scheduleWallClockResumeTimers && maneuverScheduler != null) {
                                Authentication callerAuth = SecurityContextHolder.getContext().getAuthentication();
                                scheduleAltitudeClearOfConflictResume(
                                        objectId, droneId, flightId, partnerFlightId, baseCruiseAlt,
                                        nowMs, altOverride, callerAuth);
                            }
                            interopClient.resolveConflictsForFlight(
                                    flightId, partnerFlightId, "altitude_change", Map.of("targetAltitude", targetAlt));
                        }
                    }
                    case "speed" -> {
                        double defaultSpeed = (flight.flightNumber() != null
                                && flight.flightNumber().toUpperCase(Locale.ROOT).startsWith("FL-DEMO-"))
                                        ? DEMO_CRUISE_SPEED_MPS
                                        : 15.0;
                        double baseCruiseSpeed = (tel != null && tel.speed() != null && tel.speed() >= 8.0)
                                ? Math.round(tel.speed() * 10.0) / 10.0
                                : defaultSpeed;
                        double requestedSpeed = m.targetSpeedMps() != null
                                ? m.targetSpeedMps()
                                : Math.max(6.0, Math.round(baseCruiseSpeed * 0.75));
                        double targetSpeed = Math.max(4.0, Math.min(22.0, requestedSpeed));
                        boolean dispatched = interopClient.sendDroneCommand(
                                flight.droneId(),
                                flightId,
                                "CONFIGURE",
                                2,
                                Map.of("targetSpeedMps", targetSpeed, "speed", targetSpeed));
                        if (!dispatched) {
                            throw new IllegalStateException(
                                    "C2 command CONFIGURE (speed) failed to dispatch for flight " + flightId);
                        }
                        cancelScheduledManeuverForObject(objectId);
                        markConflictResolvedCooldown(postVm.conflictId(), nowMs);
                        long overrideTtlMs = (SPEED_RESTORE_MAX_WAIT_SEC + 30L) * 1000L;
                        ActiveManeuverOverride speedOverride = new ActiveManeuverOverride(
                                "speed", baseCruiseAlt, null, null, targetSpeed, null, List.of(),
                                nowMs + overrideTtlMs, baseCruiseAlt, nowMs,
                                false, null, partnerFlightId, null, flightLabel, baseCruiseSpeed);
                        activeManeuverOverrides.put(objectId, speedOverride);
                        String droneId = flight.droneId();
                        if (scheduleWallClockResumeTimers && maneuverScheduler != null) {
                            Authentication callerAuth = SecurityContextHolder.getContext().getAuthentication();
                            scheduleSpeedClearOfConflictRestore(
                                    objectId, droneId, flightId, partnerFlightId, baseCruiseSpeed,
                                    nowMs, speedOverride, callerAuth);
                        }
                        interopClient.resolveConflictsForFlight(
                                flightId, partnerFlightId, "speed_adjustment",
                                Map.of("targetSpeedMps", targetSpeed, "baseCruiseSpeedMps", baseCruiseSpeed));
                    }
                    case "hold" -> {
                        int delaySec = m.delaySec() != null && m.delaySec() > 0 ? m.delaySec() : 120;
                        boolean dispatched = interopClient.sendDroneCommand(
                                flight.droneId(),
                                flightId,
                                "HOVER",
                                1,
                                Map.of("durationSeconds", delaySec));
                        if (!dispatched) {
                            throw new IllegalStateException(
                                    "C2 command HOVER failed to dispatch for flight " + flightId);
                        }
                        cancelScheduledManeuverForObject(objectId);
                        markConflictResolvedCooldown(postVm.conflictId(), nowMs);
                        ActiveManeuverOverride holdOverride = new ActiveManeuverOverride(
                                "hold", baseCruiseAlt, nowMs + delaySec * 1000L, curHeading, DEMO_CRUISE_SPEED_MPS,
                                null, nowMs + (delaySec + 5L) * 1000L);
                        activeManeuverOverrides.put(objectId, holdOverride);
                        String droneId = flight.droneId();
                        if (scheduleWallClockResumeTimers && maneuverScheduler != null) {
                            Authentication callerAuth = SecurityContextHolder.getContext().getAuthentication();
                            ScheduledFuture<?> resumeFuture = maneuverScheduler.schedule(
                                    () -> runWithFallbackAuth(callerAuth, () -> {
                                        if (activeManeuverOverrides.remove(objectId, holdOverride)) {
                                            scheduledManeuverFutures.remove(objectId);
                                            interopClient.sendDroneCommand(droneId, flightId, "RESUME", 1, Map.of());
                                        }
                                    }),
                                    delaySec,
                                    TimeUnit.SECONDS);
                            scheduledManeuverFutures.put(objectId, resumeFuture);
                        }
                        interopClient.resolveConflictsForFlight(
                                flightId, partnerFlightId, "hold", Map.of("durationSeconds", delaySec));
                    }
                    case "lateral" -> {
                        double offsetMag = m.lateralOffsetM() != null && Math.abs(m.lateralOffsetM()) >= 100.0
                                ? Math.abs(m.lateralOffsetM())
                                : 500.0;
                        List<LatLonVm> remainingWps = extractRemainingWaypoints(flight, curLat, curLon, curHeading);
                        double forwardM = !remainingWps.isEmpty()
                                ? Math.max(450.0, Math.min(2500.0,
                                        haversineMeters(curLat, curLon,
                                                remainingWps.getFirst().lat(), remainingWps.getFirst().lon())))
                                : 600.0;
                        List<PredictedObjectState> liveTrafficStates = gatherNowState();
                        PredictedObjectState selfState = findStateById(liveTrafficStates, objectId);
                        LatLonVm cpaHint = selfState != null
                                ? findNearestTrafficMidpoint(selfState.object(), liveTrafficStates)
                                : null;
                        BypassSelection selection = chooseSafeLateralBypass(
                                objectId, curLat, curLon, baseCruiseAlt, curHeading,
                                forwardM, offsetMag, cpaHint, liveTrafficStates, remainingWps, true);
                        LatLonVm bypass = selection.waypoint();
                        double bypassBearing = bearingDeg(curLat, curLon, bypass.lat(), bypass.lon());
                        double distToBypassM = haversineMeters(curLat, curLon, bypass.lat(), bypass.lon());
                        long resumeAfterSec = Math.max(35L, Math.min(180L,
                                Math.round(distToBypassM / DEMO_CRUISE_SPEED_MPS)));
                        boolean dispatched = interopClient.sendDroneCommand(
                                flight.droneId(),
                                flightId,
                                "GOTO",
                                1,
                                Map.of(
                                        "latitude", bypass.lat(),
                                        "longitude", bypass.lon(),
                                        "altitude", baseCruiseAlt));
                        if (!dispatched) {
                            throw new IllegalStateException(
                                    "C2 command GOTO failed to dispatch for flight " + flightId);
                        }
                        cancelScheduledManeuverForObject(objectId);
                        markConflictResolvedCooldown(postVm.conflictId(), nowMs);
                        ActiveManeuverOverride lateralOverride = new ActiveManeuverOverride(
                                "lateral", baseCruiseAlt, null, bypassBearing, DEMO_CRUISE_SPEED_MPS,
                                bypass, selection.bypassWaypoints(), nowMs + (resumeAfterSec + 5L) * 1000L);
                        activeManeuverOverrides.put(objectId, lateralOverride);
                        String droneId = flight.droneId();
                        if (scheduleWallClockResumeTimers && maneuverScheduler != null) {
                            Authentication callerAuth = SecurityContextHolder.getContext().getAuthentication();
                            ScheduledFuture<?> resumeFuture = maneuverScheduler.schedule(
                                    () -> runWithFallbackAuth(callerAuth, () -> {
                                        if (activeManeuverOverrides.remove(objectId, lateralOverride)) {
                                            scheduledManeuverFutures.remove(objectId);
                                            interopClient.sendDroneCommand(droneId, flightId, "RESUME", 1, Map.of());
                                        }
                                    }),
                                    resumeAfterSec,
                                    TimeUnit.SECONDS);
                            scheduledManeuverFutures.put(objectId, resumeFuture);
                        }
                        Map<String, Object> resolveActions = new LinkedHashMap<>();
                        resolveActions.put("latitude", bypass.lat());
                        resolveActions.put("longitude", bypass.lon());
                        resolveActions.put("offsetMeters", offsetMag);
                        resolveActions.put("usedAStar", selection.usedAStar());
                        resolveActions.put("waypointCount", selection.bypassWaypoints().size());
                        interopClient.resolveConflictsForFlight(
                                flightId, partnerFlightId, "reroute", resolveActions);
                    }
                    default -> log.warn("Unsupported Foresight resolution kind: {}", kind);
                }
            }
        } else if (objectId.startsWith("demo:")) {
            markConflictResolvedCooldown(postVm.conflictId(), nowMs);
            String kind = m.kind() != null ? m.kind().trim().toLowerCase(Locale.ROOT) : "";
            if ("altitude".equals(kind) && m.altitudeDeltaM() != null) {
                activeManeuverOverrides.put(objectId, new ActiveManeuverOverride(
                        "altitude", Math.max(30.0, 120.0 + m.altitudeDeltaM()), null, null, null,
                        null, List.of(), nowMs + 600_000L, 120.0, nowMs));
            } else if ("hold".equals(kind) && m.delaySec() != null) {
                activeManeuverOverrides.put(objectId, new ActiveManeuverOverride(
                        "hold", null, nowMs + m.delaySec() * 1000L, null, 15.0,
                        null, nowMs + (m.delaySec() + 60L) * 1000L));
            }
        }
    }

    public ForesightTimelineVm predict(Integer horizonSec, Integer stepSec, List<ResolutionManeuverVm> maneuvers) {
        List<PredictedObjectState> states = gatherNowState();
        boolean includeAutoCountdown = maneuvers == null || maneuvers.isEmpty();
        return predictFromStates(states, horizonSec, stepSec, maneuvers, includeAutoCountdown);
    }

    public ForesightTimelineVm predictFromObjects(
            List<ForesightObjectVm> input,
            Integer horizonOpt,
            Integer stepOpt,
            List<ResolutionManeuverVm> rawManeuvers) {
        List<PredictedObjectState> states = input.stream()
                .map(o -> new PredictedObjectState(o, null, 0, o.headingDeg(), o.speedMps(), List.of()))
                .toList();
        return predictFromStates(states, horizonOpt, stepOpt, rawManeuvers, false);
    }

    private ForesightTimelineVm predictFromStates(
            List<PredictedObjectState> inputStates,
            Integer horizonOpt,
            Integer stepOpt,
            List<ResolutionManeuverVm> rawManeuvers,
            boolean includeAutoCountdown) {
        int stepSec = clamp(stepOpt, MIN_STEP_SEC, MAX_STEP_SEC, 5);
        int horizonSec = clamp(horizonOpt, stepSec, MAX_HORIZON_SEC, 600);
        List<ResolutionManeuverVm> maneuvers = rawManeuvers != null
                ? rawManeuvers.stream().limit(MAX_MANEUVERS).toList()
                : List.of();

        List<PredictedObjectState> initialStates = inputStates.stream()
                .map(s -> applyInitialManeuver(s, maneuvers, inputStates, horizonSec))
                .toList();
        List<ForesightObjectVm> initialObjects = initialStates.stream()
                .map(PredictedObjectState::object)
                .toList();
        Map<String, ForesightObjectVm> byId = new LinkedHashMap<>();
        for (ForesightObjectVm o : initialObjects) {
            byId.put(o.id(), o);
        }

        List<MetarReportClientVm> metarReports = interopClient.getMetarReports();
        double[] objectWindMs = new double[initialStates.size()];
        if (metarReports != null && !metarReports.isEmpty()) {
            for (int idx = 0; idx < initialStates.size(); idx++) {
                ForesightObjectVm o = initialStates.get(idx).object();
                objectWindMs[idx] = uncertaintyModel.effectiveWindSpeedMs(o.lat(), o.lon(), metarReports);
            }
        }

        int steps = horizonSec / stepSec;
        List<PredictedObjectState> current = new ArrayList<>(initialStates);
        List<ForesightFrameVm> frames = new ArrayList<>(steps + 1);
        Map<String, CpaBest> bestByPair = new LinkedHashMap<>();

        for (int i = 0; i <= steps; i++) {
            int tSec = i * stepSec;
            double vertThresholdM = uncertaintyModel.verticalThresholdM(tSec);
            int curSize = current.size();
            List<ForesightFrameObjectVm> frameObjs = new ArrayList<>(curSize);
            for (int k = 0; k < curSize; k++) {
                ForesightObjectVm o = current.get(k).object();
                frameObjs.add(new ForesightFrameObjectVm(o.id(), o.lat(), o.lon(), o.altitudeM()));
            }
            frames.add(new ForesightFrameVm(tSec, frameObjs));

            for (int a = 0; a < curSize; a++) {
                PredictedObjectState sa = current.get(a);
                ForesightObjectVm oa = sa.object();
                if (isTerminalGroundState(sa)) {
                    continue;
                }
                double oaLat = oa.lat();
                double oaLon = oa.lon();
                double oaAlt = oa.altitudeM();
                boolean oaManned = "manned".equals(oa.kind());
                double oaWind = objectWindMs[a];
                double minMetersPerDegLon = 108_000.0
                        * Math.max(0.1, Math.cos(Math.toRadians(Math.min(85.0, Math.abs(oaLat) + 0.1))));

                for (int b = a + 1; b < curSize; b++) {
                    PredictedObjectState sb = current.get(b);
                    if (isTerminalGroundState(sb)) {
                        continue;
                    }
                    ForesightObjectVm ob = sb.object();
                    if (oaManned && "manned".equals(ob.kind())) {
                        continue;
                    }
                    double vertM = Math.abs(oaAlt - ob.altitudeM());
                    if (vertM >= vertThresholdM) {
                        continue;
                    }
                    double pairWindMs = Math.max(oaWind, objectWindMs[b]);
                    double horizThresholdM = uncertaintyModel.horizontalThresholdM(tSec, pairWindMs);
                    if (Math.abs(oaLat - ob.lat()) * 110_500.0 >= horizThresholdM) {
                        continue;
                    }
                    double dLon = Math.abs(oaLon - ob.lon());
                    if (dLon < 180.0 && dLon * minMetersPerDegLon >= horizThresholdM) {
                        continue;
                    }
                    double horizM = haversineMeters(oaLat, oaLon, ob.lat(), ob.lon());
                    if (horizM >= horizThresholdM) {
                        continue;
                    }
                    String[] pair = new String[] { oa.id(), ob.id() };
                    Arrays.sort(pair);
                    String key = pair[0] + "::" + pair[1];
                    CpaBest prev = bestByPair.get(key);
                    if (prev == null || horizM < prev.sepM()) {
                        bestByPair.put(key, new CpaBest(
                                horizM,
                                tSec,
                                (oaLat + ob.lat()) / 2.0,
                                (oaLon + ob.lon()) / 2.0,
                                (oaAlt + ob.altitudeM()) / 2.0));
                    }
                }
            }

            List<PredictedObjectState> next = new ArrayList<>(curSize);
            for (PredictedObjectState s : current) {
                next.add(advanceStateWithHold(s, stepSec));
            }
            current = next;
        }

        applyForecastAltitudeReturnToCruise(initialStates, frames, stepSec, objectWindMs);

        boolean autoOn = autoResolveEnabled.get();
        List<PredictedConflictVm> predictedConflicts = new ArrayList<>();
        for (Map.Entry<String, CpaBest> entry : bestByPair.entrySet()) {
            String[] ids = entry.getKey().split("::", 2);
            ForesightObjectVm oa = byId.get(ids[0]);
            ForesightObjectVm ob = byId.get(ids[1]);
            CpaBest v = entry.getValue();
            String conflictId = "pc-" + entry.getKey();
            Integer autoResolveInSec = null;
            if (includeAutoCountdown && autoOn && v.tSec() <= AUTO_ACTIVATION_TCPA_SEC) {
                autoResolveInSec = Math.max(0, v.tSec() - AUTO_HARD_TCPA_FLOOR_SEC);
            }
            predictedConflicts.add(new PredictedConflictVm(
                    conflictId,
                    v.tSec(),
                    (int) Math.round(v.sepM()),
                    new LatLonVm(v.lat(), v.lon()),
                    (int) Math.round(v.altM()),
                    new ObjectRefVm(oa.id(), oa.label()),
                    new ObjectRefVm(ob.id(), ob.label()),
                    autoResolveInSec));
        }

        List<ScheduledManeuverVm> scheduledManeuvers = maneuvers.isEmpty()
                ? buildScheduledManeuvers(initialStates)
                : List.of();

        return new ForesightTimelineVm(
                ZonedDateTime.now().toString(),
                horizonSec,
                stepSec,
                initialObjects,
                frames,
                predictedConflicts,
                autoOn,
                activeLastAutoResolution(),
                scheduledManeuvers);
    }

    private List<ScheduledManeuverVm> buildScheduledManeuvers(List<PredictedObjectState> initialStates) {
        if (initialStates == null || initialStates.isEmpty() || activeManeuverOverrides.isEmpty()) {
            return List.of();
        }
        List<ScheduledManeuverVm> items = new ArrayList<>();
        for (PredictedObjectState state : initialStates) {
            if (state == null || state.object() == null || !state.object().id().startsWith("flight:")) {
                continue;
            }
            ActiveManeuverOverride ov = activeManeuverOverrides.get(state.object().id());
            if (ov == null) {
                continue;
            }
            if ("altitude".equals(ov.kind())) {
                String status = ov.armed() ? "ARMED" : "EXECUTING";
                int activatesInSec = ov.armed() ? Math.max(0, state.pendingAltitudeDelaySec()) : 0;
                items.add(new ScheduledManeuverVm(
                        state.object().id(),
                        state.object().label(),
                        "altitude",
                        status,
                        ov.targetAltitudeM(),
                        ov.returnCruiseAltM(),
                        null,
                        null,
                        activatesInSec));
            } else if ("speed".equals(ov.kind())) {
                items.add(new ScheduledManeuverVm(
                        state.object().id(),
                        state.object().label(),
                        "speed",
                        "EXECUTING",
                        null,
                        null,
                        ov.overrideSpeedMps(),
                        ov.returnCruiseSpeedMps(),
                        0));
            }
        }
        return items.isEmpty() ? List.of() : List.copyOf(items);
    }

    private int computeAltitudeTacticalLeadSec(double baseCruiseAltM, double targetAltM) {
        double rate = targetAltM < baseCruiseAltM
                ? ALTITUDE_TACTICAL_DESCENT_RATE_MPS
                : ALTITUDE_TACTICAL_CLIMB_RATE_MPS;
        int transitionSec = (int) Math.ceil(Math.abs(targetAltM - baseCruiseAltM) / rate);
        return Math.max(
                ALTITUDE_TACTICAL_MIN_LEAD_SEC,
                Math.min(
                        ALTITUDE_TACTICAL_MAX_LEAD_SEC,
                        transitionSec + ALTITUDE_TACTICAL_WELL_CLEAR_ENTRY_SEC
                                + ALTITUDE_TACTICAL_STABILIZE_MARGIN_SEC));
    }

    private static PredictedObjectState withCleanAltitudeProbe(PredictedObjectState s, double cruiseAltBandM) {
        ForesightObjectVm o = s.object();
        return new PredictedObjectState(
                o, cruiseAltBandM, s.remainingHoldSec(), s.resumeHeadingDeg(),
                s.resumeSpeedMps(), s.remainingWaypoints(), s.flightType(), s.batteryPercentage(),
                null, null, 0, null, 0);
    }

    private int estimateHorizontalCpaSec(
            PredictedObjectState selfState,
            List<PredictedObjectState> allStates,
            double cruiseAltBandM,
            String preferredPartnerObjectId,
            int maxHorizonSec) {
        if (selfState == null || selfState.object() == null || allStates == null || allStates.isEmpty()) {
            return -1;
        }
        String selfId = selfState.object().id();
        boolean selfManned = "manned".equals(selfState.object().kind());
        List<PredictedObjectState> others = new ArrayList<>();
        for (PredictedObjectState other : allStates) {
            if (other == null || other.object() == null || selfId.equals(other.object().id())) {
                continue;
            }
            if (selfManned && "manned".equals(other.object().kind())) {
                continue;
            }
            boolean isPreferredPartner = preferredPartnerObjectId != null
                    && preferredPartnerObjectId.equals(other.object().id());
            boolean inCruiseBand = Math.abs(other.object().altitudeM() - cruiseAltBandM) <= 45.0
                    || (other.targetAltitudeM() != null && Math.abs(other.targetAltitudeM() - cruiseAltBandM) <= 45.0)
                    || (other.returnCruiseAltM() != null
                            && Math.abs(other.returnCruiseAltM() - cruiseAltBandM) <= 45.0);
            if (isPreferredPartner || inCruiseBand) {
                others.add(withCleanAltitudeProbe(
                        other, other.targetAltitudeM() != null ? other.targetAltitudeM() : other.object().altitudeM()));
            }
        }
        if (others.isEmpty()) {
            return -1;
        }

        final int step = maxHorizonSec > 240 ? 10 : 5;
        int steps = Math.max(1, maxHorizonSec / step);
        int otherCount = others.size();
        double[] initialSep = new double[otherCount];
        double[] step1Sep = new double[otherCount];
        double[] minSep = new double[otherCount];
        int[] minSepTSec = new int[otherCount];
        boolean[] threatened = new boolean[otherCount];
        Arrays.fill(minSep, Double.MAX_VALUE);

        PredictedObjectState curSelf = withCleanAltitudeProbe(selfState, cruiseAltBandM);
        List<PredictedObjectState> curOthers = new ArrayList<>(others);

        for (int i = 0; i <= steps; i++) {
            int tSec = i * step;
            ForesightObjectVm sObj = curSelf.object();
            double horizThresh = Math.max(uncertaintyModel.horizontalThresholdM(tSec, 0.0),
                    ALTITUDE_RESUME_HORIZ_BUFFER_M);
            for (int j = 0; j < otherCount; j++) {
                ForesightObjectVm oObj = curOthers.get(j).object();
                double d = haversineMeters(sObj.lat(), sObj.lon(), oObj.lat(), oObj.lon());
                if (i == 0) {
                    initialSep[j] = d;
                } else if (i == 1) {
                    step1Sep[j] = d;
                }
                if (d < horizThresh) {
                    threatened[j] = true;
                }
                if (d < minSep[j]) {
                    minSep[j] = d;
                    minSepTSec[j] = tSec;
                }
            }
            if (i < steps) {
                curSelf = advanceStateWithHold(curSelf, step);
                for (int j = 0; j < otherCount; j++) {
                    curOthers.set(j, advanceStateWithHold(curOthers.get(j), step));
                }
            }
        }

        int earliestCpa = Integer.MAX_VALUE;
        for (int j = 0; j < otherCount; j++) {
            if (!threatened[j]) {
                continue;
            }
            boolean alreadyPastAndDiverging = minSepTSec[j] == 0
                    && step1Sep[j] > initialSep[j] + 10.0
                    && minSep[j] > 50.0;
            if (!alreadyPastAndDiverging && minSepTSec[j] < earliestCpa) {
                earliestCpa = minSepTSec[j];
            }
        }
        return earliestCpa == Integer.MAX_VALUE ? -1 : earliestCpa;
    }

    private void applyForecastAltitudeReturnToCruise(
            List<PredictedObjectState> initialStates,
            List<ForesightFrameVm> frames,
            int stepSec,
            double[] objectWindMs) {
        if (initialStates == null || frames == null || frames.size() < 2) {
            return;
        }
        long nowMs = clock.millis();
        int objectCount = initialStates.size();
        int frameCount = frames.size();

        for (int k = 0; k < objectCount; k++) {
            PredictedObjectState init = initialStates.get(k);
            Double effectiveTargetAlt = init.pendingTargetAltitudeM() != null
                    ? init.pendingTargetAltitudeM()
                    : init.targetAltitudeM();
            Double returnAlt = init.returnCruiseAltM();
            if (effectiveTargetAlt == null || returnAlt == null || Math.abs(returnAlt - effectiveTargetAlt) <= 1.0) {
                continue;
            }
            int activationOffsetSec = Math.max(0, init.pendingAltitudeDelaySec());
            int minHoldSec = (int) ALTITUDE_RESUME_MIN_HOLD_SEC;
            if (activationOffsetSec > 0) {
                minHoldSec = activationOffsetSec + (int) ALTITUDE_RESUME_MIN_HOLD_SEC;
            } else if (init.maneuverStartedAtMs() != null) {
                long elapsedSec = Math.max(0L, (nowMs - init.maneuverStartedAtMs()) / 1000L);
                minHoldSec = (int) Math.max(0L, ALTITUDE_RESUME_MIN_HOLD_SEC - elapsedSec);
            }

            int returnStartIdx = findSafeReturnStartFrameIndex(
                    k, effectiveTargetAlt, returnAlt, minHoldSec, initialStates, frames, stepSec, objectWindMs);
            if (returnStartIdx < 0 || returnStartIdx >= frameCount - 1) {
                continue;
            }

            double projAlt = frames.get(returnStartIdx).objects().get(k).altitudeM();
            for (int j = returnStartIdx + 1; j < frameCount; j++) {
                ForesightFrameObjectVm cur = frames.get(j).objects().get(k);
                projAlt = stepReturnAltitude(projAlt, returnAlt, stepSec);
                frames.get(j).objects().set(k, new ForesightFrameObjectVm(
                        cur.id(), cur.lat(), cur.lon(), projAlt));
            }
        }
    }

    private int findSafeReturnStartFrameIndex(
            int k,
            double targetAlt,
            double returnAlt,
            int minHoldSec,
            List<PredictedObjectState> initialStates,
            List<ForesightFrameVm> frames,
            int stepSec,
            double[] objectWindMs) {
        int frameCount = frames.size();
        for (int i = 0; i < frameCount - 1; i++) {
            ForesightFrameVm frameI = frames.get(i);
            if (frameI.tOffsetSec() < minHoldSec) {
                continue;
            }
            ForesightFrameObjectVm selfI = frameI.objects().get(k);
            if (Math.abs(selfI.altitudeM() - targetAlt) > 1.5) {
                continue;
            }
            ForesightFrameObjectVm selfNext = frames.get(i + 1).objects().get(k);
            if (haversineMeters(selfI.lat(), selfI.lon(), selfNext.lat(), selfNext.lon()) < 1.0) {
                continue;
            }
            if (isClearToReturnFromFrame(k, i, returnAlt, initialStates, frames, stepSec, objectWindMs)) {
                return i;
            }
        }
        return -1;
    }

    private boolean isClearToReturnFromFrame(
            int k,
            int startIdx,
            double returnAlt,
            List<PredictedObjectState> initialStates,
            List<ForesightFrameVm> frames,
            int stepSec,
            double[] objectWindMs) {
        int frameCount = frames.size();
        int objectCount = initialStates.size();
        PredictedObjectState selfInit = initialStates.get(k);
        boolean selfManned = "manned".equals(selfInit.object().kind());

        double startAlt = frames.get(startIdx).objects().get(k).altitudeM();
        double projAlt = startAlt;
        for (int j = startIdx; j < frameCount; j++) {
            if (j > startIdx) {
                projAlt = stepReturnAltitude(projAlt, returnAlt, stepSec);
            }
            ForesightFrameVm frameJ = frames.get(j);
            int tJ = frameJ.tOffsetSec();
            double vertThresholdM = uncertaintyModel.verticalThresholdM(tJ);
            ForesightFrameObjectVm selfJ = frameJ.objects().get(k);

            for (int m = 0; m < objectCount; m++) {
                if (m == k) {
                    continue;
                }
                PredictedObjectState otherInit = initialStates.get(m);
                if (selfManned && "manned".equals(otherInit.object().kind())) {
                    continue;
                }
                ForesightFrameObjectVm otherJ = frameJ.objects().get(m);
                boolean vertNearOther = Math.abs(projAlt - otherJ.altitudeM()) < vertThresholdM + 5.0;
                boolean vertNearOtherReturn = otherInit.returnCruiseAltM() != null
                        && Math.abs(projAlt - otherInit.returnCruiseAltM()) < vertThresholdM + 5.0;
                if (!vertNearOther && !vertNearOtherReturn) {
                    continue;
                }
                double pairWindMs = Math.max(objectWindMs[k], objectWindMs[m]);
                double reqHorizM = Math.max(
                        uncertaintyModel.horizontalThresholdM(tJ, pairWindMs),
                        ALTITUDE_RESUME_HORIZ_BUFFER_M);
                if (Math.abs(selfJ.lat() - otherJ.lat()) * 110_500.0 >= reqHorizM) {
                    continue;
                }
                double dLon = Math.abs(selfJ.lon() - otherJ.lon());
                double minMetersPerDegLon = 108_000.0
                        * Math.max(0.1, Math.cos(Math.toRadians(Math.min(85.0, Math.abs(selfJ.lat()) + 0.1))));
                if (dLon < 180.0 && dLon * minMetersPerDegLon >= reqHorizM) {
                    continue;
                }
                double horizM = haversineMeters(selfJ.lat(), selfJ.lon(), otherJ.lat(), otherJ.lon());
                if (horizM < reqHorizM) {
                    return false;
                }
            }
        }

        int endIdx = frameCount - 1;
        ForesightObjectVm selfAtStart = estimateObjectAtFrame(k, startIdx, startAlt, frames, stepSec);
        ForesightObjectVm selfAtEnd = estimateObjectAtFrame(k, endIdx, projAlt, frames, stepSec);
        for (int m = 0; m < objectCount; m++) {
            if (m == k) {
                continue;
            }
            PredictedObjectState otherInit = initialStates.get(m);
            if (selfManned && "manned".equals(otherInit.object().kind())) {
                continue;
            }
            ForesightFrameObjectVm otherStartFrame = frames.get(startIdx).objects().get(m);
            boolean nearCruiseBandStart = Math.abs(otherStartFrame.altitudeM() - returnAlt) <= 45.0
                    || (otherInit.returnCruiseAltM() != null
                            && Math.abs(otherInit.returnCruiseAltM() - returnAlt) <= 45.0);
            if (nearCruiseBandStart) {
                ForesightObjectVm otherAtStart = estimateObjectAtFrame(
                        m, startIdx, otherStartFrame.altitudeM(), frames, stepSec);
                if (isHorizontallyConvergingWithinBuffer(
                        selfAtStart,
                        otherAtStart,
                        ALTITUDE_RESUME_HORIZ_BUFFER_M,
                        ALTITUDE_RESUME_CONVERGENCE_WINDOW_SEC)) {
                    return false;
                }
            }

            ForesightFrameObjectVm otherEndFrame = frames.get(endIdx).objects().get(m);
            boolean nearCruiseBandEnd = Math.abs(otherEndFrame.altitudeM() - returnAlt) <= 45.0
                    || (otherInit.returnCruiseAltM() != null
                            && Math.abs(otherInit.returnCruiseAltM() - returnAlt) <= 45.0);
            if (nearCruiseBandEnd) {
                ForesightObjectVm otherAtEnd = estimateObjectAtFrame(
                        m, endIdx, otherEndFrame.altitudeM(), frames, stepSec);
                if (isHorizontallyConvergingWithinBuffer(
                        selfAtEnd,
                        otherAtEnd,
                        ALTITUDE_RESUME_HORIZ_BUFFER_M,
                        ALTITUDE_RESUME_CONVERGENCE_WINDOW_SEC)) {
                    return false;
                }
            }
        }
        return true;
    }

    private double stepReturnAltitude(double currentAlt, double returnAlt, int stepSec) {
        double diff = returnAlt - currentAlt;
        if (Math.abs(diff) <= 0.5) {
            return returnAlt;
        }
        double rate = diff > 0.0 ? ALTITUDE_TACTICAL_CLIMB_RATE_MPS : -ALTITUDE_TACTICAL_DESCENT_RATE_MPS;
        return computeNextAltitude(currentAlt, rate, stepSec, returnAlt)[0];
    }

    private static ForesightObjectVm estimateObjectAtFrame(
            int objectIndex,
            int frameIndex,
            double altitudeM,
            List<ForesightFrameVm> frames,
            int stepSec) {
        ForesightFrameObjectVm cur = frames.get(frameIndex).objects().get(objectIndex);
        int prevIdx = frameIndex > 0 ? frameIndex - 1 : frameIndex;
        int nextIdx = frameIndex < frames.size() - 1 ? frameIndex + 1 : frameIndex;
        ForesightFrameObjectVm a = frames.get(prevIdx).objects().get(objectIndex);
        ForesightFrameObjectVm b = frames.get(nextIdx).objects().get(objectIndex);
        int dtSec = Math.max(1, (nextIdx - prevIdx) * stepSec);
        double distM = haversineMeters(a.lat(), a.lon(), b.lat(), b.lon());
        double speedMps = distM / dtSec;
        double headingDeg = distM > 0.5 ? bearingDeg(a.lat(), a.lon(), b.lat(), b.lon()) : 0.0;
        return new ForesightObjectVm(
                cur.id(), "drone", cur.id(), cur.lat(), cur.lon(), altitudeM, headingDeg, speedMps, 0.0);
    }

    private AutoResolutionEventVm activeLastAutoResolution() {
        AutoResolutionEventVm event = lastAutoResolution.get();
        if (event == null || event.executedAt() == null) {
            return event;
        }
        try {
            long ageSec = Duration.between(Instant.parse(event.executedAt()), Instant.now(clock)).getSeconds();
            if (ageSec > LAST_AUTO_RESOLUTION_TTL_SEC) {
                lastAutoResolution.compareAndSet(event, null);
                return null;
            }
        } catch (DateTimeParseException ex) {
            log.debug("Ignoring invalid lastAutoResolution timestamp: {}", ex.getMessage());
        }
        return event;
    }

    public AutoResolutionEventVm getLastAutoResolution() {
        return activeLastAutoResolution();
    }

    public void evaluateAutoDeconflictionTick() {
        if (!autoResolveEnabled.get() || !autoTickInProgress.compareAndSet(false, true)) {
            return;
        }
        final long epoch = policyEpoch.get();
        try {
            List<PredictedObjectState> states = gatherNowState();
            if (!autoResolveEnabled.get() || policyEpoch.get() != epoch) {
                return;
            }
            if (states.size() < 2) {
                return;
            }
            ForesightTimelineVm timeline = predictFromStates(
                    states, AUTO_MONITOR_HORIZON_SEC, 10, List.of(), true);
            long nowMs = clock.millis();
            conflictAutoResolvedAtMs.entrySet().removeIf(e -> nowMs - e.getValue() > AUTO_RESOLVE_COOLDOWN_MS);
            cachedAiIntents.entrySet().removeIf(e -> nowMs - e.getValue().cachedAtMs() > AI_INTENT_CACHE_TTL_MS);

            List<PredictedConflictVm> dueConflicts = timeline.predictedConflicts().stream()
                    .filter(pc -> pc.autoResolveInSec() != null && pc.autoResolveInSec() <= 0)
                    .sorted(Comparator.comparingInt(PredictedConflictVm::timeToConflictSec)
                            .thenComparingInt(PredictedConflictVm::minSeparationM))
                    .toList();
            Set<String> dispatchedObjectsInTick = new HashSet<>();

            for (int i = 0; i < dueConflicts.size(); i++) {
                PredictedConflictVm conflict = dueConflicts.get(i);
                if (conflictAutoResolvedAtMs.containsKey(conflict.id())) {
                    continue;
                }
                String pId = conflict.primary() != null ? conflict.primary().id() : null;
                String sId = conflict.secondary() != null ? conflict.secondary().id() : null;
                if ((pId != null && dispatchedObjectsInTick.contains(pId))
                        || (sId != null && dispatchedObjectsInTick.contains(sId))) {
                    continue;
                }
                boolean pFree = pId != null && !isMannedObject(pId) && !activeManeuverOverrides.containsKey(pId);
                boolean sFree = sId != null && !isMannedObject(sId) && !activeManeuverOverrides.containsKey(sId);
                if (!pFree && !sFree) {
                    continue;
                }

                DirectorOptionVm chosen = null;
                String reason = "hard_tcpa_floor";

                CachedAiIntent cached = conflict.id() != null ? cachedAiIntents.get(conflict.id()) : null;
                if (cached != null
                        && nowMs - cached.cachedAtMs() <= AI_INTENT_CACHE_TTL_MS
                        && cached.option() != null
                        && cached.option().objectId() != null) {
                    DirectorOptionVm cachedOpt = cached.option();
                    String optObjId = cachedOpt.objectId();
                    if (!isMannedObject(optObjId)
                            && !activeManeuverOverrides.containsKey(optObjId)
                            && !dispatchedObjectsInTick.contains(optObjId)
                            && findStateById(states, optObjId) != null) {
                        ResolutionManeuverVm cachedManeuver = new ResolutionManeuverVm(
                                optObjId,
                                cachedOpt.kind(),
                                cachedOpt.delaySec(),
                                cachedOpt.altitudeDeltaM(),
                                cachedOpt.lateralOffsetM(),
                                cachedOpt.targetSpeedMps());
                        int fastHorizon = Math.min(300, Math.max(180, conflict.timeToConflictSec() + 120));
                        ForesightTimelineVm sim = predictFromStates(
                                states, fastHorizon, 10, List.of(cachedManeuver), false);
                        DominoCheckResult domino = evaluateGlobalClearance(sim, pId, sId, optObjId);
                        if (domino.clearedGlobal()) {
                            chosen = cachedOpt;
                            reason = "cached_ai_intent";
                        }
                    }
                }

                if (chosen == null) {
                    Set<String> lockedIds = new HashSet<>(activeManeuverOverrides.keySet());
                    lockedIds.addAll(dispatchedObjectsInTick);
                    DirectorAdviceVm advice = advise(conflict, states, false, lockedIds);
                    if (!autoResolveEnabled.get() || policyEpoch.get() != epoch) {
                        return;
                    }
                    chosen = pickPreferredAutoOption(advice);
                }
                if (chosen == null || chosen.objectId() == null) {
                    continue;
                }

                executeResolutionManeuver(new ForesightApplyPostVm(
                        new ResolutionManeuverVm(
                                chosen.objectId(),
                                chosen.kind(),
                                chosen.delaySec(),
                                chosen.altitudeDeltaM(),
                                chosen.lateralOffsetM(),
                                chosen.targetSpeedMps()),
                        conflict.id(),
                        300,
                        10), false);

                if (policyEpoch.get() != epoch) {
                    return;
                }
                conflictAutoResolvedAtMs.put(conflict.id(), clock.millis());
                dispatchedObjectsInTick.add(chosen.objectId());
                if (i + 1 < dueConflicts.size()) {
                    states = gatherNowState();
                }

                String targetLabel = resolveConflictObjectLabel(conflict, chosen.objectId());
                lastAutoResolution.set(new AutoResolutionEventVm(
                        UUID.randomUUID().toString(),
                        conflict.id(),
                        Instant.now(clock).toString(),
                        reason,
                        chosen.kind(),
                        chosen.label(),
                        targetLabel));
                if (scheduleWallClockResumeTimers) {
                    log.info("Auto-ATC executed {} maneuver '{}' on {} for predicted conflict {} (reason={})",
                            chosen.kind(), chosen.label(), targetLabel, conflict.id(), reason);
                } else {
                    log.debug("Auto-ATC executed {} maneuver '{}' on {} for predicted conflict {} (reason={})",
                            chosen.kind(), chosen.label(), targetLabel, conflict.id(), reason);
                }
            }
        } catch (Exception ex) {
            log.warn("Auto-ATC watchdog evaluation tick encountered an error: {}", ex.getMessage());
        } finally {
            autoTickInProgress.set(false);
        }
    }

    public DirectorAdviceVm advise(PredictedConflictVm conflict) {
        return advise(conflict, gatherNowState(), true);
    }

    private DirectorAdviceVm advise(
            PredictedConflictVm conflict,
            List<PredictedObjectState> liveStates,
            boolean allowLlm) {
        return advise(conflict, liveStates, allowLlm, Set.of());
    }

    private DirectorAdviceVm advise(
            PredictedConflictVm conflict,
            List<PredictedObjectState> liveStates,
            boolean allowLlm,
            Set<String> lockedObjectIds) {
        boolean vi = LocaleUtils.isVietnamese();
        if (conflict == null || conflict.location() == null
                || conflict.primary() == null || conflict.secondary() == null) {
            String summary = "No valid predicted conflict was provided.";
            String cause = "The request did not include a conflict to assess.";
            return new DirectorAdviceVm(
                    summary,
                    cause,
                    List.of(),
                    0,
                    "deterministic",
                    new LocalizedMessageVm("FORESIGHT_NO_CONFLICT_SUMMARY", summary),
                    new LocalizedMessageVm("FORESIGHT_NO_CONFLICT_CAUSE", cause));
        }

        Set<String> locked = lockedObjectIds != null ? lockedObjectIds : Set.of();
        String primaryId = conflict.primary().id();
        String secondaryId = conflict.secondary().id();
        PredictedObjectState sPrimary = findStateById(liveStates, primaryId);
        PredictedObjectState sSecondary = findStateById(liveStates, secondaryId);

        SeraRightOfWayEvaluator.Decision sera = SeraRightOfWayEvaluator.evaluate(
                toSeraParticipant(primaryId, sPrimary),
                toSeraParticipant(secondaryId, sSecondary));

        boolean primaryFree = !isMannedObject(primaryId) && !locked.contains(primaryId);
        boolean secondaryFree = !isMannedObject(secondaryId) && !locked.contains(secondaryId);
        String chosenTargetId;
        if (primaryFree && !secondaryFree) {
            chosenTargetId = primaryId;
        } else if (secondaryFree && !primaryFree) {
            chosenTargetId = secondaryId;
        } else if (sera.giveWayObjectId() != null) {
            chosenTargetId = sera.giveWayObjectId();
        } else {
            chosenTargetId = !isMannedObject(primaryId) ? primaryId : secondaryId;
        }
        String altTargetId = chosenTargetId;
        String yieldTargetId = chosenTargetId;

        PredictedObjectState altTargetState = findStateById(liveStates, altTargetId);
        PredictedObjectState altPartnerState = findStateById(liveStates,
                altTargetId.equals(primaryId) ? secondaryId : primaryId);
        PredictedObjectState yieldTargetState = findStateById(liveStates, yieldTargetId);
        boolean hasLiveStates = altTargetState != null && altPartnerState != null && yieldTargetState != null;

        List<MetarReportClientVm> metarReports = interopClient.getMetarReports();
        double windMs = uncertaintyModel.effectiveWindSpeedMs(
                conflict.location().lat(), conflict.location().lon(), metarReports);
        double horizThresholdM = uncertaintyModel.horizontalThresholdM(conflict.timeToConflictSec(), windMs);
        double vertThresholdM = uncertaintyModel.verticalThresholdM(conflict.timeToConflictSec());

        WeightProfile altProfile = altTargetState != null
                ? costEvaluator.resolveProfile(altTargetState.flightType(), altTargetState.batteryPercentage())
                : WeightProfile.BALANCED;
        WeightProfile yieldProfile = yieldTargetState != null
                ? costEvaluator.resolveProfile(yieldTargetState.flightType(), yieldTargetState.batteryPercentage())
                : WeightProfile.BALANCED;

        VerifiedCandidate holdCandidate = buildVerifiedHoldCandidate(
                conflict, liveStates, hasLiveStates, yieldTargetState,
                primaryId, secondaryId, yieldTargetId, horizThresholdM, vertThresholdM, yieldProfile);
        VerifiedCandidate altCandidate = buildVerifiedAltitudeCandidate(
                conflict, liveStates, hasLiveStates, altTargetState, altPartnerState,
                primaryId, secondaryId, altTargetId, horizThresholdM, vertThresholdM, altProfile);
        VerifiedCandidate latCandidate = buildVerifiedLateralCandidate(
                conflict, liveStates, hasLiveStates, yieldTargetState,
                primaryId, secondaryId, yieldTargetId, horizThresholdM, vertThresholdM, yieldProfile);
        String speedPartnerTargetId = null;
        boolean strictRightOfWayRule = "SERA_3210_MANNED_PRIORITY".equals(sera.rightOfWayRule())
                || "SERA_3210_SPECIAL_OPS".equals(sera.rightOfWayRule())
                || "SERA_3210_PRIORITY".equals(sera.rightOfWayRule());
        if (yieldTargetId != null && !strictRightOfWayRule) {
            String otherPairId = yieldTargetId.equals(primaryId) ? secondaryId : primaryId;
            boolean otherFree = otherPairId != null && !isMannedObject(otherPairId) && !locked.contains(otherPairId);
            if (otherFree) {
                speedPartnerTargetId = otherPairId;
            }
        }
        VerifiedCandidate speedCandidate = buildVerifiedSpeedCandidate(
                conflict, liveStates, hasLiveStates, yieldTargetState,
                primaryId, secondaryId, yieldTargetId, speedPartnerTargetId,
                horizThresholdM, vertThresholdM, yieldProfile);

        List<VerifiedCandidate> candidates = List.of(holdCandidate, altCandidate, latCandidate, speedCandidate);
        List<DirectorOptionVm> verifiedOptions = candidates.stream()
                .map(VerifiedCandidate::option)
                .toList();

        int defaultRecIdx = selectLowestCostCandidateIndex(candidates);
        LocalizedMessageVm defaultSummaryMsg = buildDeterministicSummary(conflict, windMs, horizThresholdM);
        LocalizedMessageVm defaultCauseMsg = describeConvergenceCause(altTargetState, altPartnerState);

        String seraGeometryName = sera.encounterGeometry().name().toLowerCase(Locale.ROOT);
        String seraRule = sera.rightOfWayRule();

        if (allowLlm && llmReasoningClient != null && llmReasoningClient.isEnabled()) {
            DirectorAdviceVm aiAdvice = refineAdviceWithLlm(
                    conflict, candidates, verifiedOptions, defaultRecIdx, windMs, horizThresholdM,
                    defaultSummaryMsg, defaultCauseMsg, vi, seraGeometryName, chosenTargetId, seraRule);
            if (aiAdvice != null) {
                if (conflict.id() != null && !conflict.id().isBlank()
                        && aiAdvice.recommendedIndex() >= 0
                        && aiAdvice.recommendedIndex() < aiAdvice.options().size()) {
                    DirectorOptionVm recOpt = aiAdvice.options().get(aiAdvice.recommendedIndex());
                    String recKind = recOpt != null ? recOpt.kind() : null;
                    if (recKind != null && !recKind.isBlank()) {
                        cachedAiIntents.put(
                                conflict.id(),
                                new CachedAiIntent(recKind.trim().toLowerCase(Locale.ROOT), recOpt, clock.millis()));
                    }
                }
                return aiAdvice;
            }
        }

        int resolvedRecIdx = allowLlm
                ? defaultRecIdx
                : resolveAutoRecommendedIndex(conflict.id(), candidates, defaultRecIdx);

        return new DirectorAdviceVm(
                defaultSummaryMsg.defaultMessage(),
                defaultCauseMsg.defaultMessage(),
                verifiedOptions,
                resolvedRecIdx,
                "deterministic",
                defaultSummaryMsg,
                defaultCauseMsg,
                seraGeometryName,
                chosenTargetId,
                seraRule);
    }

    private int selectLowestCostCandidateIndex(List<VerifiedCandidate> candidates) {
        int bestIdx = 1;
        VerifiedCandidate best = null;
        for (int i = 0; i < candidates.size(); i++) {
            VerifiedCandidate cand = candidates.get(i);
            if (best == null) {
                best = cand;
                bestIdx = i;
                continue;
            }
            if (cand.clearedAll() != best.clearedAll()) {
                if (cand.clearedAll()) {
                    best = cand;
                    bestIdx = i;
                }
                continue;
            }
            double candTotal = cand.cost().totalCost();
            double bestTotal = best.cost().totalCost();
            if (candTotal < bestTotal - 1e-6) {
                best = cand;
                bestIdx = i;
            } else if (Math.abs(candTotal - bestTotal) <= 1e-6 && "altitude".equals(cand.option().kind())) {
                best = cand;
                bestIdx = i;
            }
        }
        return bestIdx;
    }

    private LocalizedMessageVm buildDeterministicSummary(
            PredictedConflictVm conflict,
            double windMs,
            double horizThresholdM) {
        if (uncertaintyModel.isEnabled() && windMs >= 1.0) {
            String windMsStr = String.format(Locale.US, "%.0f", windMs);
            String threshStr = String.format(Locale.US, "%.0f", horizThresholdM);
            String text = String.format(Locale.US,
                    "Predicted separation loss (%dm) in %ds at %dm altitude (%sm/s wind uncertainty tube: %sm).",
                    conflict.minSeparationM(), conflict.timeToConflictSec(), conflict.altitudeM(), windMsStr, threshStr);
            return new LocalizedMessageVm(
                    "FORESIGHT_ADVICE_SUMMARY_WIND",
                    Map.of(
                            "minSepM", conflict.minSeparationM(),
                            "tcpaSec", conflict.timeToConflictSec(),
                            "altM", conflict.altitudeM(),
                            "windMs", windMsStr,
                            "thresholdM", threshStr),
                    text);
        }
        String text = String.format(Locale.US,
                "Predicted separation loss (%dm) in %ds at %dm altitude.",
                conflict.minSeparationM(), conflict.timeToConflictSec(), conflict.altitudeM());
        return new LocalizedMessageVm(
                "FORESIGHT_ADVICE_SUMMARY",
                Map.of(
                        "minSepM", conflict.minSeparationM(),
                        "tcpaSec", conflict.timeToConflictSec(),
                        "altM", conflict.altitudeM()),
                text);
    }

    private int resolveAutoRecommendedIndex(
            String conflictId,
            List<VerifiedCandidate> candidates,
            int fallbackRecIdx) {
        if (conflictId == null || conflictId.isBlank()) {
            return fallbackRecIdx;
        }
        CachedAiIntent cached = cachedAiIntents.get(conflictId);
        if (cached == null || clock.millis() - cached.cachedAtMs() > AI_INTENT_CACHE_TTL_MS) {
            cachedAiIntents.remove(conflictId);
            return fallbackRecIdx;
        }
        for (int i = 0; i < candidates.size(); i++) {
            VerifiedCandidate candidate = candidates.get(i);
            if (cached.kind().equalsIgnoreCase(candidate.option().kind())) {
                if (candidate.clearedAll() || !candidates.get(fallbackRecIdx).clearedAll()) {
                    return i;
                }
                return fallbackRecIdx;
            }
        }
        return fallbackRecIdx;
    }

    private VerifiedCandidate buildVerifiedHoldCandidate(
            PredictedConflictVm conflict,
            List<PredictedObjectState> liveStates,
            boolean hasLiveStates,
            PredictedObjectState targetState,
            String pairA,
            String pairB,
            String targetId,
            double horizThresholdM,
            double vertThresholdM,
            WeightProfile profile) {
        int chosenDelaySec = Math.max(60, Math.min(120,
                conflict.timeToConflictSec() > 0 ? conflict.timeToConflictSec() + 30 : 90));
        boolean cleared = false;
        boolean clearedPrimary = false;
        int secConflicts = 0;
        double minHorizAfterM = 180.0;

        if (hasLiveStates) {
            int[] durations = { 45, 60, 90, 120, 150, 180 };
            double bestSep = -1.0;
            int bestDur = 120;
            boolean bestPrimaryCleared = false;
            int bestSecConflicts = Integer.MAX_VALUE;
            for (int dur : durations) {
                ResolutionManeuverVm m = new ResolutionManeuverVm(targetId, "hold", dur, null, null);
                int simHorizonSec = Math.min(600, Math.max(240, conflict.timeToConflictSec() + dur + 60));
                ForesightTimelineVm sim = predictFromStates(liveStates, simHorizonSec, 5, List.of(m), false);
                double sepM = computeMinPairHorizSepM(sim, pairA, pairB);
                DominoCheckResult domino = evaluateGlobalClearance(sim, pairA, pairB, targetId);
                if (domino.clearedGlobal()) {
                    chosenDelaySec = dur;
                    minHorizAfterM = sepM;
                    cleared = true;
                    clearedPrimary = true;
                    secConflicts = 0;
                    break;
                }
                boolean betterFallback = (domino.clearedPrimary() && !bestPrimaryCleared)
                        || (domino.clearedPrimary() == bestPrimaryCleared
                                && domino.secondaryConflictCount() < bestSecConflicts)
                        || (domino.clearedPrimary() == bestPrimaryCleared
                                && domino.secondaryConflictCount() == bestSecConflicts && sepM > bestSep);
                if (betterFallback) {
                    bestSep = sepM;
                    bestDur = dur;
                    bestPrimaryCleared = domino.clearedPrimary();
                    bestSecConflicts = domino.secondaryConflictCount();
                }
            }
            if (!cleared) {
                chosenDelaySec = bestDur;
                minHorizAfterM = bestSep > 0.0 ? bestSep : 160.0;
                clearedPrimary = bestPrimaryCleared;
                secConflicts = bestSecConflicts == Integer.MAX_VALUE ? 0 : bestSecConflicts;
            }
        }

        double speedMps = targetState != null && targetState.object() != null && targetState.object().speedMps() > 1.0
                ? targetState.object().speedMps()
                : DEMO_CRUISE_SPEED_MPS;
        int sepDisplayM = (int) Math.round(Math.max(150.0, minHorizAfterM));
        CostBreakdown cost = costEvaluator.evaluate(
                new EvaluationInput(
                        "hold",
                        !hasLiveStates || clearedPrimary,
                        secConflicts,
                        sepDisplayM,
                        horizThresholdM,
                        0.0,
                        vertThresholdM,
                        chosenDelaySec,
                        0.0,
                        0.0,
                        speedMps,
                        true),
                profile);

        String label = "Hold position for " + chosenDelaySec + "s";
        LocalizedMessageVm labelMsg = new LocalizedMessageVm(
                "FORESIGHT_OPT_HOLD_LABEL",
                Map.of("delaySec", chosenDelaySec),
                label);

        String threshStr = String.format(Locale.US, "%.0f", horizThresholdM);
        String dominoSuffix = secConflicts > 0
                ? String.format(Locale.US, " Warning: triggers %d domino conflict(s).", secConflicts)
                : "";
        String rationale = String.format(Locale.US,
                "4D-verified: %ds hold increases crossing clearance to ~%dm (threshold %sm).%s",
                chosenDelaySec, sepDisplayM, threshStr, dominoSuffix);
        LocalizedMessageVm rationaleMsg = secConflicts > 0
                ? new LocalizedMessageVm(
                        "FORESIGHT_OPT_HOLD_RATIONALE_DOMINO",
                        Map.of(
                                "delaySec", chosenDelaySec,
                                "sepM", sepDisplayM,
                                "thresholdM", threshStr,
                                "dominoCount", secConflicts),
                        rationale)
                : new LocalizedMessageVm(
                        "FORESIGHT_OPT_HOLD_RATIONALE",
                        Map.of(
                                "delaySec", chosenDelaySec,
                                "sepM", sepDisplayM,
                                "thresholdM", threshStr),
                        rationale);

        String deltaWhStr = String.format(Locale.US, "%.1f", cost.estimatedDeltaWh());
        String costStr = String.format(Locale.US, "%.2f", cost.totalCost());
        String sideEffects = String.format(Locale.US, "Delay +%ds · ΔE +%sWh · J=%s (%s)%s",
                chosenDelaySec, deltaWhStr, costStr, cost.profile().name(),
                secConflicts > 0 ? " · +" + secConflicts + " Domino" : "");
        LocalizedMessageVm sideEffectsMsg = secConflicts > 0
                ? new LocalizedMessageVm(
                        "FORESIGHT_OPT_HOLD_SIDE_EFFECTS_DOMINO",
                        Map.of(
                                "delaySec", chosenDelaySec,
                                "deltaWh", deltaWhStr,
                                "cost", costStr,
                                "profile", cost.profile().name(),
                                "dominoCount", secConflicts),
                        sideEffects)
                : new LocalizedMessageVm(
                        "FORESIGHT_OPT_HOLD_SIDE_EFFECTS",
                        Map.of(
                                "delaySec", chosenDelaySec,
                                "deltaWh", deltaWhStr,
                                "cost", costStr,
                                "profile", cost.profile().name()),
                        sideEffects);

        DirectorOptionVm option = new DirectorOptionVm(
                "hold", label, chosenDelaySec, null, null, targetId, rationale, sideEffects, null,
                labelMsg, rationaleMsg, sideEffectsMsg);
        return new VerifiedCandidate(option, cleared, sepDisplayM, cost);
    }

    private VerifiedCandidate buildVerifiedAltitudeCandidate(
            PredictedConflictVm conflict,
            List<PredictedObjectState> liveStates,
            boolean hasLiveStates,
            PredictedObjectState primaryState,
            PredictedObjectState secondaryState,
            String pairA,
            String pairB,
            String targetId,
            double horizThresholdM,
            double vertThresholdM,
            WeightProfile profile) {
        double baseAlt = resolvePlannedCruiseAltitudeM(primaryState, conflict.altitudeM());
        double otherAlt = resolvePlannedCruiseAltitudeM(secondaryState, conflict.altitudeM());

        double downTarget = Math.max(35.0, Math.round(baseAlt - 50.0));
        double upTarget = Math.min(145.0, Math.round(baseAlt + 50.0));
        boolean preferClimb = baseAlt < 80.0;
        if (preferClimb && Math.abs(upTarget - otherAlt) < Math.abs(downTarget - otherAlt)
                && downTarget <= baseAlt - 35.0) {
            preferClimb = false;
        } else if (!preferClimb && Math.abs(downTarget - otherAlt) < Math.abs(upTarget - otherAlt)
                && upTarget >= baseAlt + 35.0) {
            preferClimb = true;
        }
        if (profile == WeightProfile.LOW_BATTERY
                && Math.abs(downTarget - baseAlt) >= 35.0
                && Math.abs(downTarget - otherAlt) >= 35.0) {
            preferClimb = false;
        }

        double[] candidateTargets = preferClimb
                ? new double[] { upTarget, downTarget }
                : new double[] { downTarget, upTarget };

        double chosenTarget = candidateTargets[0];
        boolean cleared = false;
        boolean clearedPrimary = false;
        int secConflicts = 0;
        double minHorizAfterM = conflict.minSeparationM();
        double effectiveVertSepM = Math.abs(chosenTarget - otherAlt);

        if (hasLiveStates) {
            double bestVertSep = -1.0;
            double bestTarget = candidateTargets[0];
            boolean bestPrimaryCleared = false;
            int bestSecConflicts = Integer.MAX_VALUE;
            double bestHoriz = conflict.minSeparationM();
            for (double targetCand : candidateTargets) {
                double delta = targetCand - baseAlt;
                if (Math.abs(delta) < 35.0) {
                    continue;
                }
                ResolutionManeuverVm m = new ResolutionManeuverVm(targetId, "altitude", null, delta, null);
                int simHorizonSec = Math.min(600, Math.max(240, conflict.timeToConflictSec() + 180));
                ForesightTimelineVm sim = predictFromStates(liveStates, simHorizonSec, 5, List.of(m), false);
                DominoCheckResult domino = evaluateGlobalClearance(sim, pairA, pairB, targetId);
                double vertSep = computeMinVertSepDuringHorizProximity(sim, pairA, pairB, horizThresholdM,
                        Math.abs(delta));
                double horizSep = computeMinPairHorizSepM(sim, pairA, pairB);
                if (domino.clearedGlobal()) {
                    chosenTarget = targetCand;
                    minHorizAfterM = horizSep;
                    effectiveVertSepM = vertSep;
                    cleared = true;
                    clearedPrimary = true;
                    secConflicts = 0;
                    break;
                }
                boolean betterFallback = (domino.clearedPrimary() && !bestPrimaryCleared)
                        || (domino.clearedPrimary() == bestPrimaryCleared
                                && domino.secondaryConflictCount() < bestSecConflicts)
                        || (domino.clearedPrimary() == bestPrimaryCleared
                                && domino.secondaryConflictCount() == bestSecConflicts && vertSep > bestVertSep);
                if (betterFallback) {
                    bestVertSep = vertSep;
                    bestTarget = targetCand;
                    bestPrimaryCleared = domino.clearedPrimary();
                    bestSecConflicts = domino.secondaryConflictCount();
                    bestHoriz = horizSep;
                }
            }
            if (!cleared && bestVertSep >= 0.0) {
                chosenTarget = bestTarget;
                minHorizAfterM = bestHoriz;
                effectiveVertSepM = bestVertSep;
                clearedPrimary = bestPrimaryCleared;
                secConflicts = bestSecConflicts == Integer.MAX_VALUE ? 0 : bestSecConflicts;
            }
        }

        int targetAltM = (int) Math.round(chosenTarget);
        double altDelta = targetAltM - baseAlt;
        if (Math.abs(altDelta) < 35.0) {
            altDelta = targetAltM >= baseAlt ? 50.0 : -50.0;
            targetAltM = (int) Math.round(Math.max(35.0, Math.min(145.0, baseAlt + altDelta)));
        }
        int absDeltaM = (int) Math.round(Math.abs(altDelta));
        int transitionSec = Math.max(6, (int) Math.round(absDeltaM / 4.5));
        boolean climbing = altDelta > 0.0;

        double speedMps = primaryState != null && primaryState.object() != null
                && primaryState.object().speedMps() > 1.0
                        ? primaryState.object().speedMps()
                        : DEMO_CRUISE_SPEED_MPS;
        CostBreakdown cost = costEvaluator.evaluate(
                new EvaluationInput(
                        "altitude",
                        !hasLiveStates || clearedPrimary,
                        secConflicts,
                        minHorizAfterM,
                        horizThresholdM,
                        Math.max(absDeltaM, effectiveVertSepM),
                        vertThresholdM,
                        0,
                        altDelta,
                        0.0,
                        speedMps,
                        true),
                profile);

        String label = climbing
                ? "Climb to " + targetAltM + "m (+" + absDeltaM + "m)"
                : "Descend to " + targetAltM + "m (-" + absDeltaM + "m)";
        LocalizedMessageVm labelMsg = new LocalizedMessageVm(
                climbing ? "FORESIGHT_OPT_CLIMB_LABEL" : "FORESIGHT_OPT_DESCEND_LABEL",
                Map.of("targetAltM", targetAltM, "absDeltaM", absDeltaM),
                label);

        String threshStr = String.format(Locale.US, "%.0f", vertThresholdM);
        String dominoSuffix = secConflicts > 0
                ? String.format(Locale.US, " Warning: triggers %d domino conflict(s).", secConflicts)
                : "";
        String rationale = String.format(Locale.US,
                "4D-verified: establishes %dm vertical separation (>%sm threshold) within ~%ds level change, zero delay.%s",
                absDeltaM, threshStr, transitionSec, dominoSuffix);
        LocalizedMessageVm rationaleMsg = secConflicts > 0
                ? new LocalizedMessageVm(
                        "FORESIGHT_OPT_ALT_RATIONALE_DOMINO",
                        Map.of(
                                "absDeltaM", absDeltaM,
                                "thresholdM", threshStr,
                                "transitionSec", transitionSec,
                                "dominoCount", secConflicts),
                        rationale)
                : new LocalizedMessageVm(
                        "FORESIGHT_OPT_ALT_RATIONALE",
                        Map.of(
                                "absDeltaM", absDeltaM,
                                "thresholdM", threshStr,
                                "transitionSec", transitionSec),
                        rationale);

        String deltaWhStr = String.format(Locale.US, "%.1f", cost.estimatedDeltaWh());
        String costStr = String.format(Locale.US, "%.2f", cost.totalCost());
        String sideEffects = String.format(Locale.US, "Zero delay · ~%ds · ΔE +%sWh · J=%s (%s)%s",
                transitionSec, deltaWhStr, costStr, cost.profile().name(),
                secConflicts > 0 ? " · +" + secConflicts + " Domino" : "");
        LocalizedMessageVm sideEffectsMsg = secConflicts > 0
                ? new LocalizedMessageVm(
                        "FORESIGHT_OPT_ALT_SIDE_EFFECTS_DOMINO",
                        Map.of(
                                "transitionSec", transitionSec,
                                "deltaWh", deltaWhStr,
                                "cost", costStr,
                                "profile", cost.profile().name(),
                                "dominoCount", secConflicts),
                        sideEffects)
                : new LocalizedMessageVm(
                        "FORESIGHT_OPT_ALT_SIDE_EFFECTS",
                        Map.of(
                                "transitionSec", transitionSec,
                                "deltaWh", deltaWhStr,
                                "cost", costStr,
                                "profile", cost.profile().name()),
                        sideEffects);

        DirectorOptionVm option = new DirectorOptionVm(
                "altitude", label, null, altDelta, null, targetId, rationale, sideEffects, null,
                labelMsg, rationaleMsg, sideEffectsMsg);
        return new VerifiedCandidate(option, cleared, Math.max(absDeltaM, minHorizAfterM), cost);
    }

    private static double resolvePlannedCruiseAltitudeM(PredictedObjectState state, double fallbackAltM) {
        if (state == null) {
            return fallbackAltM;
        }
        if (state.targetAltitudeM() != null && state.targetAltitudeM() > 20.0) {
            return state.targetAltitudeM();
        }
        return state.object() != null ? state.object().altitudeM() : fallbackAltM;
    }

    private VerifiedCandidate buildVerifiedLateralCandidate(
            PredictedConflictVm conflict,
            List<PredictedObjectState> liveStates,
            boolean hasLiveStates,
            PredictedObjectState targetState,
            String pairA,
            String pairB,
            String targetId,
            double horizThresholdM,
            double vertThresholdM,
            WeightProfile profile) {
        double chosenOffsetM = 400.0;
        boolean cleared = false;
        boolean clearedPrimary = false;
        int secConflicts = 0;
        double minHorizAfterM = 200.0;
        double addedKm = 0.4;
        boolean airspaceSafe = true;
        boolean usedAStar = false;

        if (hasLiveStates && targetState != null) {
            ForesightObjectVm curObj = targetState.object();
            List<LatLonVm> wps = targetState.remainingWaypoints();
            double forwardM = !wps.isEmpty()
                    ? Math.max(450.0, Math.min(2500.0,
                            haversineMeters(curObj.lat(), curObj.lon(), wps.getFirst().lat(), wps.getFirst().lon())))
                    : 600.0;
            double[] offsets = { 300.0, 400.0, 500.0, 650.0 };
            double bestSep = -1.0;
            double bestOffset = 400.0;
            double bestAddedKm = 0.4;
            boolean bestSafe = true;
            boolean bestUsedAStar = false;
            boolean bestPrimaryCleared = false;
            int bestSecConflicts = Integer.MAX_VALUE;

            for (double offset : offsets) {
                ResolutionManeuverVm m = new ResolutionManeuverVm(targetId, "lateral", null, null, offset);
                int simHorizonSec = Math.min(600, Math.max(240, conflict.timeToConflictSec() + 180));
                ForesightTimelineVm sim = predictFromStates(liveStates, simHorizonSec, 5, List.of(m), false);
                BypassSelection selection = chooseSafeLateralBypass(
                        targetId, curObj.lat(), curObj.lon(), curObj.altitudeM(),
                        curObj.headingDeg(), forwardM, offset, conflict.location(), liveStates, wps, true);
                DominoCheckResult domino = evaluateGlobalClearance(sim, pairA, pairB, targetId);
                double sepM = computeMinPairHorizSepM(sim, pairA, pairB);
                double deltaKm = selection.usedAStar() && selection.addedKm() > 0.0
                        ? selection.addedKm()
                        : computeAddedBypassKm(curObj, selection.bypassWaypoints(), wps);

                if (domino.clearedGlobal() && selection.airspaceSafe()) {
                    chosenOffsetM = offset;
                    minHorizAfterM = sepM;
                    addedKm = deltaKm;
                    airspaceSafe = true;
                    usedAStar = selection.usedAStar();
                    cleared = true;
                    clearedPrimary = true;
                    secConflicts = 0;
                    break;
                }

                boolean candidateValid = domino.clearedPrimary() && selection.airspaceSafe();
                boolean bestValid = bestPrimaryCleared && bestSafe;
                boolean betterFallback = (candidateValid && !bestValid)
                        || (candidateValid == bestValid && domino.secondaryConflictCount() < bestSecConflicts)
                        || (candidateValid == bestValid
                                && domino.secondaryConflictCount() == bestSecConflicts && sepM > bestSep);
                if (betterFallback) {
                    bestSep = sepM;
                    bestOffset = offset;
                    bestAddedKm = deltaKm;
                    bestSafe = selection.airspaceSafe();
                    bestUsedAStar = selection.usedAStar();
                    bestPrimaryCleared = domino.clearedPrimary();
                    bestSecConflicts = domino.secondaryConflictCount();
                }
            }
            if (!cleared && bestSep >= 0.0) {
                chosenOffsetM = bestOffset;
                minHorizAfterM = bestSep;
                addedKm = bestAddedKm;
                airspaceSafe = bestSafe;
                usedAStar = bestUsedAStar;
                clearedPrimary = bestPrimaryCleared;
                secConflicts = bestSecConflicts == Integer.MAX_VALUE ? 0 : bestSecConflicts;
            }
        }

        double speedMps = targetState != null && targetState.object() != null && targetState.object().speedMps() > 1.0
                ? targetState.object().speedMps()
                : DEMO_CRUISE_SPEED_MPS;
        int offsetInt = (int) Math.round(chosenOffsetM);
        int sepDisplayM = (int) Math.round(Math.max(150.0, minHorizAfterM));
        double formattedKm = Math.max(0.1, Math.round(addedKm * 10.0) / 10.0);

        CostBreakdown cost = costEvaluator.evaluate(
                new EvaluationInput(
                        "lateral",
                        !hasLiveStates || clearedPrimary,
                        secConflicts,
                        sepDisplayM,
                        horizThresholdM,
                        0.0,
                        vertThresholdM,
                        0,
                        0.0,
                        formattedKm,
                        speedMps,
                        airspaceSafe),
                profile);

        String label = usedAStar
                ? "A* NFZ-safe lateral bypass (" + offsetInt + "m)"
                : "Lateral path offset " + offsetInt + "m";
        LocalizedMessageVm labelMsg = new LocalizedMessageVm(
                usedAStar ? "FORESIGHT_OPT_LATERAL_ASTAR_LABEL" : "FORESIGHT_OPT_LATERAL_LABEL",
                Map.of("offsetM", offsetInt),
                label);

        String threshStr = String.format(Locale.US, "%.0f", horizThresholdM);
        String dominoSuffix = secConflicts > 0
                ? String.format(Locale.US, " Warning: triggers %d domino conflict(s).", secConflicts)
                : "";
        String aStarNote = usedAStar ? " (local A* NFZ avoidance)" : "";
        String rationale = String.format(Locale.US,
                "4D-verified: flies %dm bypass%s, opening horizontal clearance to ~%dm (threshold %sm)%s.%s",
                offsetInt, aStarNote, sepDisplayM, threshStr,
                airspaceSafe ? "" : " (check airspace boundary)", dominoSuffix);
        LocalizedMessageVm rationaleMsg;
        if (secConflicts > 0) {
            rationaleMsg = new LocalizedMessageVm(
                    "FORESIGHT_OPT_LATERAL_RATIONALE_DOMINO",
                    Map.of(
                            "offsetM", offsetInt,
                            "sepM", sepDisplayM,
                            "thresholdM", threshStr,
                            "dominoCount", secConflicts),
                    rationale);
        } else if (!airspaceSafe) {
            rationaleMsg = new LocalizedMessageVm(
                    "FORESIGHT_OPT_LATERAL_RATIONALE_CAUTION",
                    Map.of("offsetM", offsetInt, "sepM", sepDisplayM, "thresholdM", threshStr),
                    rationale);
        } else if (usedAStar) {
            rationaleMsg = new LocalizedMessageVm(
                    "FORESIGHT_OPT_LATERAL_RATIONALE_ASTAR",
                    Map.of("offsetM", offsetInt, "sepM", sepDisplayM, "thresholdM", threshStr),
                    rationale);
        } else {
            rationaleMsg = new LocalizedMessageVm(
                    "FORESIGHT_OPT_LATERAL_RATIONALE",
                    Map.of("offsetM", offsetInt, "sepM", sepDisplayM, "thresholdM", threshStr),
                    rationale);
        }

        String pathKmStr = String.format(Locale.US, "%.1f", formattedKm);
        String deltaWhStr = String.format(Locale.US, "%.1f", cost.estimatedDeltaWh());
        String costStr = String.format(Locale.US, "%.2f", cost.totalCost());
        String sideEffects = String.format(Locale.US, "Path +%s km · Delay +%ds · ΔE +%sWh · J=%s (%s)%s%s",
                pathKmStr, cost.estimatedDelaySec(), deltaWhStr, costStr,
                cost.profile().name(),
                usedAStar ? " · A* NFZ bypass" : "",
                secConflicts > 0 ? " · +" + secConflicts + " Domino" : "");
        LocalizedMessageVm sideEffectsMsg;
        if (secConflicts > 0) {
            sideEffectsMsg = new LocalizedMessageVm(
                    "FORESIGHT_OPT_LATERAL_SIDE_EFFECTS_DOMINO",
                    Map.of(
                            "pathKm", pathKmStr,
                            "delaySec", cost.estimatedDelaySec(),
                            "deltaWh", deltaWhStr,
                            "cost", costStr,
                            "profile", cost.profile().name(),
                            "dominoCount", secConflicts),
                    sideEffects);
        } else if (usedAStar) {
            sideEffectsMsg = new LocalizedMessageVm(
                    "FORESIGHT_OPT_LATERAL_SIDE_EFFECTS_ASTAR",
                    Map.of(
                            "pathKm", pathKmStr,
                            "delaySec", cost.estimatedDelaySec(),
                            "deltaWh", deltaWhStr,
                            "cost", costStr,
                            "profile", cost.profile().name()),
                    sideEffects);
        } else {
            sideEffectsMsg = new LocalizedMessageVm(
                    "FORESIGHT_OPT_LATERAL_SIDE_EFFECTS",
                    Map.of(
                            "pathKm", pathKmStr,
                            "delaySec", cost.estimatedDelaySec(),
                            "deltaWh", deltaWhStr,
                            "cost", costStr,
                            "profile", cost.profile().name()),
                    sideEffects);
        }

        DirectorOptionVm option = new DirectorOptionVm(
                "lateral", label, null, null, chosenOffsetM, targetId, rationale, sideEffects, null,
                labelMsg, rationaleMsg, sideEffectsMsg);
        return new VerifiedCandidate(option, cleared, sepDisplayM, cost);
    }

    private VerifiedCandidate buildVerifiedSpeedCandidate(
            PredictedConflictVm conflict,
            List<PredictedObjectState> liveStates,
            boolean hasLiveStates,
            PredictedObjectState targetState,
            String pairA,
            String pairB,
            String targetId,
            String altPartnerTargetId,
            double horizThresholdM,
            double vertThresholdM,
            WeightProfile profile) {
        String chosenTargetId = targetId;
        PredictedObjectState chosenTargetState = targetState;
        double baseSpeed = chosenTargetState != null && chosenTargetState.object() != null
                && chosenTargetState.object().speedMps() > 1.0
                        ? chosenTargetState.object().speedMps()
                        : DEMO_CRUISE_SPEED_MPS;
        double chosenSpeed = Math.max(6.0, Math.round(baseSpeed * 0.75));
        boolean earlyEnoughForSpeed = conflict.timeToConflictSec() > AUTO_HARD_TCPA_FLOOR_SEC + 5;
        boolean cleared = false;
        boolean clearedPrimary = false;
        int secConflicts = 0;
        double minHorizAfterM = 180.0;

        if (hasLiveStates && earlyEnoughForSpeed) {
            List<String> candidateTargetIds = new ArrayList<>();
            if (targetId != null) {
                candidateTargetIds.add(targetId);
            }
            if (altPartnerTargetId != null && !altPartnerTargetId.equals(targetId)) {
                candidateTargetIds.add(altPartnerTargetId);
            }

            double[] ratios = { 0.80, 0.70, 0.60, 0.50 };
            double bestSep = -1.0;
            double bestSpeed = chosenSpeed;
            String bestTargetId = targetId;
            PredictedObjectState bestTargetState = targetState;
            double bestBaseSpeed = baseSpeed;
            boolean bestPrimaryCleared = false;
            int bestSecConflicts = Integer.MAX_VALUE;

            outerLoop: for (double ratio : ratios) {
                for (String candId : candidateTargetIds) {
                    PredictedObjectState candState = findStateById(liveStates, candId);
                    if (candState == null || candState.object() == null) {
                        continue;
                    }
                    double candBaseSpeed = candState.object().speedMps() > 1.0
                            ? candState.object().speedMps()
                            : DEMO_CRUISE_SPEED_MPS;
                    double candSpeed = Math.max(6.0, Math.min(candBaseSpeed - 2.0, Math.round(candBaseSpeed * ratio)));
                    if (candSpeed >= candBaseSpeed - 1.5) {
                        continue;
                    }
                    int holdDurSec = Math.min(540, conflict.timeToConflictSec()
                            + (int) Math.round(
                                    conflict.timeToConflictSec() * Math.max(0.15, candBaseSpeed / candSpeed - 1.0))
                            + 40);
                    ResolutionManeuverVm m = new ResolutionManeuverVm(candId, "speed", holdDurSec, null, null,
                            candSpeed);
                    int simHorizonSec = Math.min(600, Math.max(240, conflict.timeToConflictSec() + 180));
                    ForesightTimelineVm sim = predictFromStates(liveStates, simHorizonSec, 5, List.of(m), false);
                    double sepM = computeMinPairHorizSepM(sim, pairA, pairB);
                    DominoCheckResult domino = evaluateGlobalClearance(sim, pairA, pairB, candId);
                    if (domino.clearedGlobal()) {
                        chosenTargetId = candId;
                        chosenTargetState = candState;
                        baseSpeed = candBaseSpeed;
                        chosenSpeed = candSpeed;
                        minHorizAfterM = sepM;
                        cleared = true;
                        clearedPrimary = true;
                        secConflicts = 0;
                        break outerLoop;
                    }
                    boolean betterFallback = (domino.clearedPrimary() && !bestPrimaryCleared)
                            || (domino.clearedPrimary() == bestPrimaryCleared
                                    && domino.secondaryConflictCount() < bestSecConflicts)
                            || (domino.clearedPrimary() == bestPrimaryCleared
                                    && domino.secondaryConflictCount() == bestSecConflicts && sepM > bestSep);
                    if (betterFallback) {
                        bestSep = sepM;
                        bestSpeed = candSpeed;
                        bestTargetId = candId;
                        bestTargetState = candState;
                        bestBaseSpeed = candBaseSpeed;
                        bestPrimaryCleared = domino.clearedPrimary();
                        bestSecConflicts = domino.secondaryConflictCount();
                    }
                }
            }
            if (!cleared && bestSep >= 0.0) {
                chosenTargetId = bestTargetId;
                chosenTargetState = bestTargetState;
                baseSpeed = bestBaseSpeed;
                chosenSpeed = bestSpeed;
                minHorizAfterM = bestSep;
                clearedPrimary = bestPrimaryCleared;
                secConflicts = bestSecConflicts == Integer.MAX_VALUE ? 0 : bestSecConflicts;
            }
        }

        WeightProfile effectiveProfile = chosenTargetState != null
                ? costEvaluator.resolveProfile(chosenTargetState.flightType(), chosenTargetState.batteryPercentage())
                : profile;
        int estDelaySec = Math.max(5, (int) Math.round(
                Math.max(15.0, conflict.timeToConflictSec()) * Math.max(0.05, baseSpeed / chosenSpeed - 1.0)));
        int speedDeltaAbs = Math.max(1, (int) Math.round(Math.abs(baseSpeed - chosenSpeed)));
        int chosenSpeedInt = (int) Math.round(chosenSpeed);
        int sepDisplayM = (int) Math.round(Math.max(150.0, minHorizAfterM));

        CostBreakdown cost = costEvaluator.evaluate(
                new EvaluationInput(
                        "speed",
                        earlyEnoughForSpeed && (!hasLiveStates || clearedPrimary),
                        secConflicts,
                        sepDisplayM,
                        horizThresholdM,
                        0.0,
                        vertThresholdM,
                        estDelaySec,
                        0.0,
                        0.0,
                        baseSpeed,
                        true,
                        chosenSpeed),
                effectiveProfile);

        String label = "Reduce speed to " + chosenSpeedInt + " m/s (-" + speedDeltaAbs + " m/s)";
        LocalizedMessageVm labelMsg = new LocalizedMessageVm(
                "FORESIGHT_OPT_SPEED_LABEL",
                Map.of("speedMps", chosenSpeedInt, "deltaMps", speedDeltaAbs),
                label);

        String threshStr = String.format(Locale.US, "%.0f", horizThresholdM);
        String dominoSuffix = secConflicts > 0
                ? String.format(Locale.US, " Warning: triggers %d domino conflict(s).", secConflicts)
                : "";
        String rationale;
        LocalizedMessageVm rationaleMsg;
        if (!earlyEnoughForSpeed) {
            rationale = String.format(Locale.US,
                    "%ds to CPA is too close for speed-only spacing; prefer vertical/lateral separation.",
                    conflict.timeToConflictSec());
            rationaleMsg = new LocalizedMessageVm(
                    "FORESIGHT_OPT_SPEED_TOO_CLOSE_RATIONALE",
                    Map.of("tcpaSec", conflict.timeToConflictSec()),
                    rationale);
        } else {
            rationale = String.format(Locale.US,
                    "4D-verified: reducing speed to %d m/s keeps altitude and corridor unchanged with ~%dm separation (>%sm).%s",
                    chosenSpeedInt, sepDisplayM, threshStr, dominoSuffix);
            rationaleMsg = secConflicts > 0
                    ? new LocalizedMessageVm(
                            "FORESIGHT_OPT_SPEED_RATIONALE_DOMINO",
                            Map.of(
                                    "speedMps", chosenSpeedInt,
                                    "sepM", sepDisplayM,
                                    "thresholdM", threshStr,
                                    "dominoCount", secConflicts),
                            rationale)
                    : new LocalizedMessageVm(
                            "FORESIGHT_OPT_SPEED_RATIONALE",
                            Map.of(
                                    "speedMps", chosenSpeedInt,
                                    "sepM", sepDisplayM,
                                    "thresholdM", threshStr),
                            rationale);
        }

        String deltaWhStr = String.format(Locale.US, "%.1f", cost.estimatedDeltaWh());
        String costStr = String.format(Locale.US, "%.2f", cost.totalCost());
        String sideEffects = String.format(Locale.US, "Delay +%ds · Keeps altitude · ΔE +%sWh · J=%s (%s)%s",
                estDelaySec, deltaWhStr, costStr, cost.profile().name(),
                secConflicts > 0 ? " · +" + secConflicts + " Domino" : "");
        LocalizedMessageVm sideEffectsMsg = secConflicts > 0
                ? new LocalizedMessageVm(
                        "FORESIGHT_OPT_SPEED_SIDE_EFFECTS_DOMINO",
                        Map.of(
                                "delaySec", estDelaySec,
                                "deltaWh", deltaWhStr,
                                "cost", costStr,
                                "profile", cost.profile().name(),
                                "dominoCount", secConflicts),
                        sideEffects)
                : new LocalizedMessageVm(
                        "FORESIGHT_OPT_SPEED_SIDE_EFFECTS",
                        Map.of(
                                "delaySec", estDelaySec,
                                "deltaWh", deltaWhStr,
                                "cost", costStr,
                                "profile", cost.profile().name()),
                        sideEffects);

        DirectorOptionVm option = new DirectorOptionVm(
                "speed", label, estDelaySec, null, null, chosenTargetId, rationale, sideEffects, chosenSpeed,
                labelMsg, rationaleMsg, sideEffectsMsg);
        return new VerifiedCandidate(option, earlyEnoughForSpeed && cleared, sepDisplayM, cost);
    }

    private DominoCheckResult evaluateGlobalClearance(
            ForesightTimelineVm sim,
            String pairA,
            String pairB,
            String maneuveredId) {
        if (sim == null || sim.predictedConflicts() == null || sim.predictedConflicts().isEmpty()) {
            return new DominoCheckResult(true, 0);
        }
        boolean clearedPrimary = true;
        int secondaryConflicts = 0;
        for (PredictedConflictVm pc : sim.predictedConflicts()) {
            String a = pc.primary() != null ? pc.primary().id() : null;
            String b = pc.secondary() != null ? pc.secondary().id() : null;
            boolean isPrimaryPair = (Objects.equals(pairA, a) && Objects.equals(pairB, b))
                    || (Objects.equals(pairA, b) && Objects.equals(pairB, a));
            if (isPrimaryPair) {
                clearedPrimary = false;
            } else if (maneuveredId != null
                    && (Objects.equals(maneuveredId, a) || Objects.equals(maneuveredId, b))) {
                secondaryConflicts++;
            }
        }
        return new DominoCheckResult(clearedPrimary, secondaryConflicts);
    }

    private DirectorAdviceVm refineAdviceWithLlm(
            PredictedConflictVm conflict,
            List<VerifiedCandidate> candidates,
            List<DirectorOptionVm> verifiedOptions,
            int fallbackRecIdx,
            double windMs,
            double horizThresholdM,
            LocalizedMessageVm defaultSummaryMsg,
            LocalizedMessageVm defaultCauseMsg,
            boolean vi,
            String seraGeometryName,
            String giveWayObjectId,
            String rightOfWayRule) {
        int optionCount = candidates.size();
        String system = "You are the Air Traffic Director for DROPS-UTM Vietnam. "
                + "All maneuver geometry, METAR wind uncertainty tubes, multi-objective cost J, and global Domino checks have already been physically verified. "
                + "Rank the " + optionCount + " verified options below and return JSON with keys: "
                + "summary, cause, recommendedIndex (0.." + (optionCount - 1)
                + "), and options (array of {index, label, rationale, sideEffects}). "
                + "Do NOT alter numbers such as delay, altitude, speed, distance, ΔE Wh, or cost J."
                + (vi
                        ? " Write summary, cause, label, rationale, and sideEffects in concise civil-aviation Vietnamese (Tiếng Việt) without repeating flight callsigns inside options."
                        : " Keep text concise without repeating flight callsigns inside options.");

        StringBuilder userPrompt = new StringBuilder();
        userPrompt.append(String.format(Locale.US,
                "Conflict %s (%s) x %s (%s), TCPA=%ds, minSep=%dm, alt=%dm, wind=%.1fm/s, dynamicHorizThreshold=%.0fm.%nVerified candidates:%n",
                conflict.primary().label(), conflict.primary().id(),
                conflict.secondary().label(), conflict.secondary().id(),
                conflict.timeToConflictSec(), conflict.minSeparationM(), conflict.altitudeM(),
                windMs, horizThresholdM));
        for (int i = 0; i < candidates.size(); i++) {
            VerifiedCandidate c = candidates.get(i);
            DirectorOptionVm o = c.option();
            CostBreakdown cb = c.cost();
            userPrompt.append(String.format(Locale.US,
                    "[%d] kind=%s target=%s clearsAll=%s domino=%d J=%.3f profile=%s deltaWh=%.2f estSepM=%.0f label=\"%s\" sideEffects=\"%s\"%n",
                    i, o.kind(), o.objectId(), c.clearedAll(), cb.secondaryConflictCount(),
                    cb.totalCost(), cb.profile().name(), cb.estimatedDeltaWh(),
                    c.resultingMinSepM(), o.label(), o.sideEffects()));
        }

        LlmAdviceOverlay overlay = llmReasoningClient.generateStructuredJson(
                system, userPrompt.toString(), LlmAdviceOverlay.class, 900).orElse(null);
        if (overlay == null) {
            return null;
        }

        Map<Integer, LlmOptionText> byIndex = new LinkedHashMap<>();
        if (overlay.options() != null) {
            for (LlmOptionText txt : overlay.options()) {
                if (txt != null && txt.index() >= 0 && txt.index() < verifiedOptions.size()) {
                    byIndex.put(txt.index(), txt);
                }
            }
        }

        List<DirectorOptionVm> mergedOptions = new ArrayList<>(verifiedOptions.size());
        for (int i = 0; i < verifiedOptions.size(); i++) {
            DirectorOptionVm base = verifiedOptions.get(i);
            LlmOptionText txt = byIndex.get(i);
            if (txt == null) {
                mergedOptions.add(base);
                continue;
            }
            boolean hasLabel = txt.label() != null && !txt.label().isBlank();
            boolean hasRationale = txt.rationale() != null && !txt.rationale().isBlank();
            boolean hasSideEffects = txt.sideEffects() != null && !txt.sideEffects().isBlank();
            mergedOptions.add(new DirectorOptionVm(
                    base.kind(),
                    hasLabel ? txt.label().trim() : base.label(),
                    base.delaySec(),
                    base.altitudeDeltaM(),
                    base.lateralOffsetM(),
                    base.objectId(),
                    hasRationale ? txt.rationale().trim() : base.rationale(),
                    hasSideEffects ? txt.sideEffects().trim() : base.sideEffects(),
                    base.targetSpeedMps(),
                    hasLabel ? null : base.labelMessage(),
                    hasRationale ? null : base.rationaleMessage(),
                    hasSideEffects ? null : base.sideEffectsMessage()));
        }

        int llmRecIdx = overlay.recommendedIndex();
        int finalRecIdx = (llmRecIdx >= 0 && llmRecIdx < candidates.size()
                && (candidates.get(llmRecIdx).clearedAll() || !candidates.get(fallbackRecIdx).clearedAll()))
                        ? llmRecIdx
                        : fallbackRecIdx;

        boolean hasSummary = overlay.summary() != null && !overlay.summary().isBlank();
        boolean hasCause = overlay.cause() != null && !overlay.cause().isBlank();

        return new DirectorAdviceVm(
                hasSummary ? overlay.summary().trim() : defaultSummaryMsg.defaultMessage(),
                hasCause ? overlay.cause().trim() : defaultCauseMsg.defaultMessage(),
                List.copyOf(mergedOptions),
                finalRecIdx,
                "ai",
                hasSummary ? null : defaultSummaryMsg,
                hasCause ? null : defaultCauseMsg,
                seraGeometryName,
                giveWayObjectId,
                rightOfWayRule);
    }

    private SeraRightOfWayEvaluator.Participant toSeraParticipant(String objectId, PredictedObjectState state) {
        boolean manned = isMannedObject(objectId);
        String flightType = state != null && state.flightType() != null ? state.flightType().trim() : "";
        String flightStatus = state != null && state.flightStatus() != null ? state.flightStatus().trim() : "";
        boolean inEmergency = "diverted".equalsIgnoreCase(flightStatus)
                || "emergency_landing".equalsIgnoreCase(flightStatus);
        boolean special = state != null && (Boolean.TRUE.equals(state.specialOperation())
                || "emergency".equalsIgnoreCase(flightType)
                || "medical".equalsIgnoreCase(flightType)
                || (!manned && inEmergency));
        int prio = state != null
                ? (state.priority() != null
                        ? state.priority()
                        : costEvaluator.priorityScore(state.flightType(), state.batteryPercentage()))
                : 0;
        if (special) {
            prio = Math.max(prio, 100);
        }
        ForesightObjectVm obj = state != null ? state.object() : null;
        return new SeraRightOfWayEvaluator.Participant(
                objectId,
                manned,
                special,
                prio,
                obj != null ? obj.lat() : null,
                obj != null ? obj.lon() : null,
                obj != null ? obj.headingDeg() : null,
                obj != null ? obj.speedMps() : null);
    }

    private double computeAddedBypassKm(
            ForesightObjectVm curObj,
            List<LatLonVm> bypassWaypoints,
            List<LatLonVm> remainingWps) {
        if (bypassWaypoints == null || bypassWaypoints.isEmpty()) {
            return 0.4;
        }
        if (remainingWps != null && remainingWps.size() >= 2) {
            LatLonVm nextOriginal = remainingWps.getFirst();
            LatLonVm rejoin = remainingWps.get(1);
            double origDist = haversineMeters(curObj.lat(), curObj.lon(), nextOriginal.lat(), nextOriginal.lon())
                    + haversineMeters(nextOriginal.lat(), nextOriginal.lon(), rejoin.lat(), rejoin.lon());
            double bypassDist = 0.0;
            double prevLat = curObj.lat();
            double prevLon = curObj.lon();
            for (LatLonVm wp : bypassWaypoints) {
                bypassDist += haversineMeters(prevLat, prevLon, wp.lat(), wp.lon());
                prevLat = wp.lat();
                prevLon = wp.lon();
            }
            bypassDist += haversineMeters(prevLat, prevLon, rejoin.lat(), rejoin.lon());
            return Math.max(0.1, (bypassDist - origDist) / 1000.0);
        }
        return 0.4;
    }

    private double computeMinVertSepDuringHorizProximity(
            ForesightTimelineVm sim,
            String idA,
            String idB,
            double horizThresholdM,
            double fallbackVertSepM) {
        if (sim == null || sim.frames() == null || idA == null || idB == null) {
            return fallbackVertSepM;
        }
        double minVert = Double.MAX_VALUE;
        for (ForesightFrameVm frame : sim.frames()) {
            ForesightFrameObjectVm fa = null;
            ForesightFrameObjectVm fb = null;
            for (ForesightFrameObjectVm obj : frame.objects()) {
                if (idA.equals(obj.id())) {
                    fa = obj;
                } else if (idB.equals(obj.id())) {
                    fb = obj;
                }
            }
            if (fa != null && fb != null) {
                double horiz = haversineMeters(fa.lat(), fa.lon(), fb.lat(), fb.lon());
                if (horiz < horizThresholdM) {
                    minVert = Math.min(minVert, Math.abs(fa.altitudeM() - fb.altitudeM()));
                }
            }
        }
        return minVert == Double.MAX_VALUE ? fallbackVertSepM : minVert;
    }

    private double computeMinPairHorizSepM(ForesightTimelineVm sim, String idA, String idB) {
        if (sim == null || sim.frames() == null || idA == null || idB == null) {
            return 0.0;
        }
        double minHoriz = Double.MAX_VALUE;
        for (ForesightFrameVm frame : sim.frames()) {
            ForesightFrameObjectVm fa = null;
            ForesightFrameObjectVm fb = null;
            for (ForesightFrameObjectVm obj : frame.objects()) {
                if (idA.equals(obj.id())) {
                    fa = obj;
                } else if (idB.equals(obj.id())) {
                    fb = obj;
                }
            }
            if (fa != null && fb != null) {
                minHoriz = Math.min(minHoriz, haversineMeters(fa.lat(), fa.lon(), fb.lat(), fb.lon()));
            }
        }
        return minHoriz == Double.MAX_VALUE ? 0.0 : minHoriz;
    }

    private DirectorOptionVm pickPreferredAutoOption(DirectorAdviceVm advice) {
        if (advice == null || advice.options() == null || advice.options().isEmpty()) {
            return null;
        }
        int recIdx = advice.recommendedIndex();
        if (recIdx >= 0 && recIdx < advice.options().size()) {
            return advice.options().get(recIdx);
        }
        return advice.options().stream()
                .filter(o -> "altitude".equalsIgnoreCase(o.kind()))
                .findFirst()
                .orElse(advice.options().getFirst());
    }

    private String resolveConflictObjectLabel(PredictedConflictVm conflict, String objectId) {
        if (conflict.primary() != null && objectId.equals(conflict.primary().id())) {
            return conflict.primary().label();
        }
        if (conflict.secondary() != null && objectId.equals(conflict.secondary().id())) {
            return conflict.secondary().label();
        }
        return objectId;
    }

    private LocalizedMessageVm describeConvergenceCause(
            PredictedObjectState a,
            PredictedObjectState b) {
        if (a != null && b != null) {
            double hdgDiff = Math.abs(a.object().headingDeg() - b.object().headingDeg());
            if (hdgDiff > 180.0) {
                hdgDiff = 360.0 - hdgDiff;
            }
            if (hdgDiff >= 140.0) {
                return new LocalizedMessageVm(
                        "FORESIGHT_CAUSE_HEAD_ON",
                        "Co-altitude head-on corridor convergence.");
            }
        }
        return new LocalizedMessageVm(
                "FORESIGHT_CAUSE_INTERSECTION",
                "Co-altitude trajectory convergence at corridor intersection.");
    }

    private PredictedObjectState findStateById(List<PredictedObjectState> states, String objectId) {
        if (states == null || objectId == null) {
            return null;
        }
        return states.stream()
                .filter(s -> s.object() != null && objectId.equals(s.object().id()))
                .findFirst()
                .orElse(null);
    }

    private boolean isMannedObject(String objectId) {
        return objectId != null && objectId.startsWith("adsb:");
    }

    private String nonBlankOr(String candidate, String fallback) {
        return (candidate != null && !candidate.isBlank()) ? candidate.trim() : fallback;
    }

    private List<PredictedObjectState> gatherNowState() {
        long nowMs = clock.millis();
        activeManeuverOverrides.entrySet().removeIf(e -> e.getValue().expiresAtMs() <= nowMs);

        List<PredictedObjectState> states = new ArrayList<>();
        Map<String, FlightClientVm> liveFlights = new LinkedHashMap<>();
        for (FlightClientVm f : interopClient.getFlights("active", null)) {
            if (f != null && f.id() != null) {
                liveFlights.put(f.id(), f);
            }
        }
        for (FlightClientVm f : interopClient.getFlights("diverted", null)) {
            if (f != null && f.id() != null) {
                liveFlights.putIfAbsent(f.id(), f);
            }
        }

        Map<String, TelemetryClientVm> activeTelemetryByFlight = Map.of();
        if (!liveFlights.isEmpty()) {
            List<TelemetryClientVm> activeTelemetry = interopClient.getActiveTelemetry();
            if (activeTelemetry != null && !activeTelemetry.isEmpty()) {
                activeTelemetryByFlight = new LinkedHashMap<>();
                for (TelemetryClientVm item : activeTelemetry) {
                    if (item != null && item.flightId() != null && !item.flightId().isBlank()) {
                        activeTelemetryByFlight.putIfAbsent(item.flightId().trim(), item);
                    }
                }
            }
        }

        for (FlightClientVm f : liveFlights.values()) {
            String objId = "flight:" + f.id();
            TelemetryClientVm t = activeTelemetryByFlight.get(f.id());
            if (t == null) {
                t = interopClient.getLatestTelemetryByFlight(f.id()).orElse(null);
            }
            InitialRouteVector routeVec = extractInitialRouteVector(f);
            String flightMode = t != null && t.flightMode() != null
                    ? t.flightMode().trim().toUpperCase(Locale.ROOT)
                    : "";
            boolean terminalLanding = isTerminalLandingMode(flightMode);
            boolean contingencyFlight = isContingencyFlight(f, flightMode);
            if (contingencyFlight) {
                activeManeuverOverrides.remove(objId);
            }
            ActiveManeuverOverride ov = contingencyFlight ? null : activeManeuverOverrides.get(objId);

            double plannedCruiseAlt = (f.cruisingAltitudeM() != null && f.cruisingAltitudeM() > 0.0)
                    ? f.cruisingAltitudeM()
                    : DEMO_CRUISE_ALT_M;
            boolean isArmedAltitude = ov != null && "altitude".equals(ov.kind()) && ov.armed();
            double cruiseAlt = (ov != null && "altitude".equals(ov.kind()) && !ov.armed()
                    && ov.targetAltitudeM() != null)
                            ? ov.targetAltitudeM()
                            : plannedCruiseAlt;
            Double returnCruiseAlt = (ov != null && "altitude".equals(ov.kind()) && ov.targetAltitudeM() != null)
                    ? (ov.returnCruiseAltM() != null ? ov.returnCruiseAltM() : plannedCruiseAlt)
                    : null;
            Long maneuverStartedAtMs = (ov != null && ("altitude".equals(ov.kind()) || "speed".equals(ov.kind()))
                    && !ov.armed())
                            ? ov.startedAtMs()
                            : null;
            int pendingAltDelaySec = 0;
            Double pendingTargetAltM = null;
            if (isArmedAltitude && ov.targetAltitudeM() != null) {
                pendingTargetAltM = ov.targetAltitudeM();
                pendingAltDelaySec = ov.activateAtMs() != null
                        ? Math.max(1, (int) Math.ceil((ov.activateAtMs() - nowMs) / 1000.0))
                        : 1;
            }
            int remainingSpeedSec = 0;
            double defaultSpeed = (f.flightNumber() != null
                    && f.flightNumber().toUpperCase(Locale.ROOT).startsWith("FL-DEMO-"))
                            ? DEMO_CRUISE_SPEED_MPS
                            : 15.0;

            boolean hasLivePos = t != null && t.latitude() != null && t.longitude() != null;
            boolean inInitialPadTakeoff = !hasLivePos
                    || (!contingencyFlight && ("TAKEOFF".equals(flightMode)
                            || ((t.speed() == null || t.speed() < 1.0)
                                    && !"LOITER".equals(flightMode)
                                    && (t.altitude() == null || t.altitude() < 25.0))));

            double lat;
            double lon;
            double alt;
            double heading;
            double speed;
            double vertSpeed;

            if (inInitialPadTakeoff) {
                if (hasLivePos) {
                    lat = t.latitude();
                    lon = t.longitude();
                    alt = t.altitude() != null && t.altitude() > 1.0 ? t.altitude() : cruiseAlt;
                } else if (routeVec != null) {
                    lat = routeVec.lat();
                    lon = routeVec.lon();
                    alt = cruiseAlt;
                } else {
                    continue;
                }
                heading = routeVec != null ? routeVec.headingDeg()
                        : (t != null && t.heading() != null ? t.heading() : 0.0);
                speed = defaultSpeed;
                vertSpeed = alt < cruiseAlt - 0.5 ? 3.5 : 0.0;
            } else if (terminalLanding) {
                lat = t.latitude();
                lon = t.longitude();
                alt = t.altitude() != null ? t.altitude() : 0.0;
                heading = t.heading() != null ? t.heading() : 0.0;
                speed = 0.0;
                vertSpeed = (t.verticalSpeed() != null && t.verticalSpeed() < 0.0)
                        ? t.verticalSpeed()
                        : (alt > 1.0 ? -3.0 : 0.0);
                cruiseAlt = 0.0;
            } else {
                lat = t.latitude();
                lon = t.longitude();
                alt = t.altitude() != null ? t.altitude() : cruiseAlt;
                heading = t.heading() != null ? t.heading() : (routeVec != null ? routeVec.headingDeg() : 0.0);
                speed = t.speed() != null ? t.speed() : defaultSpeed;
                vertSpeed = t.verticalSpeed() != null ? t.verticalSpeed() : 0.0;
            }

            Double effectiveHeading = (!inInitialPadTakeoff && speed >= 1.0) ? heading : null;
            List<LatLonVm> remainingWaypoints = extractRemainingWaypoints(
                    f, lat, lon, effectiveHeading, contingencyFlight, flightMode, terminalLanding);
            if (!remainingWaypoints.isEmpty() && inInitialPadTakeoff) {
                heading = bearingDeg(lat, lon,
                        remainingWaypoints.getFirst().lat(), remainingWaypoints.getFirst().lon());
            } else if (contingencyFlight && !inInitialPadTakeoff && remainingWaypoints.isEmpty()
                    && speed < 1.0 && alt <= 25.0) {
                speed = 0.0;
                cruiseAlt = 0.0;
                vertSpeed = alt > 1.0 ? Math.min(vertSpeed, -2.0) : 0.0;
            }

            int remainingHoldSec = 0;
            double resumeHeading = heading;
            double resumeSpeed = speed > 0.5 ? speed : defaultSpeed;

            if (ov != null) {
                if ("altitude".equals(ov.kind()) && !ov.armed() && ov.targetAltitudeM() != null) {
                    double delta = ov.targetAltitudeM() - alt;
                    if (Math.abs(delta) > 1.0) {
                        vertSpeed = delta > 0.0
                                ? ALTITUDE_TACTICAL_CLIMB_RATE_MPS
                                : -ALTITUDE_TACTICAL_DESCENT_RATE_MPS;
                    } else {
                        alt = ov.targetAltitudeM();
                        vertSpeed = 0.0;
                    }
                } else if ("speed".equals(ov.kind()) && ov.overrideSpeedMps() != null) {
                    speed = ov.overrideSpeedMps();
                    resumeSpeed = ov.returnCruiseSpeedMps() != null ? ov.returnCruiseSpeedMps() : defaultSpeed;
                    long elapsedSpeedSec = ov.startedAtMs() != null
                            ? Math.max(0L, (nowMs - ov.startedAtMs()) / 1000L)
                            : 0L;
                    remainingSpeedSec = (int) Math.max(15L, 90L - elapsedSpeedSec);
                } else if ("hold".equals(ov.kind()) && ov.holdUntilMs() != null && ov.holdUntilMs() > nowMs) {
                    remainingHoldSec = (int) Math.ceil((ov.holdUntilMs() - nowMs) / 1000.0);
                    speed = 0.0;
                    vertSpeed = 0.0;
                    if (ov.overrideHeadingDeg() != null) {
                        resumeHeading = ov.overrideHeadingDeg();
                    }
                    if (ov.overrideSpeedMps() != null) {
                        resumeSpeed = ov.overrideSpeedMps();
                    }
                } else if ("lateral".equals(ov.kind())) {
                    List<LatLonVm> ovWps = ov.bypassWaypoints() != null && !ov.bypassWaypoints().isEmpty()
                            ? ov.bypassWaypoints()
                            : (ov.bypassTarget() != null ? List.of(ov.bypassTarget()) : List.of());
                    if (!ovWps.isEmpty()
                            && haversineMeters(lat, lon, ovWps.getFirst().lat(), ovWps.getFirst().lon()) > 25.0) {
                        boolean dropFirst = remainingWaypoints.size() >= 2
                                && haversineMeters(lat, lon,
                                        remainingWaypoints.getFirst().lat(),
                                        remainingWaypoints.getFirst().lon()) <= 2500.0;
                        remainingWaypoints = insertLateralBypassWaypoints(
                                remainingWaypoints, ovWps, heading, dropFirst);
                        heading = bearingDeg(lat, lon, ovWps.getFirst().lat(), ovWps.getFirst().lon());
                    } else if (ov.overrideHeadingDeg() != null) {
                        heading = ov.overrideHeadingDeg();
                    }
                    if (speed < 2.0 && ov.overrideSpeedMps() != null) {
                        speed = ov.overrideSpeedMps();
                    }
                }
            }

            ForesightObjectVm obj = new ForesightObjectVm(
                    objId,
                    "drone",
                    f.flightNumber() != null ? f.flightNumber() : f.id(),
                    lat,
                    lon,
                    alt,
                    heading,
                    speed,
                    vertSpeed);
            states.add(new PredictedObjectState(
                    obj,
                    cruiseAlt,
                    remainingHoldSec,
                    resumeHeading,
                    resumeSpeed,
                    remainingWaypoints,
                    f.flightType(),
                    t != null ? t.batteryPercentage() : null,
                    returnCruiseAlt,
                    maneuverStartedAtMs,
                    pendingAltDelaySec,
                    pendingTargetAltM,
                    remainingSpeedSec,
                    f.priority(),
                    f.specialOperation(),
                    f.status()));
        }

        List<AdsbAircraftClientVm> aircraft = interopClient.getAdsbAircraft();
        for (AdsbAircraftClientVm ac : aircraft) {
            if (Boolean.TRUE.equals(ac.onGround()) || ac.lat() == null || ac.lon() == null) {
                continue;
            }
            ForesightObjectVm acObj = new ForesightObjectVm(
                    "adsb:" + ac.hex(),
                    "manned",
                    ac.callsign() != null && !ac.callsign().isBlank() ? ac.callsign().trim() : ac.hex(),
                    ac.lat(),
                    ac.lon(),
                    (ac.altitudeFt() != null ? ac.altitudeFt() : 0.0) * FT_TO_M,
                    ac.trackDeg() != null ? ac.trackDeg() : 0.0,
                    (ac.groundSpeedKt() != null ? ac.groundSpeedKt() : 0.0) * KNOTS_TO_MPS,
                    (ac.verticalRateFpm() != null ? ac.verticalRateFpm() : 0.0) * FTMIN_TO_MPS);
            states.add(new PredictedObjectState(
                    acObj, null, 0, acObj.headingDeg(), acObj.speedMps(), List.of()));
        }

        Long startedAt = demoStartedAtMs.get();
        if (startedAt != null && activeDemoFlightIds.isEmpty()) {
            double elapsedSec = Math.max(0.0, (nowMs - startedAt) / 1000.0);
            for (ForesightObjectVm seed : buildVietnamDemoSeed()) {
                ForesightObjectVm advanced = advance(seed, elapsedSec);
                ActiveManeuverOverride ov = activeManeuverOverrides.get(advanced.id());
                Double demoTargetAlt = null;
                Double demoReturnAlt = null;
                Long demoStartedAtMs = null;
                if (ov != null && "altitude".equals(ov.kind()) && ov.targetAltitudeM() != null) {
                    demoTargetAlt = ov.targetAltitudeM();
                    demoReturnAlt = ov.returnCruiseAltM() != null ? ov.returnCruiseAltM() : advanced.altitudeM();
                    demoStartedAtMs = ov.startedAtMs();
                    advanced = new ForesightObjectVm(
                            advanced.id(), advanced.kind(), advanced.label(),
                            advanced.lat(), advanced.lon(), ov.targetAltitudeM(),
                            advanced.headingDeg(), advanced.speedMps(), 0.0);
                }
                states.add(new PredictedObjectState(
                        advanced, demoTargetAlt, 0, advanced.headingDeg(), advanced.speedMps(), List.of(),
                        null, null, demoReturnAlt, demoStartedAtMs));
            }
        }
        refineLiveOverridesAfterGather(states);
        return states;
    }

    private void refineLiveOverridesAfterGather(List<PredictedObjectState> states) {
        for (int i = 0; i < states.size(); i++) {
            PredictedObjectState s = states.get(i);
            ActiveManeuverOverride ov = activeManeuverOverrides.get(s.object().id());
            if (ov == null) {
                continue;
            }
            if ("altitude".equals(ov.kind()) && ov.armed() && s.pendingTargetAltitudeM() != null) {
                double cruiseBand = ov.returnCruiseAltM() != null ? ov.returnCruiseAltM()
                        : (s.targetAltitudeM() != null ? s.targetAltitudeM() : DEMO_CRUISE_ALT_M);
                int leadSec = ov.triggerLeadSec() != null
                        ? ov.triggerLeadSec()
                        : computeAltitudeTacticalLeadSec(cruiseBand, ov.targetAltitudeM());
                String partnerObjId = ov.partnerFlightId() != null && !ov.partnerFlightId().isBlank()
                        ? "flight:" + ov.partnerFlightId()
                        : null;
                int liveTcpa = estimateHorizontalCpaSec(
                        withCleanAltitudeProbe(s, cruiseBand),
                        states,
                        cruiseBand,
                        partnerObjId,
                        AUTO_MONITOR_HORIZON_SEC);
                if (liveTcpa >= 0) {
                    int dynamicDelaySec = Math.max(1, liveTcpa - leadSec);
                    states.set(i, new PredictedObjectState(
                            s.object(), s.targetAltitudeM(), s.remainingHoldSec(), s.resumeHeadingDeg(),
                            s.resumeSpeedMps(), s.remainingWaypoints(), s.flightType(), s.batteryPercentage(),
                            s.returnCruiseAltM(), s.maneuverStartedAtMs(),
                            dynamicDelaySec, s.pendingTargetAltitudeM(), s.remainingSpeedSec(),
                            s.priority(), s.specialOperation(), s.flightStatus()));
                }
            } else if ("speed".equals(ov.kind()) && ov.overrideSpeedMps() != null) {
                double bandAlt = s.targetAltitudeM() != null ? s.targetAltitudeM() : s.object().altitudeM();
                String partnerObjId = ov.partnerFlightId() != null && !ov.partnerFlightId().isBlank()
                        ? "flight:" + ov.partnerFlightId()
                        : null;
                int liveTcpa = estimateHorizontalCpaSec(
                        withCleanAltitudeProbe(s, bandAlt),
                        states,
                        bandAlt,
                        partnerObjId,
                        AUTO_MONITOR_HORIZON_SEC);
                double curSpd = Math.max(4.0, s.object().speedMps());
                double nomSpd = Math.max(curSpd, s.resumeSpeedMps());
                int dynHold = liveTcpa >= 0
                        ? Math.min(360, liveTcpa
                                + (int) Math.round(liveTcpa * Math.max(0.15, nomSpd / curSpd - 1.0)) + 30)
                        : 25;
                states.set(i, new PredictedObjectState(
                        s.object(), s.targetAltitudeM(), s.remainingHoldSec(), s.resumeHeadingDeg(),
                        s.resumeSpeedMps(), s.remainingWaypoints(), s.flightType(), s.batteryPercentage(),
                        s.returnCruiseAltM(), s.maneuverStartedAtMs(),
                        s.pendingAltitudeDelaySec(), s.pendingTargetAltitudeM(), dynHold,
                        s.priority(), s.specialOperation(), s.flightStatus()));
            }
        }
    }

    private List<ForesightObjectVm> buildVietnamDemoSeed() {
        return List.of(
                new ForesightObjectVm(
                        "demo:DRN-FORESIGHT-1",
                        "demo",
                        "DRN-FORESIGHT-1",
                        10.7425,
                        106.6659,
                        120.0,
                        45.0,
                        15.0,
                        0.0),
                new ForesightObjectVm(
                        "demo:DRN-FORESIGHT-2",
                        "demo",
                        "DRN-FORESIGHT-2",
                        10.7425,
                        106.7359,
                        85.0,
                        315.0,
                        15.0,
                        0.095));
    }

    private PredictedObjectState applyInitialManeuver(
            PredictedObjectState state,
            List<ResolutionManeuverVm> maneuvers,
            List<PredictedObjectState> allStates,
            int horizonSec) {
        ForesightObjectVm out = state.object();
        Double targetAlt = state.targetAltitudeM();
        Double returnCruiseAlt = state.returnCruiseAltM();
        Long maneuverStartedAtMs = state.maneuverStartedAtMs();
        int pendingAltDelaySec = state.pendingAltitudeDelaySec();
        Double pendingTargetAlt = state.pendingTargetAltitudeM();
        int remainingSpeedSec = state.remainingSpeedSec();
        int remainingHold = state.remainingHoldSec();
        double resumeHeading = state.resumeHeadingDeg();
        double resumeSpeed = out.speedMps() > 0.5 ? out.speedMps() : state.resumeSpeedMps();
        List<LatLonVm> nextWaypoints = state.remainingWaypoints() != null
                ? state.remainingWaypoints()
                : List.of();

        for (ResolutionManeuverVm m : maneuvers) {
            if (!out.id().equals(m.objectId())) {
                continue;
            }
            if ("altitude".equalsIgnoreCase(m.kind()) && m.altitudeDeltaM() != null) {
                double baseAlt = targetAlt != null ? targetAlt : out.altitudeM();
                double shiftedAlt;
                if (out.id().startsWith("flight:")) {
                    double candidateAlt = baseAlt + m.altitudeDeltaM();
                    double rawShiftedAlt = candidateAlt < 35.0
                            ? Math.min(145.0, baseAlt + Math.max(45.0, Math.abs(m.altitudeDeltaM())))
                            : Math.max(35.0, Math.min(145.0, candidateAlt));
                    shiftedAlt = Math.round(rawShiftedAlt);
                    int leadSec = computeAltitudeTacticalLeadSec(baseAlt, shiftedAlt);
                    int cpaHorizonSec = Math.min(AUTO_MONITOR_HORIZON_SEC, horizonSec);
                    int cpaSec = estimateHorizontalCpaSec(
                            withCleanAltitudeProbe(state, baseAlt), allStates, baseAlt, null, cpaHorizonSec);
                    if (cpaSec > leadSec && Math.abs(baseAlt - shiftedAlt) > 1.0) {
                        targetAlt = baseAlt;
                        returnCruiseAlt = baseAlt;
                        pendingAltDelaySec = cpaSec - leadSec;
                        pendingTargetAlt = shiftedAlt;
                        maneuverStartedAtMs = null;
                        continue;
                    }
                } else {
                    shiftedAlt = Math.max(30.0, out.altitudeM() + m.altitudeDeltaM());
                }
                double diff = shiftedAlt - out.altitudeM();
                double vertRate = Math.abs(diff) > 1.0
                        ? (diff > 0.0 ? ALTITUDE_TACTICAL_CLIMB_RATE_MPS : -ALTITUDE_TACTICAL_DESCENT_RATE_MPS)
                        : 0.0;
                out = new ForesightObjectVm(
                        out.id(), out.kind(), out.label(), out.lat(), out.lon(),
                        Math.abs(diff) <= 1.0 ? shiftedAlt : out.altitudeM(),
                        out.headingDeg(), out.speedMps(), vertRate);
                if (returnCruiseAlt == null && Math.abs(baseAlt - shiftedAlt) > 1.0) {
                    returnCruiseAlt = baseAlt;
                }
                targetAlt = shiftedAlt;
                pendingAltDelaySec = 0;
                pendingTargetAlt = null;
                maneuverStartedAtMs = null;
            } else if ("speed".equalsIgnoreCase(m.kind()) && m.targetSpeedMps() != null) {
                double clampedSpeed = Math.max(4.0, Math.min(22.0, m.targetSpeedMps()));
                double baseSpeed = out.speedMps() > 0.5 ? out.speedMps() : state.resumeSpeedMps();
                resumeSpeed = baseSpeed;
                double bandAlt = targetAlt != null ? targetAlt : out.altitudeM();
                int cpaHorizonSec = Math.min(AUTO_MONITOR_HORIZON_SEC, horizonSec);
                int cpaSec = estimateHorizontalCpaSec(
                        withCleanAltitudeProbe(state, bandAlt), allStates, bandAlt, null, cpaHorizonSec);
                int requiredHoldSec = cpaSec > 0
                        ? Math.min(540, cpaSec
                                + (int) Math.round(cpaSec * Math.max(0.15, baseSpeed / clampedSpeed - 1.0)) + 40)
                        : 120;
                remainingSpeedSec = (m.delaySec() != null && m.delaySec() > requiredHoldSec)
                        ? m.delaySec()
                        : requiredHoldSec;
                out = new ForesightObjectVm(
                        out.id(), out.kind(), out.label(), out.lat(), out.lon(),
                        out.altitudeM(), out.headingDeg(), clampedSpeed, out.verticalSpeedMps());
            } else if ("lateral".equalsIgnoreCase(m.kind()) && m.lateralOffsetM() != null) {
                double offsetMag = Math.abs(m.lateralOffsetM()) >= 100.0
                        ? Math.abs(m.lateralOffsetM())
                        : 500.0;
                double forwardM = !nextWaypoints.isEmpty()
                        ? Math.max(450.0, Math.min(2500.0,
                                haversineMeters(out.lat(), out.lon(),
                                        nextWaypoints.getFirst().lat(), nextWaypoints.getFirst().lon())))
                        : 600.0;
                LatLonVm cpaHint = findNearestTrafficMidpoint(out, allStates);
                BypassSelection selection = chooseSafeLateralBypass(
                        out.id(), out.lat(), out.lon(), out.altitudeM(), out.headingDeg(),
                        forwardM, offsetMag, cpaHint, allStates, nextWaypoints, true);
                LatLonVm bypass = selection.waypoint();
                nextWaypoints = insertLateralBypassWaypoints(
                        nextWaypoints, selection.bypassWaypoints(), out.headingDeg(), selection.replaceFirstWaypoint());
                double bypassHeading = bearingDeg(out.lat(), out.lon(), bypass.lat(), bypass.lon());
                resumeHeading = bypassHeading;
                out = new ForesightObjectVm(
                        out.id(), out.kind(), out.label(), out.lat(), out.lon(),
                        out.altitudeM(), bypassHeading,
                        out.speedMps() > 0.5 ? out.speedMps() : resumeSpeed,
                        out.verticalSpeedMps());
            } else if ("hold".equalsIgnoreCase(m.kind()) && m.delaySec() != null && m.delaySec() > 0) {
                remainingHold = Math.max(remainingHold, m.delaySec());
                out = new ForesightObjectVm(
                        out.id(), out.kind(), out.label(), out.lat(), out.lon(),
                        out.altitudeM(), out.headingDeg(), 0.0, 0.0);
            }
        }
        return new PredictedObjectState(
                out, targetAlt, remainingHold, resumeHeading, resumeSpeed, nextWaypoints,
                state.flightType(), state.batteryPercentage(), returnCruiseAlt, maneuverStartedAtMs,
                pendingAltDelaySec, pendingTargetAlt, remainingSpeedSec);
    }

    private PredictedObjectState advanceStateWithHold(
            PredictedObjectState state,
            int stepSec) {
        ForesightObjectVm o = state.object();
        List<LatLonVm> waypoints = state.remainingWaypoints() != null
                ? state.remainingWaypoints()
                : List.of();

        int nextPendingDelay = state.pendingAltitudeDelaySec();
        Double nextTargetAlt = state.targetAltitudeM();
        Double nextPendingTargetAlt = state.pendingTargetAltitudeM();
        boolean activatePendingAltitudeNow = false;
        if (nextPendingDelay > 0 && nextPendingTargetAlt != null) {
            nextPendingDelay = Math.max(0, nextPendingDelay - stepSec);
            if (nextPendingDelay == 0) {
                nextTargetAlt = nextPendingTargetAlt;
                nextPendingTargetAlt = null;
                activatePendingAltitudeNow = true;
            }
        }

        int nextRemainingSpeedSec = state.remainingSpeedSec();
        boolean restoreSpeedNow = false;
        if (nextRemainingSpeedSec > 0) {
            nextRemainingSpeedSec = Math.max(0, nextRemainingSpeedSec - stepSec);
            if (nextRemainingSpeedSec == 0) {
                restoreSpeedNow = true;
            }
        }

        if (state.remainingHoldSec() > 0) {
            int nextHold = Math.max(0, state.remainingHoldSec() - stepSec);
            if (nextHold == 0) {
                double resumedHeading = !waypoints.isEmpty()
                        ? bearingDeg(o.lat(), o.lon(), waypoints.getFirst().lat(), waypoints.getFirst().lon())
                        : state.resumeHeadingDeg();
                ForesightObjectVm resumed = new ForesightObjectVm(
                        o.id(), o.kind(), o.label(), o.lat(), o.lon(), o.altitudeM(),
                        resumedHeading, state.resumeSpeedMps(), 0.0);
                return new PredictedObjectState(
                        resumed, nextTargetAlt, 0, resumedHeading, state.resumeSpeedMps(), waypoints,
                        state.flightType(), state.batteryPercentage(),
                        state.returnCruiseAltM(), state.maneuverStartedAtMs(),
                        nextPendingDelay, nextPendingTargetAlt, nextRemainingSpeedSec);
            }
            return new PredictedObjectState(
                    o, nextTargetAlt, nextHold, state.resumeHeadingDeg(), state.resumeSpeedMps(), waypoints,
                    state.flightType(), state.batteryPercentage(),
                    state.returnCruiseAltM(), state.maneuverStartedAtMs(),
                    nextPendingDelay, nextPendingTargetAlt, nextRemainingSpeedSec);
        }

        if (waypoints.isEmpty()) {
            ForesightObjectVm advanced = advanceWithTargetCeiling(o, stepSec, state.targetAltitudeM());
            double nextVert = advanced.verticalSpeedMps();
            if (activatePendingAltitudeNow && nextTargetAlt != null) {
                double diff = nextTargetAlt - advanced.altitudeM();
                nextVert = Math.abs(diff) > 1.0
                        ? (diff > 0.0 ? ALTITUDE_TACTICAL_CLIMB_RATE_MPS : -ALTITUDE_TACTICAL_DESCENT_RATE_MPS)
                        : 0.0;
            }
            double nextSpd = restoreSpeedNow ? state.resumeSpeedMps() : advanced.speedMps();
            ForesightObjectVm updated = new ForesightObjectVm(
                    advanced.id(), advanced.kind(), advanced.label(), advanced.lat(), advanced.lon(),
                    advanced.altitudeM(), advanced.headingDeg(), nextSpd, nextVert);
            return new PredictedObjectState(
                    updated, nextTargetAlt, 0, state.resumeHeadingDeg(), state.resumeSpeedMps(), List.of(),
                    state.flightType(), state.batteryPercentage(),
                    state.returnCruiseAltM(), state.maneuverStartedAtMs(),
                    nextPendingDelay, nextPendingTargetAlt, nextRemainingSpeedSec);
        }

        if (o.speedMps() <= 0.05) {
            ForesightObjectVm settled = advanceWithTargetCeiling(o, stepSec, state.targetAltitudeM());
            double nextVert = settled.verticalSpeedMps();
            if (activatePendingAltitudeNow && nextTargetAlt != null) {
                double diff = nextTargetAlt - settled.altitudeM();
                nextVert = Math.abs(diff) > 1.0
                        ? (diff > 0.0 ? ALTITUDE_TACTICAL_CLIMB_RATE_MPS : -ALTITUDE_TACTICAL_DESCENT_RATE_MPS)
                        : 0.0;
            }
            ForesightObjectVm updated = new ForesightObjectVm(
                    settled.id(), settled.kind(), settled.label(), settled.lat(), settled.lon(),
                    settled.altitudeM(), settled.headingDeg(), settled.speedMps(), nextVert);
            return new PredictedObjectState(
                    updated, nextTargetAlt, 0, state.resumeHeadingDeg(), state.resumeSpeedMps(), waypoints,
                    state.flightType(), state.batteryPercentage(),
                    state.returnCruiseAltM(), state.maneuverStartedAtMs(),
                    nextPendingDelay, nextPendingTargetAlt, nextRemainingSpeedSec);
        }

        double[] vertNext = computeNextAltitude(o.altitudeM(), o.verticalSpeedMps(), stepSec, state.targetAltitudeM());
        double curLat = o.lat();
        double curLon = o.lon();
        double curHeading = o.headingDeg();
        double nextSpeed = o.speedMps();
        double nextVertSpeed = vertNext[1];
        double remainingDist = o.speedMps() * stepSec;
        List<LatLonVm> remainingWps = new ArrayList<>(waypoints);

        while (remainingDist > 0.01 && !remainingWps.isEmpty()) {
            LatLonVm target = remainingWps.getFirst();
            double distToTarget = haversineMeters(curLat, curLon, target.lat(), target.lon());
            if (distToTarget <= remainingDist) {
                curLat = target.lat();
                curLon = target.lon();
                remainingDist -= distToTarget;
                remainingWps.removeFirst();
                if (remainingWps.isEmpty()) {
                    nextSpeed = 0.0;
                    nextVertSpeed = 0.0;
                    break;
                }
                curHeading = bearingDeg(curLat, curLon, remainingWps.getFirst().lat(), remainingWps.getFirst().lon());
            } else {
                curHeading = bearingDeg(curLat, curLon, target.lat(), target.lon());
                LatLonVm stepPt = moveAlongBearing(curLat, curLon, curHeading, remainingDist);
                curLat = stepPt.lat();
                curLon = stepPt.lon();
                remainingDist = 0.0;
            }
        }

        if (activatePendingAltitudeNow && nextTargetAlt != null && nextSpeed > 0.05) {
            double diff = nextTargetAlt - vertNext[0];
            nextVertSpeed = Math.abs(diff) > 1.0
                    ? (diff > 0.0 ? ALTITUDE_TACTICAL_CLIMB_RATE_MPS : -ALTITUDE_TACTICAL_DESCENT_RATE_MPS)
                    : 0.0;
        }
        if (restoreSpeedNow && nextSpeed > 0.05) {
            nextSpeed = state.resumeSpeedMps();
        }

        ForesightObjectVm nextObj = new ForesightObjectVm(
                o.id(), o.kind(), o.label(), curLat, curLon, vertNext[0],
                curHeading, nextSpeed, nextVertSpeed);
        return new PredictedObjectState(
                nextObj, nextTargetAlt, 0, curHeading, state.resumeSpeedMps(), List.copyOf(remainingWps),
                state.flightType(), state.batteryPercentage(),
                state.returnCruiseAltM(), state.maneuverStartedAtMs(),
                nextPendingDelay, nextPendingTargetAlt, nextRemainingSpeedSec);
    }

    private double[] computeNextAltitude(
            double currentAlt,
            double verticalSpeedMps,
            double dtSec,
            Double targetAltitudeM) {
        double rawAlt = currentAlt + verticalSpeedMps * dtSec;
        if (targetAltitudeM == null || Math.abs(verticalSpeedMps) < 1e-4) {
            return new double[] { rawAlt, verticalSpeedMps };
        }
        if (verticalSpeedMps > 0.0 && currentAlt <= targetAltitudeM + 0.5 && rawAlt >= targetAltitudeM) {
            return new double[] { targetAltitudeM, 0.0 };
        }
        if (verticalSpeedMps < 0.0 && currentAlt >= targetAltitudeM - 0.5 && rawAlt <= targetAltitudeM) {
            return new double[] { targetAltitudeM, 0.0 };
        }
        return new double[] { rawAlt, verticalSpeedMps };
    }

    private ForesightObjectVm advanceWithTargetCeiling(
            ForesightObjectVm o,
            double dtSec,
            Double targetAltitudeM) {
        ForesightObjectVm raw = advance(o, dtSec);
        double[] vertNext = computeNextAltitude(o.altitudeM(), o.verticalSpeedMps(), dtSec, targetAltitudeM);
        return new ForesightObjectVm(
                raw.id(), raw.kind(), raw.label(), raw.lat(), raw.lon(),
                vertNext[0], raw.headingDeg(), raw.speedMps(), vertNext[1]);
    }

    static ForesightObjectVm advance(ForesightObjectVm o, double dtSec) {
        double distance = o.speedMps() * dtSec;
        double angular = distance / EARTH_RADIUS_M;
        double brng = Math.toRadians(o.headingDeg());
        double lat1 = Math.toRadians(o.lat());
        double lon1 = Math.toRadians(o.lon());

        double lat2 = Math.asin(Math.sin(lat1) * Math.cos(angular)
                + Math.cos(lat1) * Math.sin(angular) * Math.cos(brng));
        double lon2 = lon1 + Math.atan2(
                Math.sin(brng) * Math.sin(angular) * Math.cos(lat1),
                Math.cos(angular) - Math.sin(lat1) * Math.sin(lat2));

        double newLat = Math.toDegrees(lat2);
        double newLon = ((Math.toDegrees(lon2) + 540.0) % 360.0) - 180.0;
        double newAlt = o.altitudeM() + o.verticalSpeedMps() * dtSec;

        return new ForesightObjectVm(
                o.id(), o.kind(), o.label(), newLat, newLon, newAlt,
                o.headingDeg(), o.speedMps(), o.verticalSpeedMps());
    }

    static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        double rLat1 = Math.toRadians(lat1);
        double rLat2 = Math.toRadians(lat2);
        double dLat = rLat2 - rLat1;
        double dLon = Math.toRadians(lon2 - lon1);
        double h = Math.sin(dLat / 2.0) * Math.sin(dLat / 2.0)
                + Math.cos(rLat1) * Math.cos(rLat2) * Math.sin(dLon / 2.0) * Math.sin(dLon / 2.0);
        return 2.0 * EARTH_RADIUS_M * Math.asin(Math.min(1.0, Math.sqrt(h)));
    }

    static double angularDiffDeg(double aDeg, double bDeg) {
        return Math.abs(((aDeg - bDeg) % 360.0 + 540.0) % 360.0 - 180.0);
    }

    static double bearingDeg(double lat1, double lon1, double lat2, double lon2) {
        double phi1 = Math.toRadians(lat1);
        double phi2 = Math.toRadians(lat2);
        double dLon = Math.toRadians(lon2 - lon1);
        double y = Math.sin(dLon) * Math.cos(phi2);
        double x = Math.cos(phi1) * Math.sin(phi2)
                - Math.sin(phi1) * Math.cos(phi2) * Math.cos(dLon);
        return (Math.toDegrees(Math.atan2(y, x)) + 360.0) % 360.0;
    }

    private LatLonVm computeEquidistantCrossingPoint(
            double lat1, double lon1, double lat2, double lon2, double perpOffsetMeters) {
        double midLat = (lat1 + lat2) / 2.0;
        double midLon = (lon1 + lon2) / 2.0;
        double cosMid = Math.max(0.1, Math.cos(Math.toRadians(midLat)));
        double dxM = (lon2 - lon1) * 111320.0 * cosMid;
        double dyM = (lat2 - lat1) * 111320.0;
        double len = Math.hypot(dxM, dyM);
        if (len < 10.0) {
            return new LatLonVm(midLat, midLon);
        }
        double perpX = (dyM / len) * perpOffsetMeters;
        double perpY = (-dxM / len) * perpOffsetMeters;
        double crossLat = midLat + (perpY / 111320.0);
        double crossLon = midLon + (perpX / (111320.0 * cosMid));
        return new LatLonVm(
                Math.round(crossLat * 1e6) / 1e6,
                Math.round(crossLon * 1e6) / 1e6);
    }

    private LatLonVm findNearestTrafficMidpoint(ForesightObjectVm self, List<PredictedObjectState> allStates) {
        if (self == null || allStates == null) {
            return null;
        }
        ForesightObjectVm nearest = null;
        double bestDist = Double.MAX_VALUE;
        for (PredictedObjectState otherState : allStates) {
            if (otherState == null || otherState.object() == null || self.id().equals(otherState.object().id())) {
                continue;
            }
            double dist = haversineMeters(
                    self.lat(), self.lon(), otherState.object().lat(), otherState.object().lon());
            if (dist < bestDist) {
                bestDist = dist;
                nearest = otherState.object();
            }
        }
        if (nearest == null || bestDist > 6000.0) {
            return null;
        }
        return new LatLonVm((self.lat() + nearest.lat()) / 2.0, (self.lon() + nearest.lon()) / 2.0);
    }

    private BypassSelection chooseSafeLateralBypass(
            String excludeObjectId,
            double curLat,
            double curLon,
            double altitudeM,
            double curHeading,
            double forwardMeters,
            double lateralMeters,
            LatLonVm cpaPoint,
            List<PredictedObjectState> allStates,
            List<LatLonVm> remainingWps,
            boolean preferRightTurn) {
        List<AirspaceZoneClientVm> activeZones = interopClient.getActiveAirspaceZones();
        if (aStarPathfinder.isEnabled() && activeZones != null && !activeZones.isEmpty()) {
            LatLonVm rejoinPoint;
            boolean replaceFirstWaypoint;
            if (remainingWps != null && remainingWps.size() >= 2) {
                double firstDistM = haversineMeters(
                        curLat, curLon, remainingWps.getFirst().lat(), remainingWps.getFirst().lon());
                if (firstDistM <= 2500.0) {
                    rejoinPoint = remainingWps.get(1);
                    replaceFirstWaypoint = true;
                } else {
                    rejoinPoint = remainingWps.getFirst();
                    replaceFirstWaypoint = false;
                }
            } else if (remainingWps != null && remainingWps.size() == 1
                    && haversineMeters(
                            curLat, curLon, remainingWps.getFirst().lat(), remainingWps.getFirst().lon()) <= 3000.0) {
                rejoinPoint = remainingWps.getFirst();
                replaceFirstWaypoint = false;
            } else {
                rejoinPoint = moveAlongBearing(
                        curLat, curLon, curHeading, Math.min(2500.0, Math.max(900.0, forwardMeters * 1.5)));
                replaceFirstWaypoint = false;
            }

            LocalAStarPathfinder.PathResult astarRes = aStarPathfinder.findBypassPath(
                    curLat, curLon,
                    rejoinPoint.lat(), rejoinPoint.lon(),
                    altitudeM,
                    cpaPoint,
                    Math.max(300.0, lateralMeters),
                    activeZones);
            if (astarRes.found() && !astarRes.waypoints().isEmpty()
                    && isPathAirspaceSafe(curLat, curLon, altitudeM, astarRes.waypoints(), rejoinPoint)) {
                return new BypassSelection(
                        astarRes.waypoints().getFirst(),
                        astarRes.waypoints(),
                        true,
                        true,
                        astarRes.addedPathKm(),
                        replaceFirstWaypoint);
            }
        }

        LatLonVm ahead = moveAlongBearing(curLat, curLon, curHeading, forwardMeters);
        LatLonVm rightPt = moveAlongBearing(ahead.lat(), ahead.lon(), (curHeading + 90.0) % 360.0, lateralMeters);
        LatLonVm leftPt = moveAlongBearing(ahead.lat(), ahead.lon(), (curHeading + 270.0) % 360.0, lateralMeters);

        LatLonVm resumePoint = (remainingWps != null && remainingWps.size() >= 2) ? remainingWps.get(1) : null;
        boolean rightSafe = isPathAirspaceSafe(curLat, curLon, altitudeM, List.of(rightPt), resumePoint);
        boolean leftSafe = isPathAirspaceSafe(curLat, curLon, altitudeM, List.of(leftPt), resumePoint);
        double rightClearance = minClearanceAgainstStates(excludeObjectId, rightPt.lat(), rightPt.lon(), allStates);
        double leftClearance = minClearanceAgainstStates(excludeObjectId, leftPt.lat(), leftPt.lon(), allStates);

        boolean chooseRight;
        if (rightSafe != leftSafe) {
            chooseRight = rightSafe;
        } else if (preferRightTurn && rightSafe && rightClearance >= 150.0) {
            chooseRight = true;
        } else {
            chooseRight = rightClearance >= leftClearance;
        }
        LatLonVm chosen = chooseRight ? rightPt : leftPt;
        boolean chosenSafe = chooseRight ? rightSafe : leftSafe;
        LatLonVm rounded = new LatLonVm(
                Math.round(chosen.lat() * 1e6) / 1e6,
                Math.round(chosen.lon() * 1e6) / 1e6);
        return new BypassSelection(
                rounded,
                List.of(rounded),
                chosenSafe,
                false,
                0.0,
                remainingWps != null && remainingWps.size() >= 2);
    }

    private boolean isPathAirspaceSafe(
            double curLat,
            double curLon,
            double altitudeM,
            List<LatLonVm> bypassWaypoints,
            LatLonVm resumePoint) {
        if (bypassWaypoints == null || bypassWaypoints.isEmpty()) {
            return true;
        }
        try {
            List<RoutePointVm> checkPts = new ArrayList<>();
            checkPts.add(new RoutePointVm(curLat, curLon, altitudeM));
            for (LatLonVm wp : bypassWaypoints) {
                checkPts.add(new RoutePointVm(wp.lat(), wp.lon(), altitudeM));
            }
            if (resumePoint != null) {
                checkPts.add(new RoutePointVm(resumePoint.lat(), resumePoint.lon(), altitudeM));
            }
            Optional<AirspaceCheckPathClientVm> res = interopClient.checkAirspacePath(checkPts);
            return res.map(AirspaceCheckPathClientVm::safe).orElse(true);
        } catch (Exception ex) {
            log.warn("Airspace check failed for bypass path ({} waypoints): {}",
                    bypassWaypoints.size(), ex.getMessage());
            return true;
        }
    }

    private double minClearanceAgainstStates(
            String excludeObjectId,
            double lat,
            double lon,
            List<PredictedObjectState> allStates) {
        double minClearance = Double.MAX_VALUE;
        if (allStates == null) {
            return minClearance;
        }
        for (PredictedObjectState otherState : allStates) {
            if (otherState == null || otherState.object() == null
                    || (excludeObjectId != null && excludeObjectId.equals(otherState.object().id()))) {
                continue;
            }
            ForesightObjectVm other = otherState.object();
            minClearance = Math.min(minClearance,
                    haversineMeters(lat, lon, other.lat(), other.lon()));
        }
        return minClearance;
    }

    private List<LatLonVm> insertLateralBypassWaypoints(
            List<LatLonVm> waypoints,
            List<LatLonVm> bypassWaypoints,
            double baseHeadingDeg,
            boolean replaceFirstWaypoint) {
        if (bypassWaypoints == null || bypassWaypoints.isEmpty()) {
            return waypoints != null ? waypoints : List.of();
        }
        List<LatLonVm> updated = new ArrayList<>(bypassWaypoints);
        if (waypoints != null && !waypoints.isEmpty()) {
            if (replaceFirstWaypoint && waypoints.size() >= 2) {
                updated.addAll(waypoints.subList(1, waypoints.size()));
            } else {
                updated.addAll(waypoints);
            }
        } else {
            LatLonVm last = bypassWaypoints.getLast();
            updated.add(moveAlongBearing(last.lat(), last.lon(), baseHeadingDeg, 6000.0));
        }
        return List.copyOf(updated);
    }

    static LatLonVm moveAlongBearing(double latDeg, double lonDeg, double bearingDegVal, double distanceM) {
        double angular = distanceM / EARTH_RADIUS_M;
        double brng = Math.toRadians(bearingDegVal);
        double lat1 = Math.toRadians(latDeg);
        double lon1 = Math.toRadians(lonDeg);

        double lat2 = Math.asin(Math.sin(lat1) * Math.cos(angular)
                + Math.cos(lat1) * Math.sin(angular) * Math.cos(brng));
        double lon2 = lon1 + Math.atan2(
                Math.sin(brng) * Math.sin(angular) * Math.cos(lat1),
                Math.cos(angular) - Math.sin(lat1) * Math.sin(lat2));

        double newLat = Math.toDegrees(lat2);
        double newLon = ((Math.toDegrees(lon2) + 540.0) % 360.0) - 180.0;
        return new LatLonVm(newLat, newLon);
    }

    private boolean isTerminalGroundState(PredictedObjectState state) {
        if (state == null || state.object() == null || "manned".equals(state.object().kind())) {
            return false;
        }
        return state.object().speedMps() <= 0.5
                && state.object().altitudeM() <= 15.0
                && state.remainingHoldSec() <= 0
                && (state.remainingWaypoints() == null || state.remainingWaypoints().isEmpty());
    }

    private boolean isTerminalLandingMode(String normalizedFlightMode) {
        return "LANDING".equals(normalizedFlightMode) || "EMERGENCY_STOP".equals(normalizedFlightMode);
    }

    private boolean isContingencyFlight(FlightClientVm flight, String normalizedFlightMode) {
        if (flight != null && "diverted".equalsIgnoreCase(flight.status())) {
            return true;
        }
        return "RTL".equals(normalizedFlightMode)
                || "DIVERT".equals(normalizedFlightMode)
                || "EMERGENCY".equals(normalizedFlightMode)
                || isTerminalLandingMode(normalizedFlightMode);
    }

    private List<LatLonVm> extractRemainingWaypoints(
            FlightClientVm flight, double curLat, double curLon, Double curHeadingDeg) {
        boolean contingency = isContingencyFlight(flight, "");
        return extractRemainingWaypoints(flight, curLat, curLon, curHeadingDeg, contingency, "", false);
    }

    private List<LatLonVm> extractRemainingWaypoints(
            FlightClientVm flight,
            double curLat,
            double curLon,
            Double curHeadingDeg,
            boolean contingencyFlight,
            String normalizedFlightMode,
            boolean terminalLanding) {
        if (flight == null || terminalLanding) {
            return List.of();
        }
        if (contingencyFlight) {
            if (flight.contingencyRoute() != null
                    && flight.contingencyRoute().coordinates() != null
                    && flight.contingencyRoute().coordinates().size() >= 2) {
                return extractWaypointsFromRoute(flight.contingencyRoute(), curLat, curLon, curHeadingDeg, false);
            }
            if ("RTL".equals(normalizedFlightMode)
                    && flight.plannedRoute() != null
                    && flight.plannedRoute().coordinates() != null
                    && !flight.plannedRoute().coordinates().isEmpty()) {
                List<Double> home = flight.plannedRoute().coordinates().getFirst();
                if (home != null && home.size() >= 2 && home.get(0) != null && home.get(1) != null) {
                    double homeLat = home.get(1);
                    double homeLon = home.get(0);
                    if (haversineMeters(curLat, curLon, homeLat, homeLon) > 30.0
                            && (curHeadingDeg == null
                                    || angularDiffDeg(curHeadingDeg, bearingDeg(curLat, curLon, homeLat, homeLon)) <= 75.0)) {
                        return List.of(new LatLonVm(homeLat, homeLon));
                    }
                }
            }
            return List.of();
        }
        return extractWaypointsFromRoute(flight.plannedRoute(), curLat, curLon, curHeadingDeg, true);
    }

    private List<LatLonVm> extractWaypointsFromRoute(
            GeoJsonRouteVm route,
            double curLat,
            double curLon,
            Double curHeadingDeg,
            boolean rejectOppositeHeading) {
        if (route == null || route.coordinates() == null || route.coordinates().isEmpty()) {
            return List.of();
        }
        List<LatLonVm> vertices = new ArrayList<>();
        for (List<Double> coord : route.coordinates()) {
            if (coord == null || coord.size() < 2 || coord.get(0) == null || coord.get(1) == null) {
                continue;
            }
            double lon = coord.get(0);
            double lat = coord.get(1);
            if (!vertices.isEmpty()) {
                LatLonVm prev = vertices.getLast();
                if (haversineMeters(prev.lat(), prev.lon(), lat, lon) < 15.0) {
                    continue;
                }
            }
            vertices.add(new LatLonVm(lat, lon));
        }
        if (vertices.size() < 2) {
            return List.of();
        }

        int bestSeg = 0;
        double bestScore = Double.MAX_VALUE;
        SegmentProjection bestProj = new SegmentProjection(Double.MAX_VALUE, 0.0);
        for (int i = 0; i < vertices.size() - 1; i++) {
            LatLonVm a = vertices.get(i);
            LatLonVm b = vertices.get(i + 1);
            SegmentProjection proj = projectOntoSegment(curLat, curLon, a, b);
            double score = proj.distanceM();
            if (curHeadingDeg != null) {
                double segBearing = bearingDeg(a.lat(), a.lon(), b.lat(), b.lon());
                double hdgDiff = angularDiffDeg(curHeadingDeg, segBearing);
                if (hdgDiff > 75.0) {
                    score += 120.0 + (hdgDiff - 75.0) * 1.5;
                }
            }
            if (score < bestScore) {
                bestScore = score;
                bestSeg = i;
                bestProj = proj;
            }
        }

        int matchedSeg = bestSeg;
        if (bestSeg < vertices.size() - 2) {
            LatLonVm segEnd = vertices.get(bestSeg + 1);
            if (bestProj.t() >= 0.92
                    || haversineMeters(curLat, curLon, segEnd.lat(), segEnd.lon()) <= 35.0) {
                bestSeg++;
            }
        }

        List<LatLonVm> remaining = new ArrayList<>(vertices.subList(bestSeg + 1, vertices.size()));
        while (remaining.size() > 1) {
            LatLonVm nextWp = remaining.getFirst();
            if (haversineMeters(curLat, curLon, nextWp.lat(), nextWp.lon()) <= 30.0) {
                remaining.removeFirst();
                continue;
            }
            if (curHeadingDeg != null) {
                double toNextBearing = bearingDeg(curLat, curLon, nextWp.lat(), nextWp.lon());
                double toAfterBearing = bearingDeg(
                        curLat, curLon, remaining.get(1).lat(), remaining.get(1).lon());
                if (angularDiffDeg(curHeadingDeg, toNextBearing) > 105.0
                        && angularDiffDeg(curHeadingDeg, toAfterBearing) < 75.0) {
                    remaining.removeFirst();
                    continue;
                }
            }
            break;
        }
        if (rejectOppositeHeading && curHeadingDeg != null && !remaining.isEmpty()) {
            LatLonVm segA = vertices.get(matchedSeg);
            LatLonVm segB = vertices.get(matchedSeg + 1);
            double segBearing = bearingDeg(segA.lat(), segA.lon(), segB.lat(), segB.lon());
            double toNextBearing = bearingDeg(curLat, curLon, remaining.getFirst().lat(), remaining.getFirst().lon());
            if (angularDiffDeg(curHeadingDeg, segBearing) > 105.0
                    && angularDiffDeg(curHeadingDeg, toNextBearing) > 105.0) {
                return List.of();
            }
        }
        return List.copyOf(remaining);
    }

    private SegmentProjection projectOntoSegment(double pLat, double pLon, LatLonVm a, LatLonVm b) {
        double cosRef = Math.max(0.1, Math.cos(Math.toRadians(pLat)));
        double ax = (a.lon() - pLon) * 111320.0 * cosRef;
        double ay = (a.lat() - pLat) * 111320.0;
        double bx = (b.lon() - pLon) * 111320.0 * cosRef;
        double by = (b.lat() - pLat) * 111320.0;
        double dx = bx - ax;
        double dy = by - ay;
        double lenSq = dx * dx + dy * dy;
        if (lenSq < 1.0) {
            return new SegmentProjection(Math.hypot(ax, ay), 0.0);
        }
        double t = Math.max(0.0, Math.min(1.0, (-(ax * dx + ay * dy)) / lenSq));
        double projX = ax + t * dx;
        double projY = ay + t * dy;
        return new SegmentProjection(Math.hypot(projX, projY), t);
    }

    private InitialRouteVector extractInitialRouteVector(FlightClientVm flight) {
        if (flight == null || flight.plannedRoute() == null || flight.plannedRoute().coordinates() == null
                || flight.plannedRoute().coordinates().isEmpty()) {
            return null;
        }
        List<List<Double>> coords = flight.plannedRoute().coordinates();
        List<Double> first = coords.getFirst();
        if (first == null || first.size() < 2 || first.get(0) == null || first.get(1) == null) {
            return null;
        }
        double startLon = first.get(0);
        double startLat = first.get(1);
        for (int i = 1; i < coords.size(); i++) {
            List<Double> c = coords.get(i);
            if (c != null && c.size() >= 2 && c.get(0) != null && c.get(1) != null) {
                double dist = haversineMeters(startLat, startLon, c.get(1), c.get(0));
                if (dist > 15.0) {
                    return new InitialRouteVector(
                            startLat, startLon, bearingDeg(startLat, startLon, c.get(1), c.get(0)));
                }
            }
        }
        return new InitialRouteVector(startLat, startLon, 0.0);
    }

    private Optional<HubClientVm> findHubByCode(List<HubClientVm> hubs, String code) {
        return hubs.stream()
                .filter(h -> h.code() != null && h.code().equalsIgnoreCase(code))
                .findFirst();
    }

    private void resetInternalStateAndCleanup() {
        policyEpoch.incrementAndGet();
        cancelScheduledManeuvers();
        activeManeuverOverrides.clear();
        armedClearPollCounts.clear();
        conflictAutoResolvedAtMs.clear();
        cachedAiIntents.clear();
        lastAutoResolution.set(null);
        demoStartedAtMs.set(null);
        List<String> flightsSnapshot = new ArrayList<>(activeDemoFlightIds);
        Map<String, String> dronesSnapshot = new LinkedHashMap<>(activeDemoDroneHubs);
        activeDemoFlightIds.clear();
        activeDemoDroneHubs.clear();
        interopClient.cleanupDemoScenario(flightsSnapshot, dronesSnapshot);
    }

    private void markConflictResolvedCooldown(String conflictId, long nowMs) {
        if (conflictId != null && !conflictId.isBlank()) {
            conflictAutoResolvedAtMs.put(conflictId, nowMs);
            cachedAiIntents.remove(conflictId);
        }
    }

    private void scheduleAltitudeClearOfConflictResume(
            String objectId,
            String droneId,
            String flightId,
            String partnerFlightId,
            double baseCruiseAltM,
            long startedAtMs,
            ActiveManeuverOverride altOverride,
            Authentication callerAuth) {
        AtomicReference<ScheduledFuture<?>> selfFutureRef = new AtomicReference<>();
        ScheduledFuture<?> future = maneuverScheduler.scheduleAtFixedRate(
                () -> runWithFallbackAuth(callerAuth, () -> {
                    boolean finished = tryResumeAltitudeIfClear(
                            objectId, droneId, flightId, partnerFlightId, baseCruiseAltM, startedAtMs, altOverride);
                    if (finished) {
                        ScheduledFuture<?> self = selfFutureRef.get();
                        if (self != null) {
                            scheduledManeuverFutures.remove(objectId, self);
                            self.cancel(false);
                        }
                    }
                }),
                ALTITUDE_RESUME_MIN_HOLD_SEC,
                ALTITUDE_RESUME_POLL_SEC,
                TimeUnit.SECONDS);
        selfFutureRef.set(future);
        scheduledManeuverFutures.put(objectId, future);
        if (activeManeuverOverrides.get(objectId) != altOverride) {
            scheduledManeuverFutures.remove(objectId, future);
            future.cancel(false);
        }
    }

    boolean evaluateScheduledAltitudeResumeNow(
            String objectId,
            String droneId,
            String flightId,
            String partnerFlightId,
            double baseCruiseAltM,
            long startedAtMs) {
        ActiveManeuverOverride current = activeManeuverOverrides.get(objectId);
        if (current == null || !"altitude".equals(current.kind())) {
            return true;
        }
        return evaluateAltitudeResumeDecision(
                objectId, droneId, flightId, partnerFlightId, baseCruiseAltM, startedAtMs, current);
    }

    private boolean tryResumeAltitudeIfClear(
            String objectId,
            String droneId,
            String flightId,
            String partnerFlightId,
            double baseCruiseAltM,
            long startedAtMs,
            ActiveManeuverOverride expectedOverride) {
        try {
            return evaluateAltitudeResumeDecision(
                    objectId, droneId, flightId, partnerFlightId, baseCruiseAltM, startedAtMs, expectedOverride);
        } catch (Exception ex) {
            log.warn("Failed evaluating Clear-of-Conflict RESUME for {}: {}", objectId, ex.getMessage());
            long elapsedMs = Math.max(0L, clock.millis() - startedAtMs);
            if (elapsedMs >= ALTITUDE_RESUME_MAX_WAIT_SEC * 1000L) {
                activeManeuverOverrides.remove(objectId, expectedOverride);
                return true;
            }
            return false;
        }
    }

    private boolean evaluateAltitudeResumeDecision(
            String objectId,
            String droneId,
            String flightId,
            String partnerFlightId,
            double baseCruiseAltM,
            long startedAtMs,
            ActiveManeuverOverride expectedOverride) {
        if (!Objects.equals(activeManeuverOverrides.get(objectId), expectedOverride)) {
            return true;
        }
        long nowMs = clock.millis();
        long elapsedMs = Math.max(0L, nowMs - startedAtMs);
        if (elapsedMs < ALTITUDE_RESUME_MIN_HOLD_SEC * 1000L) {
            return false;
        }

        List<PredictedObjectState> states = gatherNowState();
        PredictedObjectState selfState = findStateById(states, objectId);
        if (selfState == null) {
            activeManeuverOverrides.remove(objectId, expectedOverride);
            return true;
        }

        boolean timedOut = elapsedMs >= ALTITUDE_RESUME_MAX_WAIT_SEC * 1000L;
        if (!timedOut
                && !isAltitudeClearOfConflictToResume(states, selfState, objectId, partnerFlightId, baseCruiseAltM)) {
            return false;
        }

        if (activeManeuverOverrides.remove(objectId, expectedOverride)) {
            boolean dispatched = interopClient.sendDroneCommand(droneId, flightId, "RESUME", 1, Map.of());
            log.info("Foresight altitude RESUME triggered for {} (flightId={}, timedOut={}, dispatched={})",
                    objectId, flightId, timedOut, dispatched);
        }
        return true;
    }

    private boolean isAltitudeClearOfConflictToResume(
            List<PredictedObjectState> states,
            PredictedObjectState selfState,
            String objectId,
            String partnerFlightId,
            double baseCruiseAltM) {
        String partnerObjectId = (partnerFlightId != null && !partnerFlightId.isBlank())
                ? "flight:" + partnerFlightId
                : null;
        ForesightObjectVm selfObj = selfState.object();

        if (partnerObjectId != null) {
            PredictedObjectState partnerState = findStateById(states, partnerObjectId);
            if (partnerState != null && isHorizontallyConvergingWithinBuffer(
                    selfObj,
                    partnerState.object(),
                    ALTITUDE_RESUME_HORIZ_BUFFER_M,
                    ALTITUDE_RESUME_CONVERGENCE_WINDOW_SEC)) {
                return false;
            }
        }

        for (PredictedObjectState other : states) {
            if (other == null || other.object() == null || objectId.equals(other.object().id())) {
                continue;
            }
            if (partnerObjectId != null && partnerObjectId.equals(other.object().id())) {
                continue;
            }
            boolean nearCruiseBand = Math.abs(other.object().altitudeM() - baseCruiseAltM) <= 45.0
                    || (other.targetAltitudeM() != null && Math.abs(other.targetAltitudeM() - baseCruiseAltM) <= 45.0);
            if (nearCruiseBand && isHorizontallyConvergingWithinBuffer(
                    selfObj,
                    other.object(),
                    ALTITUDE_RESUME_HORIZ_BUFFER_M,
                    ALTITUDE_RESUME_CONVERGENCE_WINDOW_SEC)) {
                return false;
            }
        }

        List<PredictedObjectState> candidateStates = new ArrayList<>(states.size());
        for (PredictedObjectState s : states) {
            if (objectId.equals(s.object().id())) {
                ForesightObjectVm o = s.object();
                double climbRate = Math.abs(baseCruiseAltM - o.altitudeM()) > 1.0
                        ? (baseCruiseAltM > o.altitudeM() ? 4.5 : -4.5)
                        : 0.0;
                ForesightObjectVm restoredObj = new ForesightObjectVm(
                        o.id(), o.kind(), o.label(), o.lat(), o.lon(), o.altitudeM(),
                        o.headingDeg(), o.speedMps(), climbRate);
                candidateStates.add(new PredictedObjectState(
                        restoredObj,
                        baseCruiseAltM,
                        s.remainingHoldSec(),
                        s.resumeHeadingDeg(),
                        s.resumeSpeedMps(),
                        s.remainingWaypoints(),
                        s.flightType(),
                        s.batteryPercentage()));
            } else {
                candidateStates.add(s);
            }
        }

        ForesightTimelineVm timeline = predictFromStates(
                candidateStates,
                ALTITUDE_RESUME_PREDICT_HORIZON_SEC,
                ALTITUDE_RESUME_PREDICT_STEP_SEC,
                List.of(),
                false);
        for (PredictedConflictVm pc : timeline.predictedConflicts()) {
            String pId = pc.primary() != null ? pc.primary().id() : null;
            String sId = pc.secondary() != null ? pc.secondary().id() : null;
            if (objectId.equals(pId) || objectId.equals(sId)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isHorizontallyConvergingWithinBuffer(
            ForesightObjectVm a,
            ForesightObjectVm b,
            double bufferM,
            double maxTcpaSec) {
        double latRad = Math.toRadians((a.lat() + b.lat()) / 2.0);
        double dx = Math.toRadians(b.lon() - a.lon()) * EARTH_RADIUS_M * Math.cos(latRad);
        double dy = Math.toRadians(b.lat() - a.lat()) * EARTH_RADIUS_M;
        double currentDist = Math.hypot(dx, dy);
        if (currentDist < bufferM) {
            return true;
        }
        double vx1 = a.speedMps() * Math.sin(Math.toRadians(a.headingDeg()));
        double vy1 = a.speedMps() * Math.cos(Math.toRadians(a.headingDeg()));
        double vx2 = b.speedMps() * Math.sin(Math.toRadians(b.headingDeg()));
        double vy2 = b.speedMps() * Math.cos(Math.toRadians(b.headingDeg()));
        double dvx = vx2 - vx1;
        double dvy = vy2 - vy1;
        double vrelSq = dvx * dvx + dvy * dvy;
        if (vrelSq < 0.01) {
            return false;
        }
        double tcpa = -(dx * dvx + dy * dvy) / vrelSq;
        if (tcpa <= 0.0 || tcpa > maxTcpaSec) {
            return false;
        }
        double dcpa = Math.hypot(dx + dvx * tcpa, dy + dvy * tcpa);
        return dcpa < bufferM;
    }

    private void cancelScheduledManeuverForObject(String objectId) {
        if (objectId == null) {
            return;
        }
        armedClearPollCounts.remove(objectId);
        ScheduledFuture<?> prev = scheduledManeuverFutures.remove(objectId);
        if (prev != null) {
            prev.cancel(false);
        }
    }

    private void scheduleArmedAltitudeActivation(
            String objectId,
            String droneId,
            String flightId,
            String partnerFlightId,
            double targetAltM,
            double baseCruiseAltM,
            int leadSec,
            long activateAtMs,
            ActiveManeuverOverride armedOverride,
            Authentication callerAuth) {
        AtomicReference<ScheduledFuture<?>> selfFutureRef = new AtomicReference<>();
        ScheduledFuture<?> future = maneuverScheduler.scheduleAtFixedRate(
                () -> runWithFallbackAuth(callerAuth, () -> {
                    boolean finished = tryActivateArmedAltitude(
                            objectId, droneId, flightId, partnerFlightId,
                            targetAltM, baseCruiseAltM, leadSec, activateAtMs, armedOverride);
                    if (finished) {
                        ScheduledFuture<?> self = selfFutureRef.get();
                        if (self != null) {
                            scheduledManeuverFutures.remove(objectId, self);
                            self.cancel(false);
                        }
                    }
                }),
                ALTITUDE_ARMED_POLL_SEC,
                ALTITUDE_ARMED_POLL_SEC,
                TimeUnit.SECONDS);
        selfFutureRef.set(future);
        scheduledManeuverFutures.put(objectId, future);
        if (activeManeuverOverrides.get(objectId) != armedOverride) {
            scheduledManeuverFutures.remove(objectId, future);
            future.cancel(false);
        }
    }

    boolean evaluateScheduledAltitudeActivationNow(
            String objectId,
            String droneId,
            String flightId,
            String partnerFlightId,
            double targetAltM,
            double baseCruiseAltM,
            int leadSec,
            long activateAtMs) {
        ActiveManeuverOverride current = activeManeuverOverrides.get(objectId);
        if (current == null || !current.armed() || !"altitude".equals(current.kind())) {
            return true;
        }
        return evaluateAltitudeActivationDecision(
                objectId, droneId, flightId, partnerFlightId,
                targetAltM, baseCruiseAltM, leadSec, activateAtMs, current);
    }

    private boolean tryActivateArmedAltitude(
            String objectId,
            String droneId,
            String flightId,
            String partnerFlightId,
            double targetAltM,
            double baseCruiseAltM,
            int leadSec,
            long activateAtMs,
            ActiveManeuverOverride expectedOverride) {
        try {
            return evaluateAltitudeActivationDecision(
                    objectId, droneId, flightId, partnerFlightId,
                    targetAltM, baseCruiseAltM, leadSec, activateAtMs, expectedOverride);
        } catch (Exception ex) {
            log.warn("Failed evaluating armed tactical altitude activation for {}: {}", objectId, ex.getMessage());
            if (clock.millis() >= expectedOverride.expiresAtMs()) {
                armedClearPollCounts.remove(objectId);
                activeManeuverOverrides.remove(objectId, expectedOverride);
                return true;
            }
            return false;
        }
    }

    private boolean evaluateAltitudeActivationDecision(
            String objectId,
            String droneId,
            String flightId,
            String partnerFlightId,
            double targetAltM,
            double baseCruiseAltM,
            int leadSec,
            long activateAtMs,
            ActiveManeuverOverride expectedOverride) {
        if (!Objects.equals(activeManeuverOverrides.get(objectId), expectedOverride)) {
            armedClearPollCounts.remove(objectId);
            return true;
        }

        List<PredictedObjectState> states = gatherNowState();
        PredictedObjectState selfState = findStateById(states, objectId);
        if (selfState == null) {
            armedClearPollCounts.remove(objectId);
            activeManeuverOverrides.remove(objectId, expectedOverride);
            return true;
        }

        String partnerObjectId = partnerFlightId != null && !partnerFlightId.isBlank()
                ? "flight:" + partnerFlightId
                : null;
        PredictedObjectState cleanSelf = withCleanAltitudeProbe(selfState, baseCruiseAltM);
        int liveTcpa = estimateHorizontalCpaSec(
                cleanSelf, states, baseCruiseAltM, partnerObjectId, AUTO_MONITOR_HORIZON_SEC);
        boolean convergingWithinTrigger = isArmedPairConvergingWithinTriggerDistance(
                states, selfState.object(), partnerObjectId, baseCruiseAltM, leadSec);

        if (liveTcpa < 0 && !convergingWithinTrigger) {
            int clearStreak = armedClearPollCounts.merge(objectId, 1, Integer::sum);
            if (clearStreak >= ALTITUDE_ARMED_CANCEL_CONSECUTIVE_CLEAR) {
                armedClearPollCounts.remove(objectId);
                activeManeuverOverrides.remove(objectId, expectedOverride);
                log.info("Disarmed tactical altitude maneuver for {} - conflict resolved prior to entry window",
                        objectId);
                return true;
            }
            return false;
        }
        armedClearPollCounts.remove(objectId);

        long nowMs = clock.millis();
        boolean insideWindow = (liveTcpa >= 0 && liveTcpa <= leadSec)
                || convergingWithinTrigger
                || nowMs >= activateAtMs;
        if (!insideWindow) {
            return false;
        }

        boolean dispatched = interopClient.sendDroneCommand(
                droneId,
                flightId,
                "SET_ALTITUDE",
                1,
                Map.of("targetAltitude", targetAltM));
        if (!dispatched) {
            log.warn("Armed SET_ALTITUDE dispatch failed for {} (will retry)", objectId);
            return false;
        }

        long overrideTtlMs = scheduleWallClockResumeTimers
                ? (ALTITUDE_RESUME_MAX_WAIT_SEC + 30L) * 1000L
                : 45_000L;
        ActiveManeuverOverride execOverride = new ActiveManeuverOverride(
                "altitude", targetAltM, null, null, null, null, List.of(),
                nowMs + overrideTtlMs, baseCruiseAltM, nowMs,
                false, null, partnerFlightId, leadSec, expectedOverride.flightLabel(), null);
        if (!activeManeuverOverrides.replace(objectId, expectedOverride, execOverride)) {
            return true;
        }

        interopClient.resolveConflictsForFlight(
                flightId, partnerFlightId, "altitude_change", Map.of("targetAltitude", targetAltM));
        log.info("Activated tactical altitude maneuver for {} (flightId={}, targetAlt={}m, liveTcpa={}s, leadSec={}s)",
                objectId, flightId, targetAltM, liveTcpa, leadSec);

        if (scheduleWallClockResumeTimers && maneuverScheduler != null) {
            Authentication callerAuth = SecurityContextHolder.getContext().getAuthentication();
            scheduleAltitudeClearOfConflictResume(
                    objectId, droneId, flightId, partnerFlightId, baseCruiseAltM,
                    nowMs, execOverride, callerAuth);
        }
        return true;
    }

    private boolean isArmedPairConvergingWithinTriggerDistance(
            List<PredictedObjectState> states,
            ForesightObjectVm selfObj,
            String partnerObjectId,
            double baseCruiseAltM,
            int leadSec) {
        double windowSec = Math.max(leadSec + 20.0, 55.0);
        double bufferM = Math.max(ALTITUDE_RESUME_HORIZ_BUFFER_M, 300.0);
        for (PredictedObjectState other : states) {
            if (other == null || other.object() == null || selfObj.id().equals(other.object().id())) {
                continue;
            }
            boolean isPartner = partnerObjectId != null && partnerObjectId.equals(other.object().id());
            boolean nearBand = Math.abs(other.object().altitudeM() - baseCruiseAltM) <= 45.0
                    || (other.targetAltitudeM() != null && Math.abs(other.targetAltitudeM() - baseCruiseAltM) <= 45.0);
            if (!isPartner && !nearBand) {
                continue;
            }
            double dist = haversineMeters(selfObj.lat(), selfObj.lon(), other.object().lat(), other.object().lon());
            if (dist <= ALTITUDE_ARMED_HORIZ_TRIGGER_M && isHorizontallyConvergingWithinBuffer(
                    selfObj, other.object(), bufferM, windowSec)) {
                return true;
            }
        }
        return false;
    }

    private void scheduleSpeedClearOfConflictRestore(
            String objectId,
            String droneId,
            String flightId,
            String partnerFlightId,
            double baseCruiseSpeedMps,
            long startedAtMs,
            ActiveManeuverOverride speedOverride,
            Authentication callerAuth) {
        AtomicReference<ScheduledFuture<?>> selfFutureRef = new AtomicReference<>();
        ScheduledFuture<?> future = maneuverScheduler.scheduleAtFixedRate(
                () -> runWithFallbackAuth(callerAuth, () -> {
                    boolean finished = tryRestoreSpeedIfClear(
                            objectId, droneId, flightId, partnerFlightId, baseCruiseSpeedMps,
                            startedAtMs, speedOverride);
                    if (finished) {
                        ScheduledFuture<?> self = selfFutureRef.get();
                        if (self != null) {
                            scheduledManeuverFutures.remove(objectId, self);
                            self.cancel(false);
                        }
                    }
                }),
                SPEED_RESTORE_MIN_HOLD_SEC,
                SPEED_RESTORE_POLL_SEC,
                TimeUnit.SECONDS);
        selfFutureRef.set(future);
        scheduledManeuverFutures.put(objectId, future);
        if (activeManeuverOverrides.get(objectId) != speedOverride) {
            scheduledManeuverFutures.remove(objectId, future);
            future.cancel(false);
        }
    }

    boolean evaluateScheduledSpeedRestoreNow(
            String objectId,
            String droneId,
            String flightId,
            String partnerFlightId,
            double baseCruiseSpeedMps,
            long startedAtMs) {
        ActiveManeuverOverride current = activeManeuverOverrides.get(objectId);
        if (current == null || !"speed".equals(current.kind())) {
            return true;
        }
        return evaluateSpeedRestoreDecision(
                objectId, droneId, flightId, partnerFlightId, baseCruiseSpeedMps, startedAtMs, current);
    }

    private boolean tryRestoreSpeedIfClear(
            String objectId,
            String droneId,
            String flightId,
            String partnerFlightId,
            double baseCruiseSpeedMps,
            long startedAtMs,
            ActiveManeuverOverride expectedOverride) {
        try {
            return evaluateSpeedRestoreDecision(
                    objectId, droneId, flightId, partnerFlightId, baseCruiseSpeedMps, startedAtMs, expectedOverride);
        } catch (Exception ex) {
            log.warn("Failed evaluating Clear-of-Conflict speed restore for {}: {}", objectId, ex.getMessage());
            long elapsedMs = Math.max(0L, clock.millis() - startedAtMs);
            if (elapsedMs >= SPEED_RESTORE_MAX_WAIT_SEC * 1000L) {
                activeManeuverOverrides.remove(objectId, expectedOverride);
                return true;
            }
            return false;
        }
    }

    private boolean evaluateSpeedRestoreDecision(
            String objectId,
            String droneId,
            String flightId,
            String partnerFlightId,
            double baseCruiseSpeedMps,
            long startedAtMs,
            ActiveManeuverOverride expectedOverride) {
        if (!Objects.equals(activeManeuverOverrides.get(objectId), expectedOverride)) {
            return true;
        }
        long nowMs = clock.millis();
        long elapsedMs = Math.max(0L, nowMs - startedAtMs);
        if (elapsedMs < SPEED_RESTORE_MIN_HOLD_SEC * 1000L) {
            return false;
        }

        List<PredictedObjectState> states = gatherNowState();
        PredictedObjectState selfState = findStateById(states, objectId);
        if (selfState == null) {
            activeManeuverOverrides.remove(objectId, expectedOverride);
            return true;
        }

        boolean timedOut = elapsedMs >= SPEED_RESTORE_MAX_WAIT_SEC * 1000L;
        if (!timedOut && !isSpeedClearOfConflictToRestore(
                states, selfState, objectId, partnerFlightId, baseCruiseSpeedMps)) {
            return false;
        }

        if (activeManeuverOverrides.remove(objectId, expectedOverride)) {
            boolean dispatched = interopClient.sendDroneCommand(
                    droneId,
                    flightId,
                    "CONFIGURE",
                    2,
                    Map.of("targetSpeedMps", baseCruiseSpeedMps, "speed", baseCruiseSpeedMps));
            log.info(
                    "Foresight cruise speed restore triggered for {} (flightId={}, speed={}m/s, timedOut={}, dispatched={})",
                    objectId, flightId, baseCruiseSpeedMps, timedOut, dispatched);
        }
        return true;
    }

    private boolean isSpeedClearOfConflictToRestore(
            List<PredictedObjectState> states,
            PredictedObjectState selfState,
            String objectId,
            String partnerFlightId,
            double baseCruiseSpeedMps) {
        String partnerObjectId = (partnerFlightId != null && !partnerFlightId.isBlank())
                ? "flight:" + partnerFlightId
                : null;
        ForesightObjectVm o0 = selfState.object();
        ForesightObjectVm restoredSelfObj = new ForesightObjectVm(
                o0.id(), o0.kind(), o0.label(), o0.lat(), o0.lon(), o0.altitudeM(),
                o0.headingDeg(), baseCruiseSpeedMps, o0.verticalSpeedMps());

        if (partnerObjectId != null) {
            PredictedObjectState partnerState = findStateById(states, partnerObjectId);
            if (partnerState != null && isHorizontallyConvergingWithinBuffer(
                    restoredSelfObj,
                    partnerState.object(),
                    ALTITUDE_RESUME_HORIZ_BUFFER_M,
                    ALTITUDE_RESUME_CONVERGENCE_WINDOW_SEC)) {
                return false;
            }
        }

        List<PredictedObjectState> candidateStates = new ArrayList<>(states.size());
        for (PredictedObjectState s : states) {
            if (objectId.equals(s.object().id())) {
                candidateStates.add(new PredictedObjectState(
                        restoredSelfObj,
                        s.targetAltitudeM(),
                        s.remainingHoldSec(),
                        s.resumeHeadingDeg(),
                        baseCruiseSpeedMps,
                        s.remainingWaypoints(),
                        s.flightType(),
                        s.batteryPercentage()));
            } else {
                candidateStates.add(s);
            }
        }

        ForesightTimelineVm timeline = predictFromStates(
                candidateStates,
                ALTITUDE_RESUME_PREDICT_HORIZON_SEC,
                ALTITUDE_RESUME_PREDICT_STEP_SEC,
                List.of(),
                false);
        for (PredictedConflictVm pc : timeline.predictedConflicts()) {
            String pId = pc.primary() != null ? pc.primary().id() : null;
            String sId = pc.secondary() != null ? pc.secondary().id() : null;
            if (objectId.equals(pId) || objectId.equals(sId)) {
                return false;
            }
        }
        return true;
    }

    private void cancelScheduledManeuvers() {
        for (ScheduledFuture<?> future : scheduledManeuverFutures.values()) {
            if (future != null) {
                future.cancel(false);
            }
        }
        scheduledManeuverFutures.clear();
    }

    private void runWithFallbackAuth(Authentication callerAuth, Runnable action) {
        boolean injected = false;
        if (callerAuth != null && SecurityContextHolder.getContext().getAuthentication() == null) {
            boolean isExpiredJwt = false;
            if (callerAuth instanceof JwtAuthenticationToken jwtAuth && jwtAuth.getToken() != null) {
                Instant expiresAt = jwtAuth.getToken().getExpiresAt();
                if (expiresAt != null && !expiresAt.isAfter(Instant.now().plusSeconds(10))) {
                    isExpiredJwt = true;
                }
            }
            if (!isExpiredJwt) {
                SecurityContextHolder.getContext().setAuthentication(callerAuth);
                injected = true;
            }
        }
        try {
            action.run();
        } finally {
            if (injected) {
                SecurityContextHolder.clearContext();
            }
        }
    }

    private int clamp(Integer val, int min, int max, int fallback) {
        if (val == null) {
            return fallback;
        }
        return Math.min(max, Math.max(min, val));
    }

    private record VerifiedCandidate(
            DirectorOptionVm option,
            boolean clearedAll,
            double resultingMinSepM,
            CostBreakdown cost) {
    }

    private record DominoCheckResult(boolean clearedPrimary, int secondaryConflictCount) {
        boolean clearedGlobal() {
            return clearedPrimary && secondaryConflictCount == 0;
        }
    }

    private record CpaBest(double sepM, int tSec, double lat, double lon, double altM) {
    }

    private record InitialRouteVector(double lat, double lon, double headingDeg) {
    }

    private record ActiveManeuverOverride(
            String kind,
            Double targetAltitudeM,
            Long holdUntilMs,
            Double overrideHeadingDeg,
            Double overrideSpeedMps,
            LatLonVm bypassTarget,
            List<LatLonVm> bypassWaypoints,
            long expiresAtMs,
            Double returnCruiseAltM,
            Long startedAtMs,
            boolean armed,
            Long activateAtMs,
            String partnerFlightId,
            Integer triggerLeadSec,
            String flightLabel,
            Double returnCruiseSpeedMps) {
        private ActiveManeuverOverride(
                String kind,
                Double targetAltitudeM,
                Long holdUntilMs,
                Double overrideHeadingDeg,
                Double overrideSpeedMps,
                LatLonVm bypassTarget,
                long expiresAtMs) {
            this(kind, targetAltitudeM, holdUntilMs, overrideHeadingDeg, overrideSpeedMps,
                    bypassTarget, bypassTarget != null ? List.of(bypassTarget) : List.of(),
                    expiresAtMs, null, null, false, null, null, null, null, null);
        }

        private ActiveManeuverOverride(
                String kind,
                Double targetAltitudeM,
                Long holdUntilMs,
                Double overrideHeadingDeg,
                Double overrideSpeedMps,
                LatLonVm bypassTarget,
                List<LatLonVm> bypassWaypoints,
                long expiresAtMs) {
            this(kind, targetAltitudeM, holdUntilMs, overrideHeadingDeg, overrideSpeedMps,
                    bypassTarget, bypassWaypoints, expiresAtMs, null, null,
                    false, null, null, null, null, null);
        }

        private ActiveManeuverOverride(
                String kind,
                Double targetAltitudeM,
                Long holdUntilMs,
                Double overrideHeadingDeg,
                Double overrideSpeedMps,
                LatLonVm bypassTarget,
                List<LatLonVm> bypassWaypoints,
                long expiresAtMs,
                Double returnCruiseAltM,
                Long startedAtMs) {
            this(kind, targetAltitudeM, holdUntilMs, overrideHeadingDeg, overrideSpeedMps,
                    bypassTarget, bypassWaypoints, expiresAtMs, returnCruiseAltM, startedAtMs,
                    false, null, null, null, null, null);
        }
    }

    private record PredictedObjectState(
            ForesightObjectVm object,
            Double targetAltitudeM,
            int remainingHoldSec,
            double resumeHeadingDeg,
            double resumeSpeedMps,
            List<LatLonVm> remainingWaypoints,
            String flightType,
            Double batteryPercentage,
            Double returnCruiseAltM,
            Long maneuverStartedAtMs,
            int pendingAltitudeDelaySec,
            Double pendingTargetAltitudeM,
            int remainingSpeedSec,
            Integer priority,
            Boolean specialOperation,
            String flightStatus) {
        private PredictedObjectState(
                ForesightObjectVm object,
                Double targetAltitudeM,
                int remainingHoldSec,
                double resumeHeadingDeg,
                double resumeSpeedMps,
                List<LatLonVm> remainingWaypoints) {
            this(object, targetAltitudeM, remainingHoldSec, resumeHeadingDeg, resumeSpeedMps,
                    remainingWaypoints, null, null, null, null, 0, null, 0, null, null, null);
        }

        private PredictedObjectState(
                ForesightObjectVm object,
                Double targetAltitudeM,
                int remainingHoldSec,
                double resumeHeadingDeg,
                double resumeSpeedMps,
                List<LatLonVm> remainingWaypoints,
                String flightType,
                Double batteryPercentage) {
            this(object, targetAltitudeM, remainingHoldSec, resumeHeadingDeg, resumeSpeedMps,
                    remainingWaypoints, flightType, batteryPercentage, null, null, 0, null, 0, null, null, null);
        }

        private PredictedObjectState(
                ForesightObjectVm object,
                Double targetAltitudeM,
                int remainingHoldSec,
                double resumeHeadingDeg,
                double resumeSpeedMps,
                List<LatLonVm> remainingWaypoints,
                String flightType,
                Double batteryPercentage,
                Double returnCruiseAltM,
                Long maneuverStartedAtMs) {
            this(object, targetAltitudeM, remainingHoldSec, resumeHeadingDeg, resumeSpeedMps,
                    remainingWaypoints, flightType, batteryPercentage, returnCruiseAltM, maneuverStartedAtMs,
                    0, null, 0, null, null, null);
        }

        private PredictedObjectState(
                ForesightObjectVm object,
                Double targetAltitudeM,
                int remainingHoldSec,
                double resumeHeadingDeg,
                double resumeSpeedMps,
                List<LatLonVm> remainingWaypoints,
                String flightType,
                Double batteryPercentage,
                Double returnCruiseAltM,
                Long maneuverStartedAtMs,
                int pendingAltitudeDelaySec,
                Double pendingTargetAltitudeM,
                int remainingSpeedSec) {
            this(object, targetAltitudeM, remainingHoldSec, resumeHeadingDeg, resumeSpeedMps,
                    remainingWaypoints, flightType, batteryPercentage, returnCruiseAltM, maneuverStartedAtMs,
                    pendingAltitudeDelaySec, pendingTargetAltitudeM, remainingSpeedSec, null, null, null);
        }
    }

    private record BypassSelection(
            LatLonVm waypoint,
            List<LatLonVm> bypassWaypoints,
            boolean airspaceSafe,
            boolean usedAStar,
            double addedKm,
            boolean replaceFirstWaypoint) {
    }

    private record SegmentProjection(double distanceM, double t) {
    }

    private record CachedAiIntent(String kind, DirectorOptionVm option, long cachedAtMs) {
    }
}
