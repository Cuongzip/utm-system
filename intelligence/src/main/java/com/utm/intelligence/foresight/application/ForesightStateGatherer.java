package com.utm.intelligence.foresight.application;

import com.utm.intelligence.foresight.application.port.ForesightStateStore;
import com.utm.intelligence.foresight.domain.ForesightOverrideApplicator;
import com.utm.intelligence.foresight.domain.ForesightOverrideApplicator.AppliedOverrideState;
import com.utm.intelligence.foresight.domain.HorizontalCpaEstimator;
import com.utm.intelligence.foresight.domain.RouteWaypointExtractor;
import com.utm.intelligence.foresight.domain.model.ForesightConstants;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.ActiveManeuverOverride;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.AgentState;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.ForesightAgent;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.GeoPoint;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.InitialRouteVector;
import com.utm.intelligence.foresight.domain.model.ForesightGeoMath;
import com.utm.intelligence.shared.application.AsyncContextSupport;
import com.utm.intelligence.shared.model.AdsbAircraftClientVm;
import com.utm.intelligence.shared.model.FlightClientVm;
import com.utm.intelligence.shared.model.TelemetryClientVm;
import com.utm.intelligence.shared.port.IntelligenceInteropClientService;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Component
public class ForesightStateGatherer {

    private final IntelligenceInteropClientService interopClient;
    private final ForesightStateStore stateStore;
    private final HorizontalCpaEstimator cpaEstimator;
    private final Clock clock;

    public ForesightStateGatherer(
            IntelligenceInteropClientService interopClient,
            ForesightStateStore stateStore,
            HorizontalCpaEstimator cpaEstimator,
            Clock clock) {
        this.interopClient = interopClient;
        this.stateStore = stateStore;
        this.cpaEstimator = cpaEstimator;
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    public List<AgentState> gatherNowState() {
        return gatherNowState(false, null);
    }

    public List<AgentState> gatherNowState(boolean skipAdsbWhenNoUav) {
        return gatherNowState(skipAdsbWhenNoUav, null);
    }

    public List<AgentState> gatherNowState(boolean skipAdsbWhenNoUav, Map<String, Integer> refinedTcpaOut) {
        long nowMs = clock.millis();
        stateStore.evictExpiredManeuverOverrides(nowMs);

        Map<String, FlightClientVm> liveFlights = new LinkedHashMap<>();
        List<FlightClientVm> fetchedFlights = interopClient.getFlights("active,diverted", null);
        if (fetchedFlights != null) {
            for (FlightClientVm f : fetchedFlights) {
                if (f != null && f.id() != null) {
                    liveFlights.putIfAbsent(f.id(), f);
                }
            }
        }

        boolean hasDemoSeed = stateStore.getDemoStartedAtMs() != null && stateStore.getActiveDemoFlightIds().isEmpty();
        if (skipAdsbWhenNoUav && liveFlights.isEmpty() && !hasDemoSeed) {
            return List.of();
        }

        Map<String, TelemetryClientVm> activeTelemetryByFlight = Map.of();
        List<AdsbAircraftClientVm> aircraft;
        if (!liveFlights.isEmpty()) {
            SecurityContext callerContext = SecurityContextHolder.getContext();
            List<TelemetryClientVm> activeTelemetry;
            try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
                CompletableFuture<List<TelemetryClientVm>> telemetryFuture = CompletableFuture.supplyAsync(
                        AsyncContextSupport.withSecurityContext(callerContext, interopClient::getActiveTelemetry),
                        executor);
                CompletableFuture<List<AdsbAircraftClientVm>> adsbFuture = CompletableFuture.supplyAsync(
                        AsyncContextSupport.withSecurityContext(callerContext, interopClient::getAdsbAircraft),
                        executor);
                activeTelemetry = AsyncContextSupport.joinUnchecked(telemetryFuture);
                aircraft = AsyncContextSupport.joinUnchecked(adsbFuture);
            }
            if (activeTelemetry != null && !activeTelemetry.isEmpty()) {
                activeTelemetryByFlight = new LinkedHashMap<>();
                for (TelemetryClientVm item : activeTelemetry) {
                    if (item != null && item.flightId() != null && !item.flightId().isBlank()) {
                        activeTelemetryByFlight.putIfAbsent(item.flightId().trim(), item);
                    }
                }
            }
        } else {
            aircraft = interopClient.getAdsbAircraft();
        }

        List<AgentState> states = new ArrayList<>();
        for (FlightClientVm f : liveFlights.values()) {
            AgentState built = buildFlightAgentState(f, activeTelemetryByFlight, nowMs);
            if (built != null) {
                states.add(built);
            }
        }
        appendAdsbAircraftStates(states, aircraft);
        appendFallbackDemoSeedStates(states, nowMs);

        cpaEstimator.refineLiveOverrides(states, stateStore.getAllManeuverOverrides(), refinedTcpaOut);
        return states;
    }

    private AgentState buildFlightAgentState(
            FlightClientVm f, Map<String, TelemetryClientVm> activeTelemetryByFlight, long nowMs) {
        String objId = "flight:" + f.id();
        TelemetryClientVm t = activeTelemetryByFlight.get(f.id());
        if (t == null) {
            t = interopClient.getLatestTelemetryByFlight(f.id()).orElse(null);
        }
        List<List<Double>> plannedCoords = f.plannedRoute() != null ? f.plannedRoute().coordinates() : null;
        List<List<Double>> contingencyCoords = f.contingencyRoute() != null ? f.contingencyRoute().coordinates() : null;
        InitialRouteVector routeVec = RouteWaypointExtractor.extractInitialRouteVector(plannedCoords);
        String flightMode = t != null && t.flightMode() != null
                ? t.flightMode().trim().toUpperCase(Locale.ROOT)
                : "";
        boolean terminalLanding = RouteWaypointExtractor.isTerminalLandingMode(flightMode);
        boolean contingencyFlight = RouteWaypointExtractor.isContingencyFlight(f.status(), flightMode);
        if (contingencyFlight) {
            stateStore.removeManeuverOverride(objId);
        }
        ActiveManeuverOverride ov = contingencyFlight ? null : stateStore.getManeuverOverride(objId);

        double plannedCruiseAlt = (f.cruisingAltitudeM() != null && f.cruisingAltitudeM() > 0.0)
                ? f.cruisingAltitudeM()
                : ForesightConstants.DEMO_CRUISE_ALT_M;
        boolean isArmedAltitude = ov != null && "altitude".equals(ov.kind()) && ov.armed();
        double cruiseAlt = (ov != null && "altitude".equals(ov.kind()) && !ov.armed() && ov.targetAltitudeM() != null)
                ? ov.targetAltitudeM()
                : plannedCruiseAlt;
        Double returnCruiseAlt = (ov != null && "altitude".equals(ov.kind()) && ov.targetAltitudeM() != null)
                ? (ov.returnCruiseAltM() != null ? ov.returnCruiseAltM() : plannedCruiseAlt)
                : null;
        Long maneuverStartedAtMs = (ov != null && ("altitude".equals(ov.kind()) || "speed".equals(ov.kind()))
                && !ov.armed()) ? ov.startedAtMs() : null;
        int pendingAltDelaySec = 0;
        Double pendingTargetAltM = null;
        if (isArmedAltitude && ov.targetAltitudeM() != null) {
            pendingTargetAltM = ov.targetAltitudeM();
            pendingAltDelaySec = ov.activateAtMs() != null
                    ? Math.max(1, (int) Math.ceil((ov.activateAtMs() - nowMs) / 1000.0))
                    : 1;
        }
        double defaultSpeed = (f.flightNumber() != null
                && f.flightNumber().toUpperCase(Locale.ROOT).startsWith("FL-DEMO-"))
                        ? ForesightConstants.DEMO_CRUISE_SPEED_MPS
                        : 15.0;

        boolean hasLivePos = t != null && t.latitude() != null && t.longitude() != null;
        boolean inInitialPadTakeoff = !hasLivePos
                || (!contingencyFlight && ("TAKEOFF".equals(flightMode)
                        || ((t.speed() == null || t.speed() < 1.0)
                                && !"LOITER".equals(flightMode)
                                && (t.altitude() == null || t.altitude() < 25.0))));

        double lat, lon, alt, heading, speed, vertSpeed;
        if (inInitialPadTakeoff) {
            if (hasLivePos) {
                lat = t.latitude(); lon = t.longitude();
                alt = t.altitude() != null && t.altitude() > 1.0 ? t.altitude() : cruiseAlt;
            } else if (routeVec != null) {
                lat = routeVec.lat(); lon = routeVec.lon(); alt = cruiseAlt;
            } else {
                return null;
            }
            heading = routeVec != null ? routeVec.headingDeg() : (t != null && t.heading() != null ? t.heading() : 0.0);
            speed = defaultSpeed;
            vertSpeed = alt < cruiseAlt - 0.5 ? 3.5 : 0.0;
        } else if (terminalLanding) {
            lat = t.latitude(); lon = t.longitude();
            alt = t.altitude() != null ? t.altitude() : 0.0;
            heading = t.heading() != null ? t.heading() : 0.0;
            speed = 0.0;
            vertSpeed = (t.verticalSpeed() != null && t.verticalSpeed() < 0.0)
                    ? t.verticalSpeed() : (alt > 1.0 ? -3.0 : 0.0);
            cruiseAlt = 0.0;
        } else {
            lat = t.latitude(); lon = t.longitude();
            alt = t.altitude() != null ? t.altitude() : cruiseAlt;
            heading = t.heading() != null ? t.heading() : (routeVec != null ? routeVec.headingDeg() : 0.0);
            speed = t.speed() != null ? t.speed() : defaultSpeed;
            vertSpeed = t.verticalSpeed() != null ? t.verticalSpeed() : 0.0;
        }

        Double effectiveHeading = (!inInitialPadTakeoff && speed >= 1.0) ? heading : null;
        List<GeoPoint> remainingWaypoints = RouteWaypointExtractor.extractRemainingWaypoints(
                plannedCoords, contingencyCoords, lat, lon, effectiveHeading,
                contingencyFlight, flightMode, terminalLanding);
        if (!remainingWaypoints.isEmpty() && inInitialPadTakeoff) {
            heading = ForesightGeoMath.bearingDeg(
                    lat, lon, remainingWaypoints.getFirst().lat(), remainingWaypoints.getFirst().lon());
        } else if (contingencyFlight && !inInitialPadTakeoff && remainingWaypoints.isEmpty()
                && speed < 1.0 && alt <= 25.0) {
            speed = 0.0; cruiseAlt = 0.0;
            vertSpeed = alt > 1.0 ? Math.min(vertSpeed, -2.0) : 0.0;
        }

        double liveVert = (t != null && t.verticalSpeed() != null) ? t.verticalSpeed() : 0.0;
        AppliedOverrideState applied = ForesightOverrideApplicator.applyLiveOverride(
                ov, lat, lon, alt, heading, speed, vertSpeed, liveVert,
                cruiseAlt, plannedCruiseAlt, returnCruiseAlt, maneuverStartedAtMs,
                defaultSpeed, remainingWaypoints, nowMs);
        if (applied.evictStaleAltitudeOverride() && ov != null) {
            stateStore.removeManeuverOverride(objId, ov);
        }

        ForesightAgent obj = new ForesightAgent(
                objId, "drone", f.flightNumber() != null ? f.flightNumber() : f.id(),
                lat, lon, applied.alt(), applied.heading(), applied.speed(), applied.vertSpeed());
        return new AgentState(
                obj, applied.cruiseAlt(), applied.remainingHoldSec(), applied.resumeHeading(),
                applied.resumeSpeed(), applied.remainingWaypoints(),
                f.flightType(), t != null ? t.batteryPercentage() : null, applied.returnCruiseAlt(),
                applied.maneuverStartedAtMs(), pendingAltDelaySec, pendingTargetAltM,
                applied.remainingSpeedSec(), f.priority(), f.specialOperation(), f.status());
    }

    private void appendAdsbAircraftStates(List<AgentState> states, List<AdsbAircraftClientVm> aircraft) {
        if (aircraft == null) return;
        for (AdsbAircraftClientVm ac : aircraft) {
            if (Boolean.TRUE.equals(ac.onGround()) || ac.lat() == null || ac.lon() == null) continue;
            ForesightAgent acObj = new ForesightAgent(
                    "adsb:" + ac.hex(), "manned",
                    ac.callsign() != null && !ac.callsign().isBlank() ? ac.callsign().trim() : ac.hex(),
                    ac.lat(), ac.lon(),
                    (ac.altitudeFt() != null ? ac.altitudeFt() : 0.0) * ForesightConstants.FT_TO_M,
                    ac.trackDeg() != null ? ac.trackDeg() : 0.0,
                    (ac.groundSpeedKt() != null ? ac.groundSpeedKt() : 0.0) * ForesightConstants.KNOTS_TO_MPS,
                    (ac.verticalRateFpm() != null ? ac.verticalRateFpm() : 0.0) * ForesightConstants.FTMIN_TO_MPS);
            states.add(new AgentState(acObj, null, 0, acObj.headingDeg(), acObj.speedMps(), List.of()));
        }
    }

    private void appendFallbackDemoSeedStates(List<AgentState> states, long nowMs) {
        Long startedAt = stateStore.getDemoStartedAtMs();
        if (startedAt == null || !stateStore.getActiveDemoFlightIds().isEmpty()) {
            return;
        }
        double elapsedSec = Math.max(0.0, (nowMs - startedAt) / 1000.0);
        List<ForesightAgent> seeds = List.of(
                new ForesightAgent("demo:DRN-FORESIGHT-1", "demo", "DRN-FORESIGHT-1",
                        10.7425, 106.6659, 120.0, 45.0, 15.0, 0.0),
                new ForesightAgent("demo:DRN-FORESIGHT-2", "demo", "DRN-FORESIGHT-2",
                        10.7425, 106.7359, 85.0, 315.0, 15.0, 0.095));
        for (ForesightAgent seed : seeds) {
            ForesightAgent advanced = ForesightGeoMath.advance(seed, elapsedSec);
            ActiveManeuverOverride ov = stateStore.getManeuverOverride(advanced.id());
            Double demoTargetAlt = null, demoReturnAlt = null;
            Long demoStart = null;
            if (ov != null && "altitude".equals(ov.kind()) && ov.targetAltitudeM() != null) {
                demoTargetAlt = ov.targetAltitudeM();
                demoReturnAlt = ov.returnCruiseAltM() != null ? ov.returnCruiseAltM() : advanced.altitudeM();
                demoStart = ov.startedAtMs();
                advanced = new ForesightAgent(
                        advanced.id(), advanced.kind(), advanced.label(),
                        advanced.lat(), advanced.lon(), ov.targetAltitudeM(),
                        advanced.headingDeg(), advanced.speedMps(), 0.0);
            }
            states.add(new AgentState(
                    advanced, demoTargetAlt, 0, advanced.headingDeg(), advanced.speedMps(), List.of(),
                    null, null, demoReturnAlt, demoStart));
        }
    }
}
