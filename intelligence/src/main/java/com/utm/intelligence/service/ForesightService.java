package com.utm.intelligence.service;

import com.utm.commonlibrary.ai.LlmReasoningClient;
import com.utm.commonlibrary.utils.LocaleUtils;
import com.utm.intelligence.service.client.IntelligenceInteropClientService;
import com.utm.intelligence.viewmodel.IntelligenceDtos.AdsbAircraftClientVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.DemoFlightLaunchSpec;
import com.utm.intelligence.viewmodel.IntelligenceDtos.DemoStateVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.DirectorAdviceVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.DirectorOptionVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.FlightClientVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.ForesightApplyPostVm;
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
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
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

    private final IntelligenceInteropClientService interopClient;
    private final LlmReasoningClient llmReasoningClient;

    private final AtomicReference<Long> demoStartedAtMs = new AtomicReference<>(null);
    private final List<String> activeDemoFlightIds = new CopyOnWriteArrayList<>();
    private final Map<String, String> activeDemoDroneHubs = new ConcurrentHashMap<>();
    private final Map<String, ActiveManeuverOverride> activeManeuverOverrides = new ConcurrentHashMap<>();
    private final List<ScheduledFuture<?>> scheduledManeuverFutures = new CopyOnWriteArrayList<>();
    private final ScheduledExecutorService maneuverScheduler = Executors.newScheduledThreadPool(
            2, Thread.ofVirtual().name("foresight-maneuver-", 0).factory());

    @PreDestroy
    public void shutdown() {
        cancelScheduledManeuvers();
        maneuverScheduler.shutdownNow();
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
            HubClientVm arrShared = findHubByCode(activeHubs, "HUB-SGN-D7")
                    .filter(h -> !h.id().equals(dep1.id()) && !h.id().equals(dep2.id()))
                    .orElse(null);

            HubClientVm arr1 = arrShared != null ? arrShared : dep2;
            HubClientVm arr2 = arrShared != null ? arrShared : dep1;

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
                        interopClient.sendDroneCommand(
                                flight.droneId(),
                                flightId,
                                "SET_ALTITUDE",
                                1,
                                Map.of("targetAltitude", targetAlt));
                        activeManeuverOverrides.put(objectId, new ActiveManeuverOverride(
                                "altitude", targetAlt, null, null, null, nowMs + 25_000L));
                        interopClient.resolveConflictsForFlight(
                                flightId, "altitude_change", Map.of("targetAltitude", targetAlt));
                    }
                    case "hold" -> {
                        int delaySec = m.delaySec() != null && m.delaySec() > 0 ? m.delaySec() : 120;
                        interopClient.sendDroneCommand(
                                flight.droneId(),
                                flightId,
                                "HOVER",
                                1,
                                Map.of("durationSeconds", delaySec));
                        activeManeuverOverrides.put(objectId, new ActiveManeuverOverride(
                                "hold", baseCruiseAlt, nowMs + delaySec * 1000L, curHeading, DEMO_CRUISE_SPEED_MPS,
                                nowMs + (delaySec + 5L) * 1000L));
                        String droneId = flight.droneId();
                        Authentication callerAuth = SecurityContextHolder.getContext().getAuthentication();
                        ScheduledFuture<?> resumeFuture = maneuverScheduler.schedule(
                                () -> runWithFallbackAuth(callerAuth, () -> {
                                    activeManeuverOverrides.remove(objectId);
                                    interopClient.sendDroneCommand(droneId, flightId, "RESUME", 1, Map.of());
                                }),
                                delaySec,
                                TimeUnit.SECONDS);
                        scheduledManeuverFutures.add(resumeFuture);
                        interopClient.resolveConflictsForFlight(
                                flightId, "hold", Map.of("durationSeconds", delaySec));
                    }
                    case "lateral" -> {
                        double offsetMag = m.lateralOffsetM() != null && Math.abs(m.lateralOffsetM()) >= 100.0
                                ? Math.abs(m.lateralOffsetM())
                                : 500.0;
                        LatLonVm bypass = computeBestLateralBypassPoint(
                                flightId, curLat, curLon, curHeading, 450.0, offsetMag);
                        double bypassBearing = bearingDeg(curLat, curLon, bypass.lat(), bypass.lon());
                        interopClient.sendDroneCommand(
                                flight.droneId(),
                                flightId,
                                "GOTO",
                                1,
                                Map.of(
                                        "latitude", bypass.lat(),
                                        "longitude", bypass.lon(),
                                        "altitude", baseCruiseAlt));
                        activeManeuverOverrides.put(objectId, new ActiveManeuverOverride(
                                "lateral", baseCruiseAlt, null, bypassBearing, DEMO_CRUISE_SPEED_MPS,
                                nowMs + 15_000L));
                        String droneId = flight.droneId();
                        Authentication callerAuth = SecurityContextHolder.getContext().getAuthentication();
                        ScheduledFuture<?> resumeFuture = maneuverScheduler.schedule(
                                () -> runWithFallbackAuth(callerAuth, () -> {
                                    activeManeuverOverrides.remove(objectId);
                                    interopClient.sendDroneCommand(droneId, flightId, "RESUME", 1, Map.of());
                                }),
                                45L,
                                TimeUnit.SECONDS);
                        scheduledManeuverFutures.add(resumeFuture);
                        interopClient.resolveConflictsForFlight(
                                flightId,
                                "reroute",
                                Map.of("latitude", bypass.lat(), "longitude", bypass.lon(), "offsetMeters", offsetMag));
                    }
                    default -> log.warn("Unsupported Foresight resolution kind: {}", kind);
                }
            }
        } else if (objectId.startsWith("demo:")) {
            String kind = m.kind() != null ? m.kind().trim().toLowerCase(Locale.ROOT) : "";
            if ("altitude".equals(kind) && m.altitudeDeltaM() != null) {
                activeManeuverOverrides.put(objectId, new ActiveManeuverOverride(
                        "altitude", Math.max(30.0, 120.0 + m.altitudeDeltaM()), null, null, null,
                        nowMs + 600_000L));
            } else if ("hold".equals(kind) && m.delaySec() != null) {
                activeManeuverOverrides.put(objectId, new ActiveManeuverOverride(
                        "hold", null, nowMs + m.delaySec() * 1000L, null, 15.0,
                        nowMs + (m.delaySec() + 60L) * 1000L));
            }
        }

        return predict(postVm.horizon(), postVm.step(), List.of());
    }

    public ForesightTimelineVm predict(Integer horizonSec, Integer stepSec, List<ResolutionManeuverVm> maneuvers) {
        List<PredictedObjectState> states = gatherNowState();
        return predictFromStates(states, horizonSec, stepSec, maneuvers);
    }

    public ForesightTimelineVm predictFromObjects(
            List<ForesightObjectVm> input,
            Integer horizonOpt,
            Integer stepOpt,
            List<ResolutionManeuverVm> rawManeuvers) {
        List<PredictedObjectState> states = input.stream()
                .map(o -> new PredictedObjectState(o, null, 0, o.headingDeg(), o.speedMps()))
                .toList();
        return predictFromStates(states, horizonOpt, stepOpt, rawManeuvers);
    }

    private ForesightTimelineVm predictFromStates(
            List<PredictedObjectState> inputStates,
            Integer horizonOpt,
            Integer stepOpt,
            List<ResolutionManeuverVm> rawManeuvers) {
        int stepSec = clamp(stepOpt, MIN_STEP_SEC, MAX_STEP_SEC, 5);
        int horizonSec = clamp(horizonOpt, stepSec, MAX_HORIZON_SEC, 600);
        List<ResolutionManeuverVm> maneuvers = rawManeuvers != null
                ? rawManeuvers.stream().limit(MAX_MANEUVERS).toList()
                : List.of();

        List<PredictedObjectState> initialStates = inputStates.stream()
                .map(s -> applyInitialManeuver(s, maneuvers))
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

        List<PredictedConflictVm> predictedConflicts = new ArrayList<>();
        for (Map.Entry<String, CpaBest> entry : bestByPair.entrySet()) {
            String[] ids = entry.getKey().split("::", 2);
            ForesightObjectVm oa = byId.get(ids[0]);
            ForesightObjectVm ob = byId.get(ids[1]);
            CpaBest v = entry.getValue();
            predictedConflicts.add(new PredictedConflictVm(
                    "pc-" + entry.getKey(),
                    v.tSec(),
                    (int) Math.round(v.sepM()),
                    new LatLonVm(v.lat(), v.lon()),
                    (int) Math.round(v.altM()),
                    new ObjectRefVm(oa.id(), oa.label()),
                    new ObjectRefVm(ob.id(), ob.label())));
        }

        return new ForesightTimelineVm(
                ZonedDateTime.now().toString(),
                horizonSec,
                stepSec,
                initialObjects,
                frames,
                predictedConflicts);
    }

    public DirectorAdviceVm advise(PredictedConflictVm conflict) {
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

        if (llmReasoningClient != null && llmReasoningClient.isEnabled()) {
            String system = "You are the Air Traffic Director for DROPS-UTM Vietnam. "
                    + "Given a predicted conflict (<150m horizontal AND <30m vertical), return JSON with keys: "
                    + "summary, cause, recommendedIndex (0..2), and options (array of 3 objects with kind=hold|altitude|lateral, "
                    + "label, objectId, delaySec, altitudeDeltaM, lateralOffsetM, rationale, sideEffects). "
                    + "Size maneuvers so separation is completely cleared: altitude >= 40m change, hold >= 120s, lateral >= 300m."
                    + (vi
                            ? " Write summary, cause, and each option's label, rationale, and sideEffects in concise, professional civil-aviation Vietnamese (Tiếng Việt), while keeping each option's kind strictly equal to hold, altitude, or lateral."
                            : "");
            String user = String.format(Locale.US,
                    "Conflict between %s (%s) and %s (%s) in %ds, minSep=%dm at lat=%.4f, lon=%.4f, alt=%dm.",
                    conflict.primary().label(), conflict.primary().id(),
                    conflict.secondary().label(), conflict.secondary().id(),
                    conflict.timeToConflictSec(), conflict.minSeparationM(),
                    conflict.location().lat(), conflict.location().lon(), conflict.altitudeM());
            DirectorAdviceVm aiAdvice = llmReasoningClient.generateStructuredJson(
                    system, user, DirectorAdviceVm.class, 1024).orElse(null);
            if (aiAdvice != null && aiAdvice.options() != null && !aiAdvice.options().isEmpty()) {
                int clamped = Math.min(Math.max(0, aiAdvice.recommendedIndex()), aiAdvice.options().size() - 1);
                return new DirectorAdviceVm(
                        aiAdvice.summary(),
                        aiAdvice.cause(),
                        aiAdvice.options(),
                        clamped,
                        "ai");
            }
        }

        boolean shouldClimbInsteadOfDescend = conflict.altitudeM() < 80;
        double altDelta = shouldClimbInsteadOfDescend ? 50.0 : -50.0;
        String altLabel = shouldClimbInsteadOfDescend
                ? (vi
                        ? "Tăng độ cao " + conflict.primary().label() + " thêm 50m"
                        : "Climb " + conflict.primary().label() + " by 50m")
                : (vi
                        ? "Hạ độ cao " + conflict.primary().label() + " xuống 50m"
                        : "Descend " + conflict.primary().label() + " by 50m");

        List<DirectorOptionVm> options = List.of(
                new DirectorOptionVm(
                        "hold",
                        vi
                                ? "Giữ chờ " + conflict.secondary().label() + " trong 120 giây"
                                : "Hold " + conflict.secondary().label() + " for 120s",
                        120,
                        null,
                        null,
                        conflict.secondary().id(),
                        vi
                                ? "Trì hoãn " + conflict.secondary().label() + " 120 giây giúp " + conflict.primary().label()
                                        + " thoát qua điểm giao cắt trước với giãn cách ngang >150m."
                                : "Delaying " + conflict.secondary().label() + " by 120s lets " + conflict.primary().label()
                                        + " clear the crossing point first with >150m horizontal buffer.",
                        vi
                                ? "Tăng thời gian trễ 120 giây cho " + conflict.secondary().label() + "."
                                : "Adds 120s delay to " + conflict.secondary().label() + "."),
                new DirectorOptionVm(
                        "altitude",
                        altLabel,
                        null,
                        altDelta,
                        null,
                        conflict.primary().id(),
                        vi
                                ? "Thay đổi phân cách cao độ 50m khôi phục giãn cách đứng >30m tại điểm tiếp cận gần nhất CPA (dự báo ngang "
                                        + conflict.minSeparationM() + "m)."
                                : "A 50m vertical separation change restores >30m vertical clearance at CPA (predicted "
                                        + conflict.minSeparationM() + "m horizontal).",
                        vi
                                ? "Không gây trễ giờ đến; vẫn đảm bảo độ cao an toàn so với mặt đất (AGL)."
                                : "Zero arrival delay; maintains safe AGL clearance."),
                new DirectorOptionVm(
                        "lateral",
                        vi
                                ? "Dịch ngang lộ trình " + conflict.secondary().label() + " 500m"
                                : "Offset " + conflict.secondary().label() + " 500m laterally",
                        null,
                        null,
                        500.0,
                        conflict.secondary().id(),
                        vi
                                ? "Dịch ngang vuông góc 500m mở rộng khoảng cách CPA ngang vượt xa ngưỡng an toàn 150m."
                                : "A 500m perpendicular lateral offset opens horizontal CPA well beyond the 150m threshold.",
                        vi
                                ? "Quãng đường bay của " + conflict.secondary().label() + " dài hơn nhẹ."
                                : "Slightly longer path for " + conflict.secondary().label() + ".")
        );

        return new DirectorAdviceVm(
                vi
                        ? String.format(Locale.US, "Dự báo mất phân cách an toàn (%dm) giữa %s và %s sau %d giây.",
                                conflict.minSeparationM(), conflict.primary().label(),
                                conflict.secondary().label(), conflict.timeToConflictSec())
                        : String.format("Predicted loss of separation (%dm) between %s and %s in %ds.",
                                conflict.minSeparationM(), conflict.primary().label(),
                                conflict.secondary().label(), conflict.timeToConflictSec()),
                vi
                        ? conflict.secondary().label() + " hội tụ quỹ đạo với " + conflict.primary().label() + " gần điểm giao cắt."
                        : conflict.secondary().label() + " converging with " + conflict.primary().label() + " near the crossing point.",
                options,
                1,
                "deterministic");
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

        for (FlightClientVm f : liveFlights.values()) {
            String objId = "flight:" + f.id();
            TelemetryClientVm t = interopClient.getLatestTelemetryByFlight(f.id()).orElse(null);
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

            int remainingHoldSec = 0;
            double resumeHeading = heading;
            double resumeSpeed = speed > 0.5 ? speed : defaultSpeed;

            if (ov != null) {
                if ("altitude".equals(ov.kind()) && ov.targetAltitudeM() != null) {
                    double delta = ov.targetAltitudeM() - alt;
                    if (Math.abs(delta) > 1.0) {
                        vertSpeed = delta > 0.0 ? 4.0 : -3.5;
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
                } else if ("lateral".equals(ov.kind()) && ov.overrideHeadingDeg() != null) {
                    heading = ov.overrideHeadingDeg();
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
            states.add(new PredictedObjectState(obj, cruiseAlt, remainingHoldSec, resumeHeading, resumeSpeed));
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
            states.add(new PredictedObjectState(acObj, null, 0, acObj.headingDeg(), acObj.speedMps()));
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
                        advanced, null, 0, advanced.headingDeg(), advanced.speedMps()));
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
            List<ResolutionManeuverVm> maneuvers) {
        ForesightObjectVm out = state.object();
        Double targetAlt = state.targetAltitudeM();
        for (ResolutionManeuverVm m : maneuvers) {
            if (!out.id().equals(m.objectId())) {
                continue;
            }
            if ("altitude".equalsIgnoreCase(m.kind()) && m.altitudeDeltaM() != null) {
                double shiftedAlt = Math.max(0.0, out.altitudeM() + m.altitudeDeltaM());
                out = new ForesightObjectVm(
                        out.id(), out.kind(), out.label(), out.lat(), out.lon(),
                        shiftedAlt,
                        out.headingDeg(), out.speedMps(), 0.0);
                targetAlt = shiftedAlt;
            } else if ("lateral".equalsIgnoreCase(m.kind()) && m.lateralOffsetM() != null) {
                ForesightObjectVm side = new ForesightObjectVm(
                        out.id(), out.kind(), out.label(), out.lat(), out.lon(), out.altitudeM(),
                        (out.headingDeg() + 90.0) % 360.0, m.lateralOffsetM(), 0.0);
                ForesightObjectVm shifted = advance(side, 1.0);
                out = new ForesightObjectVm(
                        out.id(), out.kind(), out.label(), shifted.lat(), shifted.lon(),
                        out.altitudeM(), out.headingDeg(), out.speedMps(), out.verticalSpeedMps());
            }
        }
        return new PredictedObjectState(
                out, targetAlt, state.remainingHoldSec(), out.headingDeg(),
                out.speedMps() > 0.1 ? out.speedMps() : state.resumeSpeedMps());
    }

    private PredictedObjectState advanceStateWithHold(
            PredictedObjectState state,
            int tSec,
            int stepSec,
            List<ResolutionManeuverVm> maneuvers) {
        ForesightObjectVm o = state.object();
        for (ResolutionManeuverVm m : maneuvers) {
            if (o.id().equals(m.objectId()) && "hold".equalsIgnoreCase(m.kind()) && m.delaySec() != null) {
                if (tSec < m.delaySec()) {
                    return state;
                }
            }
        }

        if (state.remainingHoldSec() > 0) {
            int nextHold = Math.max(0, state.remainingHoldSec() - stepSec);
            if (nextHold == 0) {
                ForesightObjectVm resumed = new ForesightObjectVm(
                        o.id(), o.kind(), o.label(), o.lat(), o.lon(), o.altitudeM(),
                        state.resumeHeadingDeg(), state.resumeSpeedMps(), 0.0);
                return new PredictedObjectState(
                        resumed, state.targetAltitudeM(), 0, state.resumeHeadingDeg(), state.resumeSpeedMps());
            }
            return new PredictedObjectState(
                    o, state.targetAltitudeM(), nextHold, state.resumeHeadingDeg(), state.resumeSpeedMps());
        }

        ForesightObjectVm advanced = advanceWithTargetCeiling(o, stepSec, state.targetAltitudeM());
        return new PredictedObjectState(
                advanced, state.targetAltitudeM(), 0, state.resumeHeadingDeg(), state.resumeSpeedMps());
    }

    private ForesightObjectVm advanceWithTargetCeiling(
            ForesightObjectVm o,
            double dtSec,
            Double targetAltitudeM) {
        ForesightObjectVm raw = advance(o, dtSec);
        if (targetAltitudeM == null || Math.abs(o.verticalSpeedMps()) < 1e-4) {
            return raw;
        }
        double clampedAlt = raw.altitudeM();
        double nextVertSpeed = raw.verticalSpeedMps();
        if (o.verticalSpeedMps() > 0.0 && o.altitudeM() <= targetAltitudeM + 0.5 && clampedAlt >= targetAltitudeM) {
            clampedAlt = targetAltitudeM;
            nextVertSpeed = 0.0;
        } else if (o.verticalSpeedMps() < 0.0 && o.altitudeM() >= targetAltitudeM - 0.5
                && clampedAlt <= targetAltitudeM) {
            clampedAlt = targetAltitudeM;
            nextVertSpeed = 0.0;
        }
        return new ForesightObjectVm(
                raw.id(), raw.kind(), raw.label(), raw.lat(), raw.lon(),
                clampedAlt, raw.headingDeg(), raw.speedMps(), nextVertSpeed);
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

    private LatLonVm computeBestLateralBypassPoint(
            String flightId,
            double curLat,
            double curLon,
            double curHeading,
            double forwardMeters,
            double lateralMeters) {
        ForesightObjectVm base = new ForesightObjectVm(
                flightId, "drone", flightId, curLat, curLon, DEMO_CRUISE_ALT_M, curHeading, forwardMeters, 0.0);
        ForesightObjectVm ahead = advance(base, 1.0);

        ForesightObjectVm rightVec = new ForesightObjectVm(
                flightId, "drone", flightId, ahead.lat(), ahead.lon(), DEMO_CRUISE_ALT_M,
                (curHeading + 90.0) % 360.0, lateralMeters, 0.0);
        ForesightObjectVm leftVec = new ForesightObjectVm(
                flightId, "drone", flightId, ahead.lat(), ahead.lon(), DEMO_CRUISE_ALT_M,
                (curHeading + 270.0) % 360.0, lateralMeters, 0.0);
        ForesightObjectVm rightPt = advance(rightVec, 1.0);
        ForesightObjectVm leftPt = advance(leftVec, 1.0);

        double rightClearance = minDistanceToOtherFlights(flightId, rightPt.lat(), rightPt.lon());
        double leftClearance = minDistanceToOtherFlights(flightId, leftPt.lat(), leftPt.lon());
        ForesightObjectVm chosen = rightClearance >= leftClearance ? rightPt : leftPt;
        return new LatLonVm(
                Math.round(chosen.lat() * 1e6) / 1e6,
                Math.round(chosen.lon() * 1e6) / 1e6);
    }

    private double minDistanceToOtherFlights(String excludeFlightId, double lat, double lon) {
        double min = Double.MAX_VALUE;
        for (FlightClientVm other : interopClient.getFlights("active", null)) {
            if (other == null || other.id() == null || other.id().equals(excludeFlightId)) {
                continue;
            }
            TelemetryClientVm tel = interopClient.getLatestTelemetryByFlight(other.id()).orElse(null);
            if (tel != null && tel.latitude() != null && tel.longitude() != null) {
                min = Math.min(min, haversineMeters(lat, lon, tel.latitude(), tel.longitude()));
            }
        }
        return min;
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
        cancelScheduledManeuvers();
        activeManeuverOverrides.clear();
        demoStartedAtMs.set(null);
        List<String> flightsSnapshot = new ArrayList<>(activeDemoFlightIds);
        Map<String, String> dronesSnapshot = new LinkedHashMap<>(activeDemoDroneHubs);
        activeDemoFlightIds.clear();
        activeDemoDroneHubs.clear();
        interopClient.cleanupDemoScenario(flightsSnapshot, dronesSnapshot);
    }

    private void cancelScheduledManeuvers() {
        for (ScheduledFuture<?> future : scheduledManeuverFutures) {
            if (future != null) {
                future.cancel(false);
            }
        }
        scheduledManeuverFutures.clear();
    }

    private void runWithFallbackAuth(Authentication callerAuth, Runnable action) {
        boolean injected = false;
        if (callerAuth != null && SecurityContextHolder.getContext().getAuthentication() == null) {
            SecurityContextHolder.getContext().setAuthentication(callerAuth);
            injected = true;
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
            long expiresAtMs
    ) {
    }

    private record PredictedObjectState(
            ForesightObjectVm object,
            Double targetAltitudeM,
            int remainingHoldSec,
            double resumeHeadingDeg,
            double resumeSpeedMps
    ) {
    }
}
