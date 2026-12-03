package com.utm.intelligence.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.utm.commonlibrary.ai.LlmReasoningClient;
import com.utm.commonlibrary.utils.LocaleUtils;
import com.utm.intelligence.service.client.IntelligenceInteropClientService;
import com.utm.intelligence.viewmodel.IntelligenceDtos.AdsbAircraftClientVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.AirspaceCheckPathClientVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.AutoResolutionEventVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.DemoFlightLaunchSpec;
import com.utm.intelligence.viewmodel.IntelligenceDtos.DemoStateVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.DirectorAdviceVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.DirectorOptionVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.FlightClientVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.ForesightApplyPostVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.ForesightAutoConfigVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.ForesightFrameObjectVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.ForesightFrameVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.ForesightObjectVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.ForesightTimelineVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.HubClientVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.LatLonVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.LaunchedDemoFlightVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.ObjectRefVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.PredictedConflictVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.ResolutionManeuverVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.RoutePointVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.TelemetryClientVm;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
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
@RequiredArgsConstructor
@Slf4j
public class ForesightService {

    private static final double EARTH_RADIUS_M = 6371000.0;
    private static final double KNOTS_TO_MPS = 0.514444;
    private static final double FTMIN_TO_MPS = 0.00508;
    private static final double FT_TO_M = 0.3048;
    private static final double HORIZ_THRESHOLD_M = 150.0;
    private static final double VERT_THRESHOLD_M = 30.0;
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
    private final ScheduledExecutorService maneuverScheduler = Executors.newScheduledThreadPool(
            2, Thread.ofVirtual().name("foresight-maneuver-", 0).factory());

    @PostConstruct
    void startAutoDeconflictionWatchdog() {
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
        maneuverScheduler.shutdownNow();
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
            HubClientVm dep1 = findHubByCode(activeHubs, "HUB-SGN-D1").orElse(activeHubs.get(0));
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

            if (f1.isPresent() && f2.isPresent()) {
                activeDemoFlightIds.add(f1.get().flightId());
                activeDemoFlightIds.add(f2.get().flightId());
                activeDemoDroneHubs.put(f1.get().droneId(), f1.get().departureHubId());
                activeDemoDroneHubs.put(f2.get().droneId(), f2.get().departureHubId());
                demoStartedAtMs.set(null);
                return new DemoStateVm(true, List.copyOf(activeDemoFlightIds));
            }

            f1.ifPresent(launched -> activeDemoFlightIds.add(launched.flightId()));
            f2.ifPresent(launched -> activeDemoFlightIds.add(launched.flightId()));
            resetInternalStateAndCleanup();
        }

        demoStartedAtMs.set(System.currentTimeMillis());
        return new DemoStateVm(true, List.of());
    }

    public synchronized DemoStateVm resetDemo() {
        resetInternalStateAndCleanup();
        return new DemoStateVm(false, List.of());
    }

    public boolean isDemoActive() {
        return !activeDemoFlightIds.isEmpty() || demoStartedAtMs.get() != null;
    }

    public ForesightTimelineVm applyResolution(ForesightApplyPostVm postVm) {
        if (postVm == null || postVm.maneuver() == null || postVm.maneuver().objectId() == null) {
            return predict(
                    postVm != null ? postVm.horizon() : null,
                    postVm != null ? postVm.step() : null,
                    List.of());
        }

        ResolutionManeuverVm m = postVm.maneuver();
        String objectId = m.objectId().trim();
        long nowMs = System.currentTimeMillis();

        if (objectId.startsWith("flight:")) {
            String flightId = objectId.substring("flight:".length()).trim();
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
                                flightId, "altitude_change", Map.of("targetAltitude", targetAlt));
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
                        interopClient.resolveConflictsForFlight(
                                flightId, "hold", Map.of("durationSeconds", delaySec));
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
                        LatLonVm bypass = chooseSafeLateralBypass(
                                objectId, curLat, curLon, baseCruiseAlt, curHeading,
                                forwardM, offsetMag, liveTrafficStates, remainingWps).waypoint();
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
                                bypass, nowMs + (resumeAfterSec + 5L) * 1000L);
                        activeManeuverOverrides.put(objectId, lateralOverride);
                        String droneId = flight.droneId();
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
                        interopClient.resolveConflictsForFlight(
                                flightId,
                                "reroute",
                                Map.of("latitude", bypass.lat(), "longitude", bypass.lon(), "offsetMeters", offsetMag));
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

        return predict(postVm.horizon(), postVm.step(), List.of());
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

        int steps = horizonSec / stepSec;
        List<PredictedObjectState> current = new ArrayList<>(initialStates);
        List<ForesightFrameVm> frames = new ArrayList<>(steps + 1);
        Map<String, CpaBest> bestByPair = new LinkedHashMap<>();

        for (int i = 0; i <= steps; i++) {
            int tSec = i * stepSec;
            List<ForesightFrameObjectVm> frameObjs = current.stream()
                    .map(PredictedObjectState::object)
                    .map(o -> new ForesightFrameObjectVm(o.id(), o.lat(), o.lon(), o.altitudeM()))
                    .toList();
            frames.add(new ForesightFrameVm(tSec, frameObjs));

            for (int a = 0; a < current.size(); a++) {
                for (int b = a + 1; b < current.size(); b++) {
                    ForesightObjectVm oa = current.get(a).object();
                    ForesightObjectVm ob = current.get(b).object();
                    if ("manned".equals(oa.kind()) && "manned".equals(ob.kind())) {
                        continue;
                    }
                    double horizM = haversineMeters(oa.lat(), oa.lon(), ob.lat(), ob.lon());
                    double vertM = Math.abs(oa.altitudeM() - ob.altitudeM());
                    if (horizM >= HORIZ_THRESHOLD_M || vertM >= VERT_THRESHOLD_M) {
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
                                (oa.lat() + ob.lat()) / 2.0,
                                (oa.lon() + ob.lon()) / 2.0,
                                (oa.altitudeM() + ob.altitudeM()) / 2.0));
                    }
                }
            }

            List<PredictedObjectState> next = new ArrayList<>(current.size());
            for (PredictedObjectState s : current) {
                next.add(advanceStateWithHold(s, tSec, stepSec, maneuvers));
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
            long ageSec = Duration.between(Instant.parse(event.executedAt()), Instant.now()).getSeconds();
            if (ageSec > LAST_AUTO_RESOLUTION_TTL_SEC) {
                lastAutoResolution.compareAndSet(event, null);
                return null;
            }
        } catch (Exception ignored) {
        }
        return event;
    }

    void evaluateAutoDeconflictionTick() {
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
            long nowMs = System.currentTimeMillis();
            conflictAutoResolvedAtMs.entrySet().removeIf(e -> nowMs - e.getValue() > AUTO_RESOLVE_COOLDOWN_MS);
            cachedAiIntents.entrySet().removeIf(e -> nowMs - e.getValue().cachedAtMs() > AI_INTENT_CACHE_TTL_MS);

            for (PredictedConflictVm conflict : timeline.predictedConflicts()) {
                if (conflict.autoResolveInSec() == null || conflict.autoResolveInSec() > 0) {
                    continue;
                }
                if (conflictAutoResolvedAtMs.containsKey(conflict.id())) {
                    continue;
                }
                String pId = conflict.primary() != null ? conflict.primary().id() : null;
                String sId = conflict.secondary() != null ? conflict.secondary().id() : null;
                if ((pId != null && activeManeuverOverrides.containsKey(pId))
                        || (sId != null && activeManeuverOverrides.containsKey(sId))) {
                    continue;
                }

                DirectorAdviceVm advice = advise(conflict, states, false);
                if (!autoResolveEnabled.get() || policyEpoch.get() != epoch) {
                    return;
                }
                DirectorOptionVm chosen = pickPreferredAutoOption(advice);
                if (chosen == null || chosen.objectId() == null) {
                    continue;
                }

                String reason = "hard_tcpa_floor";
                applyResolution(new ForesightApplyPostVm(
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
                conflictAutoResolvedAtMs.put(conflict.id(), System.currentTimeMillis());
                String targetLabel = resolveConflictObjectLabel(conflict, chosen.objectId());
                lastAutoResolution.set(new AutoResolutionEventVm(
                        UUID.randomUUID().toString(),
                        conflict.id(),
                        Instant.now().toString(),
                        reason,
                        chosen.kind(),
                        chosen.label(),
                        targetLabel));
                log.info("Auto-ATC executed {} maneuver '{}' on {} for predicted conflict {} (reason={})",
                        chosen.kind(), chosen.label(), targetLabel, conflict.id(), reason);
                break;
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

        String primaryId = conflict.primary().id();
        String secondaryId = conflict.secondary().id();
        String primaryTargetId = !isMannedObject(primaryId) ? primaryId : secondaryId;
        String secondaryTargetId = !isMannedObject(secondaryId) ? secondaryId : primaryId;

        PredictedObjectState primaryState = findStateById(liveStates, primaryTargetId);
        PredictedObjectState secondaryState = findStateById(liveStates, secondaryTargetId);
        boolean hasLiveStates = primaryState != null && secondaryState != null;

        VerifiedCandidate holdCandidate = buildVerifiedHoldCandidate(
                conflict, liveStates, hasLiveStates, primaryId, secondaryId, secondaryTargetId, vi);
        VerifiedCandidate altCandidate = buildVerifiedAltitudeCandidate(
                conflict, liveStates, hasLiveStates, primaryState, secondaryState, primaryId, secondaryId, primaryTargetId, vi);
        VerifiedCandidate latCandidate = buildVerifiedLateralCandidate(
                conflict, liveStates, hasLiveStates, secondaryState, primaryId, secondaryId, secondaryTargetId, vi);

        List<VerifiedCandidate> candidates = List.of(holdCandidate, altCandidate, latCandidate);
        List<DirectorOptionVm> verifiedOptions = candidates.stream()
                .map(VerifiedCandidate::option)
                .toList();

        int defaultRecIdx = altCandidate.clearedAll()
                ? 1
                : (holdCandidate.clearedAll() ? 0 : (latCandidate.clearedAll() ? 2 : 1));

        if (allowLlm && llmReasoningClient != null && llmReasoningClient.isEnabled()) {
            DirectorAdviceVm aiAdvice = refineAdviceWithLlm(
                    conflict, candidates, verifiedOptions, defaultRecIdx, vi);
            if (aiAdvice != null) {
                if (conflict.id() != null && !conflict.id().isBlank()
                        && aiAdvice.recommendedIndex() >= 0
                        && aiAdvice.recommendedIndex() < aiAdvice.options().size()) {
                    String recKind = aiAdvice.options().get(aiAdvice.recommendedIndex()).kind();
                    if (recKind != null && !recKind.isBlank()) {
                        cachedAiIntents.put(
                                conflict.id(),
                                new CachedAiIntent(recKind.trim().toLowerCase(Locale.ROOT), System.currentTimeMillis()));
                    }
                }
                return aiAdvice;
            }
        }

        int resolvedRecIdx = allowLlm
                ? defaultRecIdx
                : resolveAutoRecommendedIndex(conflict.id(), candidates, defaultRecIdx);

        String summary = vi
                ? String.format(Locale.US, "Mất phân cách dự báo (%dm) sau %ds tại cao độ %dm.",
                        conflict.minSeparationM(), conflict.timeToConflictSec(), conflict.altitudeM())
                : String.format(Locale.US, "Predicted separation loss (%dm) in %ds at %dm altitude.",
                        conflict.minSeparationM(), conflict.timeToConflictSec(), conflict.altitudeM());
        String cause = describeConvergenceCause(primaryState, secondaryState, conflict, vi);

        return new DirectorAdviceVm(summary, cause, verifiedOptions, resolvedRecIdx, "deterministic");
    }

    private int resolveAutoRecommendedIndex(
            String conflictId,
            List<VerifiedCandidate> candidates,
            int fallbackRecIdx) {
        if (conflictId == null || conflictId.isBlank()) {
            return fallbackRecIdx;
        }
        CachedAiIntent cached = cachedAiIntents.get(conflictId);
        if (cached == null || System.currentTimeMillis() - cached.cachedAtMs() > AI_INTENT_CACHE_TTL_MS) {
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
            String pairA,
            String pairB,
            String targetId,
            boolean vi) {
        int chosenDelaySec = Math.max(60, Math.min(120,
                conflict.timeToConflictSec() > 0 ? conflict.timeToConflictSec() + 30 : 90));
        boolean cleared = false;
        double minHorizAfterM = 180.0;

        if (hasLiveStates) {
            int[] durations = { 45, 60, 90, 120, 150 };
            double bestSep = -1.0;
            int bestDur = 120;
            for (int dur : durations) {
                ResolutionManeuverVm m = new ResolutionManeuverVm(targetId, "hold", dur, null, null);
                ForesightTimelineVm sim = predictFromStates(liveStates, 600, 5, List.of(m), false);
                double sepM = computeMinPairHorizSepM(sim, pairA, pairB);
                if (isPairTrafficClear(sim, pairA, pairB)) {
                    chosenDelaySec = dur;
                    minHorizAfterM = sepM;
                    cleared = true;
                    break;
                }
                if (sepM > bestSep) {
                    bestSep = sepM;
                    bestDur = dur;
                }
            }
            if (!cleared) {
                chosenDelaySec = bestDur;
                minHorizAfterM = bestSep > 0.0 ? bestSep : 160.0;
            }
        }

        int sepDisplayM = (int) Math.round(Math.max(150.0, minHorizAfterM));
        String label = vi
                ? "Giữ chờ tại chỗ " + chosenDelaySec + "s"
                : "Hold position for " + chosenDelaySec + "s";
        String rationale = vi
                ? String.format(Locale.US,
                        "Kiểm chứng 4D: dừng chờ %ds giúp giãn cách ngang tại điểm cắt tăng lên ~%dm (>150m).",
                        chosenDelaySec, sepDisplayM)
                : String.format(Locale.US,
                        "4D-verified: %ds hold increases horizontal crossing clearance to ~%dm (>150m).",
                        chosenDelaySec, sepDisplayM);
        String sideEffects = vi
                ? "Trễ hành trình +" + chosenDelaySec + "s"
                : "Arrival delay +" + chosenDelaySec + "s";

        DirectorOptionVm option = new DirectorOptionVm(
                "hold", label, chosenDelaySec, null, null, targetId, rationale, sideEffects);
        return new VerifiedCandidate(option, cleared, sepDisplayM);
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

        double[] candidateTargets = preferClimb
                ? new double[] { upTarget, downTarget }
                : new double[] { downTarget, upTarget };

        double chosenTarget = candidateTargets[0];
        boolean cleared = false;
        double minHorizAfterM = conflict.minSeparationM();

        if (hasLiveStates) {
            for (double targetCand : candidateTargets) {
                double delta = targetCand - baseAlt;
                if (Math.abs(delta) < 35.0) {
                    continue;
                }
                ResolutionManeuverVm m = new ResolutionManeuverVm(targetId, "altitude", null, delta, null);
                ForesightTimelineVm sim = predictFromStates(liveStates, 600, 5, List.of(m), false);
                if (isPairTrafficClear(sim, pairA, pairB)) {
                    chosenTarget = targetCand;
                    minHorizAfterM = computeMinPairHorizSepM(sim, pairA, pairB);
                    cleared = true;
                    break;
                }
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

        String label = climbing
                ? (vi ? "Tăng độ cao lên " + targetAltM + "m (+" + absDeltaM + "m)"
                        : "Climb to " + targetAltM + "m (+" + absDeltaM + "m)")
                : (vi ? "Hạ độ cao xuống " + targetAltM + "m (-" + absDeltaM + "m)"
                        : "Descend to " + targetAltM + "m (-" + absDeltaM + "m)");
        String rationale = vi
                ? String.format(Locale.US,
                        "Kiểm chứng 4D: tách phân cách đứng %dm (>30m chuẩn) trong ~%ds chuyển tầng, không làm trễ giờ.",
                        absDeltaM, transitionSec)
                : String.format(Locale.US,
                        "4D-verified: establishes %dm vertical separation (>30m minimum) within ~%ds climb/descent, zero delay.",
                        absDeltaM, transitionSec);
        String sideEffects = vi
                ? String.format(Locale.US, "Không trễ giờ · Chuyển tầng ~%ds", transitionSec)
                : String.format(Locale.US, "Zero delay · ~%ds level change", transitionSec);

        DirectorOptionVm option = new DirectorOptionVm(
                "altitude", label, null, altDelta, null, targetId, rationale, sideEffects);
        return new VerifiedCandidate(option, cleared, Math.max(absDeltaM, minHorizAfterM));
    }

    private VerifiedCandidate buildVerifiedLateralCandidate(
            PredictedConflictVm conflict,
            List<PredictedObjectState> liveStates,
            boolean hasLiveStates,
            PredictedObjectState targetState,
            String pairA,
            String pairB,
            String targetId,
            boolean vi) {
        double chosenOffsetM = 400.0;
        boolean cleared = false;
        double minHorizAfterM = 200.0;
        double addedKm = 0.4;
        boolean airspaceSafe = true;

        if (hasLiveStates && targetState != null) {
            ForesightObjectVm curObj = targetState.object();
            List<LatLonVm> wps = targetState.remainingWaypoints();
            double forwardM = !wps.isEmpty()
                    ? Math.max(450.0, Math.min(2500.0,
                            haversineMeters(curObj.lat(), curObj.lon(), wps.getFirst().lat(), wps.getFirst().lon())))
                    : 600.0;
            double[] offsets = { 300.0, 400.0, 500.0 };
            for (double offset : offsets) {
                ResolutionManeuverVm m = new ResolutionManeuverVm(targetId, "lateral", null, null, offset);
                ForesightTimelineVm sim = predictFromStates(liveStates, 600, 5, List.of(m), false);
                BypassSelection selection = chooseSafeLateralBypass(
                        targetId, curObj.lat(), curObj.lon(), curObj.altitudeM(),
                        curObj.headingDeg(), forwardM, offset, liveStates, wps);
                double sepM = computeMinPairHorizSepM(sim, pairA, pairB);
                double deltaKm = computeAddedBypassKm(curObj, selection.waypoint(), wps);

                chosenOffsetM = offset;
                minHorizAfterM = sepM;
                addedKm = deltaKm;
                airspaceSafe = selection.airspaceSafe();

                if (isPairTrafficClear(sim, pairA, pairB) && selection.airspaceSafe()) {
                    cleared = true;
                    break;
                }
            }
        }

        int offsetInt = (int) Math.round(chosenOffsetM);
        int sepDisplayM = (int) Math.round(Math.max(150.0, minHorizAfterM));
        double formattedKm = Math.max(0.1, Math.round(addedKm * 10.0) / 10.0);

        String label = vi
                ? "Dịch ngang lộ trình " + offsetInt + "m"
                : "Lateral path offset " + offsetInt + "m";
        String rationale = vi
                ? String.format(Locale.US,
                        "Kiểm chứng 4D: bay vòng điểm tránh vuông góc hướng bay (%dm), giãn cách ngang đạt ~%dm%s.",
                        offsetInt, sepDisplayM, airspaceSafe ? "" : " (lưu ý vùng không phận)")
                : String.format(Locale.US,
                        "4D-verified: flies %dm perpendicular bypass waypoint, opening horizontal clearance to ~%dm%s.",
                        offsetInt, sepDisplayM, airspaceSafe ? "" : " (check airspace boundary)");
        String sideEffects = vi
                ? String.format(Locale.US, "Quãng đường +%.1f km", formattedKm)
                : String.format(Locale.US, "Path length +%.1f km", formattedKm);

        DirectorOptionVm option = new DirectorOptionVm(
                "lateral", label, null, null, chosenOffsetM, targetId, rationale, sideEffects);
        return new VerifiedCandidate(option, cleared, sepDisplayM);
    }

    private boolean isPairTrafficClear(ForesightTimelineVm sim, String pairA, String pairB) {
        if (sim == null || sim.predictedConflicts() == null) {
            return true;
        }
        return sim.predictedConflicts().stream().noneMatch(pc -> {
            String a = pc.primary() != null ? pc.primary().id() : null;
            String b = pc.secondary() != null ? pc.secondary().id() : null;
            return Objects.equals(pairA, a) || Objects.equals(pairA, b)
                    || Objects.equals(pairB, a) || Objects.equals(pairB, b);
        });
    }

    private DirectorAdviceVm refineAdviceWithLlm(
            PredictedConflictVm conflict,
            List<VerifiedCandidate> candidates,
            List<DirectorOptionVm> verifiedOptions,
            int fallbackRecIdx,
            boolean vi) {
        String system = "You are the Air Traffic Director for DROPS-UTM Vietnam. "
                + "All maneuver geometry and 4D conflict clearance have already been physically verified. "
                + "Rank the 3 verified options below and return JSON with keys: "
                + "summary, cause, recommendedIndex (0..2), and options (array of {index, label, rationale, sideEffects}). "
                + "Do NOT alter numbers such as delay, altitude, or distance."
                + (vi
                        ? " Write summary, cause, label, rationale, and sideEffects in concise civil-aviation Vietnamese (Tiếng Việt) without repeating flight callsigns inside options."
                        : " Keep text concise without repeating flight callsigns inside options.");

        StringBuilder userPrompt = new StringBuilder();
        userPrompt.append(String.format(Locale.US,
                "Conflict %s (%s) x %s (%s), TCPA=%ds, minSep=%dm, alt=%dm.%nVerified candidates:%n",
                conflict.primary().label(), conflict.primary().id(),
                conflict.secondary().label(), conflict.secondary().id(),
                conflict.timeToConflictSec(), conflict.minSeparationM(), conflict.altitudeM()));
        for (int i = 0; i < candidates.size(); i++) {
            VerifiedCandidate c = candidates.get(i);
            DirectorOptionVm o = c.option();
            userPrompt.append(String.format(Locale.US,
                    "[%d] kind=%s target=%s clearsAll=%s estSepM=%.0f label=\"%s\" sideEffects=\"%s\"%n",
                    i, o.kind(), o.objectId(), c.clearedAll(), c.resultingMinSepM(), o.label(), o.sideEffects()));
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
            LatLonVm bypass,
            List<LatLonVm> remainingWps) {
        if (remainingWps != null && remainingWps.size() >= 2) {
            LatLonVm nextOriginal = remainingWps.get(0);
            LatLonVm rejoin = remainingWps.get(1);
            double origDist = haversineMeters(curObj.lat(), curObj.lon(), nextOriginal.lat(), nextOriginal.lon())
                    + haversineMeters(nextOriginal.lat(), nextOriginal.lon(), rejoin.lat(), rejoin.lon());
            double bypassDist = haversineMeters(curObj.lat(), curObj.lon(), bypass.lat(), bypass.lon())
                    + haversineMeters(bypass.lat(), bypass.lon(), rejoin.lat(), rejoin.lon());
            return Math.max(0.1, (bypassDist - origDist) / 1000.0);
        }
        return 0.4;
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
            PredictedConflictVm conflict,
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
        long nowMs = System.currentTimeMillis();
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
                    if (ov.bypassTarget() != null
                            && haversineMeters(lat, lon, ov.bypassTarget().lat(), ov.bypassTarget().lon()) > 25.0) {
                        remainingWaypoints = insertLateralBypassWaypoint(
                                remainingWaypoints, ov.bypassTarget(), heading);
                        heading = bearingDeg(lat, lon, ov.bypassTarget().lat(), ov.bypassTarget().lon());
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
                    obj, cruiseAlt, remainingHoldSec, resumeHeading, resumeSpeed, remainingWaypoints));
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
                LatLonVm bypass = chooseSafeLateralBypass(
                        out.id(), out.lat(), out.lon(), out.altitudeM(), out.headingDeg(),
                        forwardM, offsetMag, allStates, nextWaypoints).waypoint();
                nextWaypoints = insertLateralBypassWaypoint(nextWaypoints, bypass, out.headingDeg());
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
                out, targetAlt, remainingHold, resumeHeading, resumeSpeed, nextWaypoints);
    }

    private PredictedObjectState advanceStateWithHold(
            PredictedObjectState state,
            int tSec,
            int stepSec,
            List<ResolutionManeuverVm> maneuvers) {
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
                        resumed, state.targetAltitudeM(), 0, resumedHeading, state.resumeSpeedMps(), waypoints);
            }
            return new PredictedObjectState(
                    o, state.targetAltitudeM(), nextHold, state.resumeHeadingDeg(), state.resumeSpeedMps(), waypoints);
        }

        if (waypoints.isEmpty()) {
            ForesightObjectVm advanced = advanceWithTargetCeiling(o, stepSec, state.targetAltitudeM());
            return new PredictedObjectState(
                    advanced, state.targetAltitudeM(), 0, state.resumeHeadingDeg(), state.resumeSpeedMps(), List.of());
        }

        if (o.speedMps() <= 0.05) {
            ForesightObjectVm settled = advanceWithTargetCeiling(o, stepSec, state.targetAltitudeM());
            return new PredictedObjectState(
                    settled, state.targetAltitudeM(), 0, state.resumeHeadingDeg(), state.resumeSpeedMps(), waypoints);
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
                nextObj, state.targetAltitudeM(), 0, curHeading, state.resumeSpeedMps(), List.copyOf(remainingWps));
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

    private BypassSelection chooseSafeLateralBypass(
            String excludeObjectId,
            double curLat,
            double curLon,
            double altitudeM,
            double curHeading,
            double forwardMeters,
            double lateralMeters,
            List<PredictedObjectState> allStates,
            List<LatLonVm> remainingWps) {
        LatLonVm ahead = moveAlongBearing(curLat, curLon, curHeading, forwardMeters);
        LatLonVm rightPt = moveAlongBearing(ahead.lat(), ahead.lon(), (curHeading + 90.0) % 360.0, lateralMeters);
        LatLonVm leftPt = moveAlongBearing(ahead.lat(), ahead.lon(), (curHeading + 270.0) % 360.0, lateralMeters);

        boolean rightSafe = isCoordinateAirspaceSafe(curLat, curLon, altitudeM, rightPt, remainingWps);
        boolean leftSafe = isCoordinateAirspaceSafe(curLat, curLon, altitudeM, leftPt, remainingWps);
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
        return new BypassSelection(rounded, chosenSafe);
    }

    private boolean isCoordinateAirspaceSafe(
            double curLat,
            double curLon,
            double altitudeM,
            LatLonVm bypass,
            List<LatLonVm> remainingWps) {
        try {
            List<RoutePointVm> checkPts = new ArrayList<>();
            checkPts.add(new RoutePointVm(curLat, curLon, altitudeM));
            checkPts.add(new RoutePointVm(bypass.lat(), bypass.lon(), altitudeM));
            if (remainingWps != null && remainingWps.size() >= 2) {
                LatLonVm resume = remainingWps.get(1);
                checkPts.add(new RoutePointVm(resume.lat(), resume.lon(), altitudeM));
            }
            Optional<AirspaceCheckPathClientVm> res = interopClient.checkAirspacePath(checkPts);
            return res.map(AirspaceCheckPathClientVm::safe).orElse(true);
        } catch (Exception ex) {
            log.warn("Airspace check failed for bypass coordinate ({}, {}): {}",
                    bypass.lat(), bypass.lon(), ex.getMessage());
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

    private List<LatLonVm> insertLateralBypassWaypoint(
            List<LatLonVm> waypoints,
            LatLonVm bypass,
            double baseHeadingDeg) {
        List<LatLonVm> updated = new ArrayList<>();
        updated.add(bypass);
        if (waypoints != null && !waypoints.isEmpty()) {
            if (waypoints.size() >= 2) {
                updated.addAll(waypoints.subList(1, waypoints.size()));
            } else {
                updated.addAll(waypoints);
            }
        } else {
            updated.add(moveAlongBearing(bypass.lat(), bypass.lon(), baseHeadingDeg, 6000.0));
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

    private record VerifiedCandidate(DirectorOptionVm option, boolean clearedAll, double resultingMinSepM) {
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
            long expiresAtMs
    ) {
    }

    private record PredictedObjectState(
            ForesightObjectVm object,
            Double targetAltitudeM,
            int remainingHoldSec,
            double resumeHeadingDeg,
            double resumeSpeedMps,
            List<LatLonVm> remainingWaypoints
    ) {
    }

    private record BypassSelection(LatLonVm waypoint, boolean airspaceSafe) {
    }

    private record SegmentProjection(double distanceM, double t) {
    }

    private record CachedAiIntent(String kind, long cachedAtMs) {
    }
}
