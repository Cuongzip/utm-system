package com.utm.intelligence.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.utm.commonlibrary.ai.LlmReasoningClient;
import com.utm.commonlibrary.utils.LocaleUtils;
import com.utm.intelligence.service.client.IntelligenceInteropClientService;
import com.utm.intelligence.service.foresight.DynamicUncertaintyModel;
import com.utm.intelligence.service.foresight.LocalAStarPathfinder;
import com.utm.intelligence.service.foresight.MultiObjectiveCostEvaluator;
import com.utm.intelligence.service.foresight.MultiObjectiveCostEvaluator.CostBreakdown;
import com.utm.intelligence.service.foresight.MultiObjectiveCostEvaluator.EvaluationInput;
import com.utm.intelligence.service.foresight.MultiObjectiveCostEvaluator.WeightProfile;
import com.utm.intelligence.viewmodel.client.AdsbAircraftClientVm;
import com.utm.intelligence.viewmodel.client.AirspaceCheckPathClientVm;
import com.utm.intelligence.viewmodel.client.AirspaceZoneClientVm;
import com.utm.intelligence.viewmodel.foresight.AutoResolutionEventVm;
import com.utm.intelligence.viewmodel.client.DemoFlightLaunchSpec;
import com.utm.intelligence.viewmodel.foresight.DemoStateVm;
import com.utm.intelligence.viewmodel.foresight.DirectorAdviceVm;
import com.utm.intelligence.viewmodel.foresight.DirectorOptionVm;
import com.utm.intelligence.viewmodel.client.FlightClientVm;
import com.utm.intelligence.viewmodel.foresight.ForesightApplyPostVm;
import com.utm.intelligence.viewmodel.foresight.ForesightAutoConfigVm;
import com.utm.intelligence.viewmodel.foresight.ForesightFrameObjectVm;
import com.utm.intelligence.viewmodel.foresight.ForesightFrameVm;
import com.utm.intelligence.viewmodel.foresight.ForesightObjectVm;
import com.utm.intelligence.viewmodel.foresight.ForesightTimelineVm;
import com.utm.intelligence.viewmodel.client.HubClientVm;
import com.utm.intelligence.viewmodel.foresight.LatLonVm;
import com.utm.intelligence.viewmodel.client.LaunchedDemoFlightVm;
import com.utm.intelligence.viewmodel.client.MetarReportClientVm;
import com.utm.intelligence.viewmodel.foresight.ObjectRefVm;
import com.utm.intelligence.viewmodel.foresight.PredictedConflictVm;
import com.utm.intelligence.viewmodel.foresight.ResolutionManeuverVm;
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

    private final IntelligenceInteropClientService interopClient;
    private final LlmReasoningClient llmReasoningClient;
    private final DynamicUncertaintyModel uncertaintyModel;
    private final MultiObjectiveCostEvaluator costEvaluator;
    private final LocalAStarPathfinder aStarPathfinder;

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
                ? Executors.newScheduledThreadPool(2, Thread.ofVirtual().name("foresight-maneuver-", 0).factory())
                : null;
    }

    private final Clock clock;
    private final boolean scheduleWallClockResumeTimers;
    private final AtomicReference<Long> demoStartedAtMs = new AtomicReference<>(null);
    private final List<String> activeDemoFlightIds = new CopyOnWriteArrayList<>();
    private final Map<String, String> activeDemoDroneHubs = new ConcurrentHashMap<>();
    private final Map<String, ActiveManeuverOverride> activeManeuverOverrides = new ConcurrentHashMap<>();
    private final Map<String, ScheduledFuture<?>> scheduledManeuverFutures = new ConcurrentHashMap<>();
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

    public synchronized DemoStateVm startDemo() {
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
                            List.of(new RoutePointVm(crossingPoint.lat(), crossingPoint.lon(), DEMO_CRUISE_ALT_M))));

            Optional<LaunchedDemoFlightVm> f2 = interopClient.createAndLaunchDemoFlight(
                    new DemoFlightLaunchSpec(
                            "FL-DEMO-FS2",
                            "VN-DEMO-FS2",
                            dep2.id(),
                            arr2.id(),
                            DEMO_CRUISE_ALT_M,
                            DEMO_CRUISE_SPEED_MPS,
                            List.of(new RoutePointVm(crossingPoint.lat(), crossingPoint.lon(), DEMO_CRUISE_ALT_M))));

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
    }

    public synchronized DemoStateVm resetDemo() {
        resetInternalStateAndCleanup();
        return new DemoStateVm(false, List.of());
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
        executeResolutionManeuver(postVm);
        return predict(postVm.horizon(), postVm.step(), List.of());
    }

    private void executeResolutionManeuver(ForesightApplyPostVm postVm) {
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
                        : (tel != null && tel.altitude() != null && tel.altitude() > 20.0 ? tel.altitude() : DEMO_CRUISE_ALT_M);
                double curHeading = (tel != null && tel.heading() != null && tel.speed() != null && tel.speed() >= 1.0)
                        ? tel.heading()
                        : (routeVec != null ? routeVec.headingDeg() : 90.0);

                String kind = m.kind() != null ? m.kind().trim().toLowerCase(Locale.ROOT) : "";
                switch (kind) {
                    case "altitude" -> {
                        double delta = m.altitudeDeltaM() != null ? m.altitudeDeltaM() : -50.0;
                        double candidateAlt = baseCruiseAlt + delta;
                        double targetAlt = candidateAlt < 35.0
                                ? Math.min(145.0, baseCruiseAlt + Math.max(45.0, Math.abs(delta)))
                                : Math.max(35.0, Math.min(145.0, candidateAlt));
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
                        activeManeuverOverrides.put(objectId, new ActiveManeuverOverride(
                                "altitude", targetAlt, null, null, null, null, nowMs + 45_000L));
                        interopClient.resolveConflictsForFlight(
                                flightId, partnerFlightId, "altitude_change", Map.of("targetAltitude", targetAlt));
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
                        BypassSelection selection = chooseSafeLateralBypass(
                                objectId, curLat, curLon, baseCruiseAlt, curHeading,
                                forwardM, offsetMag, null, liveTrafficStates, remainingWps);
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
                        null, nowMs + 600_000L));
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
                .map(s -> applyInitialManeuver(s, maneuvers, inputStates))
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
                ForesightObjectVm oa = current.get(a).object();
                double oaLat = oa.lat();
                double oaLon = oa.lon();
                double oaAlt = oa.altitudeM();
                boolean oaManned = "manned".equals(oa.kind());
                double oaWind = objectWindMs[a];
                double minMetersPerDegLon = 108_000.0
                        * Math.max(0.1, Math.cos(Math.toRadians(Math.min(85.0, Math.abs(oaLat) + 0.1))));

                for (int b = a + 1; b < curSize; b++) {
                    ForesightObjectVm ob = current.get(b).object();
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

        return new ForesightTimelineVm(
                ZonedDateTime.now().toString(),
                horizonSec,
                stepSec,
                initialObjects,
                frames,
                predictedConflicts,
                autoOn,
                activeLastAutoResolution());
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

            for (PredictedConflictVm conflict : dueConflicts) {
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
                                cachedOpt.lateralOffsetM());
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
                                chosen.lateralOffsetM()),
                        conflict.id(),
                        300,
                        10));

                if (policyEpoch.get() != epoch) {
                    return;
                }
                conflictAutoResolvedAtMs.put(conflict.id(), clock.millis());
                dispatchedObjectsInTick.add(chosen.objectId());
                states = gatherNowState();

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
            return new DirectorAdviceVm(
                    vi ? "Không có dữ liệu xung đột dự báo hợp lệ." : "No valid predicted conflict was provided.",
                    vi ? "Yêu cầu không bao gồm thông tin xung đột cần đánh giá." : "The request did not include a conflict to assess.",
                    List.of(),
                    0,
                    "deterministic");
        }

        Set<String> locked = lockedObjectIds != null ? lockedObjectIds : Set.of();
        String primaryId = conflict.primary().id();
        String secondaryId = conflict.secondary().id();
        String primaryTargetId = !isMannedObject(primaryId) ? primaryId : secondaryId;
        String secondaryTargetId = !isMannedObject(secondaryId) ? secondaryId : primaryId;

        String altTargetId = primaryTargetId;
        String yieldTargetId = secondaryTargetId;
        boolean primaryFree = !isMannedObject(primaryId) && !locked.contains(primaryId);
        boolean secondaryFree = !isMannedObject(secondaryId) && !locked.contains(secondaryId);
        if (primaryFree && !secondaryFree) {
            altTargetId = primaryId;
            yieldTargetId = primaryId;
        } else if (secondaryFree && !primaryFree) {
            altTargetId = secondaryId;
            yieldTargetId = secondaryId;
        } else if (!isMannedObject(primaryId) && !isMannedObject(secondaryId)) {
            PredictedObjectState sPrimary = findStateById(liveStates, primaryId);
            PredictedObjectState sSecondary = findStateById(liveStates, secondaryId);
            int prioPrimary = sPrimary != null
                    ? costEvaluator.priorityScore(sPrimary.flightType(), sPrimary.batteryPercentage())
                    : 0;
            int prioSecondary = sSecondary != null
                    ? costEvaluator.priorityScore(sSecondary.flightType(), sSecondary.batteryPercentage())
                    : 0;
            if (prioPrimary > prioSecondary) {
                altTargetId = secondaryId;
                yieldTargetId = secondaryId;
            } else if (prioSecondary > prioPrimary) {
                altTargetId = primaryId;
                yieldTargetId = primaryId;
            }
        }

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
                primaryId, secondaryId, yieldTargetId, horizThresholdM, vertThresholdM, yieldProfile, vi);
        VerifiedCandidate altCandidate = buildVerifiedAltitudeCandidate(
                conflict, liveStates, hasLiveStates, altTargetState, altPartnerState,
                primaryId, secondaryId, altTargetId, horizThresholdM, vertThresholdM, altProfile, vi);
        VerifiedCandidate latCandidate = buildVerifiedLateralCandidate(
                conflict, liveStates, hasLiveStates, yieldTargetState,
                primaryId, secondaryId, yieldTargetId, horizThresholdM, vertThresholdM, yieldProfile, vi);

        List<VerifiedCandidate> candidates = List.of(holdCandidate, altCandidate, latCandidate);
        List<DirectorOptionVm> verifiedOptions = candidates.stream()
                .map(VerifiedCandidate::option)
                .toList();

        int defaultRecIdx = selectLowestCostCandidateIndex(candidates);

        if (allowLlm && llmReasoningClient != null && llmReasoningClient.isEnabled()) {
            DirectorAdviceVm aiAdvice = refineAdviceWithLlm(
                    conflict, candidates, verifiedOptions, defaultRecIdx, windMs, horizThresholdM, vi);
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

        String windNote = buildWindSummarySuffix(windMs, horizThresholdM, vi);
        String summary = vi
                ? String.format(Locale.US, "Mất phân cách dự báo (%dm) sau %ds tại cao độ %dm%s.",
                        conflict.minSeparationM(), conflict.timeToConflictSec(), conflict.altitudeM(), windNote)
                : String.format(Locale.US, "Predicted separation loss (%dm) in %ds at %dm altitude%s.",
                        conflict.minSeparationM(), conflict.timeToConflictSec(), conflict.altitudeM(), windNote);
        String cause = describeConvergenceCause(altTargetState, altPartnerState, vi);

        return new DirectorAdviceVm(summary, cause, verifiedOptions, resolvedRecIdx, "deterministic");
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

    private String buildWindSummarySuffix(double windMs, double horizThresholdM, boolean vi) {
        if (!uncertaintyModel.isEnabled() || windMs < 1.0) {
            return "";
        }
        return vi
                ? String.format(Locale.US, " (ống bất định gió %.0fm/s: ngưỡng %.0fm)", windMs, horizThresholdM)
                : String.format(Locale.US, " (%.0fm/s wind uncertainty tube: %.0fm)", windMs, horizThresholdM);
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
            WeightProfile profile,
            boolean vi) {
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

        String label = vi
                ? "Giữ chờ tại chỗ " + chosenDelaySec + "s"
                : "Hold position for " + chosenDelaySec + "s";
        String dominoSuffixVi = secConflicts > 0
                ? String.format(Locale.US, " Cảnh báo: phát sinh %d xung đột domino.", secConflicts)
                : "";
        String dominoSuffixEn = secConflicts > 0
                ? String.format(Locale.US, " Warning: triggers %d domino conflict(s).", secConflicts)
                : "";
        String rationale = vi
                ? String.format(Locale.US,
                        "Kiểm chứng 4D: dừng chờ %ds giúp giãn cách ngang tại điểm cắt đạt ~%dm (ngưỡng %.0fm).%s",
                        chosenDelaySec, sepDisplayM, horizThresholdM, dominoSuffixVi)
                : String.format(Locale.US,
                        "4D-verified: %ds hold increases crossing clearance to ~%dm (threshold %.0fm).%s",
                        chosenDelaySec, sepDisplayM, horizThresholdM, dominoSuffixEn);
        String sideEffects = vi
                ? String.format(Locale.US, "Trễ +%ds · ΔE +%.1fWh · J=%.2f (%s)%s",
                        chosenDelaySec, cost.estimatedDeltaWh(), cost.totalCost(), cost.profile().name(),
                        secConflicts > 0 ? " · ⚠ +" + secConflicts + " Domino" : "")
                : String.format(Locale.US, "Delay +%ds · ΔE +%.1fWh · J=%.2f (%s)%s",
                        chosenDelaySec, cost.estimatedDeltaWh(), cost.totalCost(), cost.profile().name(),
                        secConflicts > 0 ? " · ⚠ +" + secConflicts + " Domino" : "");

        DirectorOptionVm option = new DirectorOptionVm(
                "hold", label, chosenDelaySec, null, null, targetId, rationale, sideEffects);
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
            WeightProfile profile,
            boolean vi) {
        double baseAlt = primaryState != null ? primaryState.object().altitudeM() : conflict.altitudeM();
        double otherAlt = secondaryState != null ? secondaryState.object().altitudeM() : conflict.altitudeM();

        double downTarget = Math.max(35.0, Math.round(baseAlt - 50.0));
        double upTarget = Math.min(145.0, Math.round(baseAlt + 50.0));
        boolean preferClimb = baseAlt < 80.0;
        if (preferClimb && Math.abs(upTarget - otherAlt) < Math.abs(downTarget - otherAlt) && downTarget <= baseAlt - 35.0) {
            preferClimb = false;
        } else if (!preferClimb && Math.abs(downTarget - otherAlt) < Math.abs(upTarget - otherAlt) && upTarget >= baseAlt + 35.0) {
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
                double vertSep = computeMinVertSepDuringHorizProximity(sim, pairA, pairB, horizThresholdM, Math.abs(delta));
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

        double speedMps = primaryState != null && primaryState.object() != null && primaryState.object().speedMps() > 1.0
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
                ? (vi ? "Tăng độ cao lên " + targetAltM + "m (+" + absDeltaM + "m)"
                        : "Climb to " + targetAltM + "m (+" + absDeltaM + "m)")
                : (vi ? "Hạ độ cao xuống " + targetAltM + "m (-" + absDeltaM + "m)"
                        : "Descend to " + targetAltM + "m (-" + absDeltaM + "m)");
        String dominoSuffixVi = secConflicts > 0
                ? String.format(Locale.US, " Cảnh báo: phát sinh %d xung đột domino.", secConflicts)
                : "";
        String dominoSuffixEn = secConflicts > 0
                ? String.format(Locale.US, " Warning: triggers %d domino conflict(s).", secConflicts)
                : "";
        String rationale = vi
                ? String.format(Locale.US,
                        "Kiểm chứng 4D: tách phân cách đứng %dm (>%.0fm ngưỡng) trong ~%ds chuyển tầng, không làm trễ giờ.%s",
                        absDeltaM, vertThresholdM, transitionSec, dominoSuffixVi)
                : String.format(Locale.US,
                        "4D-verified: establishes %dm vertical separation (>%.0fm threshold) within ~%ds level change, zero delay.%s",
                        absDeltaM, vertThresholdM, transitionSec, dominoSuffixEn);
        String sideEffects = vi
                ? String.format(Locale.US, "Không trễ giờ · ~%ds · ΔE +%.1fWh · J=%.2f (%s)%s",
                        transitionSec, cost.estimatedDeltaWh(), cost.totalCost(), cost.profile().name(),
                        secConflicts > 0 ? " · ⚠ +" + secConflicts + " Domino" : "")
                : String.format(Locale.US, "Zero delay · ~%ds · ΔE +%.1fWh · J=%.2f (%s)%s",
                        transitionSec, cost.estimatedDeltaWh(), cost.totalCost(), cost.profile().name(),
                        secConflicts > 0 ? " · ⚠ +" + secConflicts + " Domino" : "");

        DirectorOptionVm option = new DirectorOptionVm(
                "altitude", label, null, altDelta, null, targetId, rationale, sideEffects);
        return new VerifiedCandidate(option, cleared, Math.max(absDeltaM, minHorizAfterM), cost);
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
            WeightProfile profile,
            boolean vi) {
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
                        curObj.headingDeg(), forwardM, offset, conflict.location(), liveStates, wps);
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

        String label = vi
                ? (usedAStar ? "Dịch ngang A* tránh NFZ (" + offsetInt + "m)" : "Dịch ngang lộ trình " + offsetInt + "m")
                : (usedAStar ? "A* NFZ-safe lateral bypass (" + offsetInt + "m)" : "Lateral path offset " + offsetInt + "m");
        String dominoSuffixVi = secConflicts > 0
                ? String.format(Locale.US, " Cảnh báo: phát sinh %d xung đột domino.", secConflicts)
                : "";
        String dominoSuffixEn = secConflicts > 0
                ? String.format(Locale.US, " Warning: triggers %d domino conflict(s).", secConflicts)
                : "";
        String aStarNoteVi = usedAStar ? " (tối ưu A* né vùng cấm bay)" : "";
        String aStarNoteEn = usedAStar ? " (local A* NFZ avoidance)" : "";
        String rationale = vi
                ? String.format(Locale.US,
                        "Kiểm chứng 4D: bay vòng điểm tránh %dm%s, giãn cách ngang đạt ~%dm (ngưỡng %.0fm)%s.%s",
                        offsetInt, aStarNoteVi, sepDisplayM, horizThresholdM,
                        airspaceSafe ? "" : " (lưu ý vùng không phận)", dominoSuffixVi)
                : String.format(Locale.US,
                        "4D-verified: flies %dm bypass%s, opening horizontal clearance to ~%dm (threshold %.0fm)%s.%s",
                        offsetInt, aStarNoteEn, sepDisplayM, horizThresholdM,
                        airspaceSafe ? "" : " (check airspace boundary)", dominoSuffixEn);
        String sideEffects = vi
                ? String.format(Locale.US, "Quãng đường +%.1f km · Trễ +%ds · ΔE +%.1fWh · J=%.2f (%s)%s%s",
                        formattedKm, cost.estimatedDelaySec(), cost.estimatedDeltaWh(), cost.totalCost(),
                        cost.profile().name(),
                        usedAStar ? " · A* né NFZ" : "",
                        secConflicts > 0 ? " · ⚠ +" + secConflicts + " Domino" : "")
                : String.format(Locale.US, "Path +%.1f km · Delay +%ds · ΔE +%.1fWh · J=%.2f (%s)%s%s",
                        formattedKm, cost.estimatedDelaySec(), cost.estimatedDeltaWh(), cost.totalCost(),
                        cost.profile().name(),
                        usedAStar ? " · A* NFZ bypass" : "",
                        secConflicts > 0 ? " · ⚠ +" + secConflicts + " Domino" : "");

        DirectorOptionVm option = new DirectorOptionVm(
                "lateral", label, null, null, chosenOffsetM, targetId, rationale, sideEffects);
        return new VerifiedCandidate(option, cleared, sepDisplayM, cost);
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
            boolean vi) {
        String system = "You are the Air Traffic Director for DROPS-UTM Vietnam. "
                + "All maneuver geometry, METAR wind uncertainty tubes, multi-objective cost J, and global Domino checks have already been physically verified. "
                + "Rank the 3 verified options below and return JSON with keys: "
                + "summary, cause, recommendedIndex (0..2), and options (array of {index, label, rationale, sideEffects}). "
                + "Do NOT alter numbers such as delay, altitude, distance, ΔE Wh, or cost J."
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
            mergedOptions.add(new DirectorOptionVm(
                    base.kind(),
                    nonBlankOr(txt.label(), base.label()),
                    base.delaySec(),
                    base.altitudeDeltaM(),
                    base.lateralOffsetM(),
                    base.objectId(),
                    nonBlankOr(txt.rationale(), base.rationale()),
                    nonBlankOr(txt.sideEffects(), base.sideEffects())));
        }

        int llmRecIdx = overlay.recommendedIndex();
        int finalRecIdx = (llmRecIdx >= 0 && llmRecIdx < candidates.size()
                && (candidates.get(llmRecIdx).clearedAll() || !candidates.get(fallbackRecIdx).clearedAll()))
                        ? llmRecIdx
                        : fallbackRecIdx;

        String defaultSummary = vi
                ? String.format(Locale.US, "Mất phân cách dự báo (%dm) sau %ds tại cao độ %dm.",
                        conflict.minSeparationM(), conflict.timeToConflictSec(), conflict.altitudeM())
                : String.format(Locale.US, "Predicted separation loss (%dm) in %ds at %dm altitude.",
                        conflict.minSeparationM(), conflict.timeToConflictSec(), conflict.altitudeM());
        String defaultCause = vi
                ? "Giao cắt quỹ đạo đồng cao độ tại điểm hội tụ hành lang."
                : "Co-altitude trajectory convergence at corridor intersection.";

        return new DirectorAdviceVm(
                nonBlankOr(overlay.summary(), defaultSummary),
                nonBlankOr(overlay.cause(), defaultCause),
                List.copyOf(mergedOptions),
                finalRecIdx,
                "ai");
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

    private String describeConvergenceCause(
            PredictedObjectState a,
            PredictedObjectState b,
            boolean vi) {
        if (a != null && b != null) {
            double hdgDiff = Math.abs(a.object().headingDeg() - b.object().headingDeg());
            if (hdgDiff > 180.0) {
                hdgDiff = 360.0 - hdgDiff;
            }
            if (hdgDiff >= 140.0) {
                return vi
                        ? "Đối đầu trực diện đồng cao độ trên hành lang."
                        : "Co-altitude head-on corridor convergence.";
            }
        }
        return vi
                ? "Giao cắt quỹ đạo đồng cao độ tại điểm hội tụ hành lang."
                : "Co-altitude trajectory convergence at corridor intersection.";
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
            ActiveManeuverOverride ov = activeManeuverOverrides.get(objId);

            double cruiseAlt = (ov != null && ov.targetAltitudeM() != null)
                    ? ov.targetAltitudeM()
                    : (f.cruisingAltitudeM() != null && f.cruisingAltitudeM() > 0.0
                            ? f.cruisingAltitudeM()
                            : DEMO_CRUISE_ALT_M);
            double defaultSpeed = (f.flightNumber() != null
                    && f.flightNumber().toUpperCase(Locale.ROOT).startsWith("FL-DEMO-"))
                            ? DEMO_CRUISE_SPEED_MPS
                            : 15.0;

            boolean inInitialPadTakeoff = t == null
                    || t.latitude() == null
                    || t.longitude() == null
                    || "TAKEOFF".equalsIgnoreCase(t.flightMode())
                    || ((t.speed() == null || t.speed() < 1.0)
                            && (t.flightMode() == null || !"LOITER".equalsIgnoreCase(t.flightMode()))
                            && (t.altitude() == null || t.altitude() < 25.0));

            double lat;
            double lon;
            double alt;
            double heading;
            double speed;
            double vertSpeed;

            if (inInitialPadTakeoff) {
                if (t != null && t.latitude() != null && t.longitude() != null) {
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
            } else {
                lat = t.latitude();
                lon = t.longitude();
                alt = t.altitude() != null ? t.altitude() : cruiseAlt;
                heading = t.heading() != null ? t.heading() : (routeVec != null ? routeVec.headingDeg() : 0.0);
                speed = t.speed() != null ? t.speed() : defaultSpeed;
                vertSpeed = t.verticalSpeed() != null ? t.verticalSpeed() : 0.0;
            }

            Double effectiveHeading = (!inInitialPadTakeoff && speed >= 1.0) ? heading : null;
            List<LatLonVm> remainingWaypoints = extractRemainingWaypoints(f, lat, lon, effectiveHeading);
            if (!remainingWaypoints.isEmpty() && inInitialPadTakeoff) {
                heading = bearingDeg(lat, lon,
                        remainingWaypoints.getFirst().lat(), remainingWaypoints.getFirst().lon());
            }

            int remainingHoldSec = 0;
            double resumeHeading = heading;
            double resumeSpeed = speed > 0.5 ? speed : defaultSpeed;

            if (ov != null) {
                if ("altitude".equals(ov.kind()) && ov.targetAltitudeM() != null) {
                    double delta = ov.targetAltitudeM() - alt;
                    if (Math.abs(delta) > 1.0) {
                        vertSpeed = delta > 0.0 ? 4.5 : -4.5;
                    } else {
                        alt = ov.targetAltitudeM();
                        vertSpeed = 0.0;
                    }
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
                                        remainingWaypoints.getFirst().lat(), remainingWaypoints.getFirst().lon()) <= 2500.0;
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
                    t != null ? t.batteryPercentage() : null));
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
                if (ov != null && "altitude".equals(ov.kind()) && ov.targetAltitudeM() != null) {
                    advanced = new ForesightObjectVm(
                            advanced.id(), advanced.kind(), advanced.label(),
                            advanced.lat(), advanced.lon(), ov.targetAltitudeM(),
                            advanced.headingDeg(), advanced.speedMps(), 0.0);
                }
                states.add(new PredictedObjectState(
                        advanced, null, 0, advanced.headingDeg(), advanced.speedMps(), List.of()));
            }
        }
        return states;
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
                        0.095)
        );
    }

    private PredictedObjectState applyInitialManeuver(
            PredictedObjectState state,
            List<ResolutionManeuverVm> maneuvers,
            List<PredictedObjectState> allStates) {
        ForesightObjectVm out = state.object();
        Double targetAlt = state.targetAltitudeM();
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
                    shiftedAlt = candidateAlt < 35.0
                            ? Math.min(145.0, baseAlt + Math.max(45.0, Math.abs(m.altitudeDeltaM())))
                            : Math.max(35.0, Math.min(145.0, candidateAlt));
                } else {
                    shiftedAlt = Math.max(30.0, out.altitudeM() + m.altitudeDeltaM());
                }
                double diff = shiftedAlt - out.altitudeM();
                double vertRate = Math.abs(diff) > 1.0 ? (diff > 0.0 ? 4.5 : -4.5) : 0.0;
                out = new ForesightObjectVm(
                        out.id(), out.kind(), out.label(), out.lat(), out.lon(),
                        Math.abs(diff) <= 1.0 ? shiftedAlt : out.altitudeM(),
                        out.headingDeg(), out.speedMps(), vertRate);
                targetAlt = shiftedAlt;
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
                        forwardM, offsetMag, cpaHint, allStates, nextWaypoints);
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
                state.flightType(), state.batteryPercentage());
    }

    private PredictedObjectState advanceStateWithHold(
            PredictedObjectState state,
            int stepSec) {
        ForesightObjectVm o = state.object();
        List<LatLonVm> waypoints = state.remainingWaypoints() != null
                ? state.remainingWaypoints()
                : List.of();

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
                        resumed, state.targetAltitudeM(), 0, resumedHeading, state.resumeSpeedMps(), waypoints,
                        state.flightType(), state.batteryPercentage());
            }
            return new PredictedObjectState(
                    o, state.targetAltitudeM(), nextHold, state.resumeHeadingDeg(), state.resumeSpeedMps(), waypoints,
                    state.flightType(), state.batteryPercentage());
        }

        if (waypoints.isEmpty()) {
            ForesightObjectVm advanced = advanceWithTargetCeiling(o, stepSec, state.targetAltitudeM());
            return new PredictedObjectState(
                    advanced, state.targetAltitudeM(), 0, state.resumeHeadingDeg(), state.resumeSpeedMps(), List.of(),
                    state.flightType(), state.batteryPercentage());
        }

        if (o.speedMps() <= 0.05) {
            ForesightObjectVm settled = advanceWithTargetCeiling(o, stepSec, state.targetAltitudeM());
            return new PredictedObjectState(
                    settled, state.targetAltitudeM(), 0, state.resumeHeadingDeg(), state.resumeSpeedMps(), waypoints,
                    state.flightType(), state.batteryPercentage());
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

        ForesightObjectVm nextObj = new ForesightObjectVm(
                o.id(), o.kind(), o.label(), curLat, curLon, vertNext[0],
                curHeading, nextSpeed, nextVertSpeed);
        return new PredictedObjectState(
                nextObj, state.targetAltitudeM(), 0, curHeading, state.resumeSpeedMps(), List.copyOf(remainingWps),
                state.flightType(), state.batteryPercentage());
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
            List<LatLonVm> remainingWps) {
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

        boolean chooseRight = (rightSafe != leftSafe)
                ? rightSafe
                : (rightClearance >= leftClearance);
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

    private List<LatLonVm> extractRemainingWaypoints(
            FlightClientVm flight, double curLat, double curLon, Double curHeadingDeg) {
        if (flight == null || flight.plannedRoute() == null || flight.plannedRoute().coordinates() == null
                || flight.plannedRoute().coordinates().isEmpty()) {
            return List.of();
        }
        List<LatLonVm> vertices = new ArrayList<>();
        for (List<Double> coord : flight.plannedRoute().coordinates()) {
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

    private void cancelScheduledManeuverForObject(String objectId) {
        if (objectId == null) {
            return;
        }
        ScheduledFuture<?> prev = scheduledManeuverFutures.remove(objectId);
        if (prev != null) {
            prev.cancel(false);
        }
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
            CostBreakdown cost
    ) {
    }

    private record DominoCheckResult(boolean clearedPrimary, int secondaryConflictCount) {
        boolean clearedGlobal() {
            return clearedPrimary && secondaryConflictCount == 0;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record LlmOptionText(int index, String label, String rationale, String sideEffects) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record LlmAdviceOverlay(String summary, String cause, int recommendedIndex, List<LlmOptionText> options) {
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
            long expiresAtMs
    ) {
        private ActiveManeuverOverride(
                String kind,
                Double targetAltitudeM,
                Long holdUntilMs,
                Double overrideHeadingDeg,
                Double overrideSpeedMps,
                LatLonVm bypassTarget,
                long expiresAtMs) {
            this(kind, targetAltitudeM, holdUntilMs, overrideHeadingDeg, overrideSpeedMps,
                    bypassTarget, bypassTarget != null ? List.of(bypassTarget) : List.of(), expiresAtMs);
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
            Double batteryPercentage
    ) {
        private PredictedObjectState(
                ForesightObjectVm object,
                Double targetAltitudeM,
                int remainingHoldSec,
                double resumeHeadingDeg,
                double resumeSpeedMps,
                List<LatLonVm> remainingWaypoints) {
            this(object, targetAltitudeM, remainingHoldSec, resumeHeadingDeg, resumeSpeedMps,
                    remainingWaypoints, null, null);
        }
    }

    private record BypassSelection(
            LatLonVm waypoint,
            List<LatLonVm> bypassWaypoints,
            boolean airspaceSafe,
            boolean usedAStar,
            double addedKm,
            boolean replaceFirstWaypoint
    ) {
    }

    private record SegmentProjection(double distanceM, double t) {
    }

    private record CachedAiIntent(String kind, DirectorOptionVm option, long cachedAtMs) {
    }
}
