package com.utm.intelligence.foresight.application;

import com.utm.intelligence.foresight.api.viewmodel.ForesightApplyPostVm;
import com.utm.intelligence.foresight.api.viewmodel.ForesightTimelineVm;
import com.utm.intelligence.foresight.api.viewmodel.LatLonVm;
import com.utm.intelligence.foresight.api.viewmodel.ResolutionManeuverVm;
import com.utm.intelligence.foresight.application.port.ForesightStateStore;
import com.utm.intelligence.foresight.domain.ForesightRiskScorer;
import com.utm.intelligence.foresight.domain.HorizontalCpaEstimator;
import com.utm.intelligence.foresight.domain.RouteWaypointExtractor;
import com.utm.intelligence.foresight.domain.model.ForesightConstants;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.ActiveManeuverOverride;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.AgentState;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.BypassSelection;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.GeoPoint;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.InitialRouteVector;
import com.utm.intelligence.foresight.domain.model.ForesightGeoMath;
import com.utm.intelligence.shared.model.FlightClientVm;
import com.utm.intelligence.shared.model.TelemetryClientVm;
import com.utm.intelligence.shared.port.IntelligenceInteropClientService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
@Slf4j
public class ForesightManeuverExecutionUseCase {

    private final IntelligenceInteropClientService interopClient;
    private final ForesightStateStore stateStore;
    private final ForesightStateGatherer stateGatherer;
    private final ForesightPredictionUseCase predictionUseCase;
    private final ForesightResumeTimerCoordinator timerCoordinator;
    private final HorizontalCpaEstimator cpaEstimator;
    private final ForesightLateralResolutionHelper lateralHelper;
    private final Clock clock;

    public ForesightManeuverExecutionUseCase(
            IntelligenceInteropClientService interopClient,
            ForesightStateStore stateStore,
            ForesightStateGatherer stateGatherer,
            ForesightPredictionUseCase predictionUseCase,
            ForesightResumeTimerCoordinator timerCoordinator,
            HorizontalCpaEstimator cpaEstimator,
            ForesightLateralResolutionHelper lateralHelper,
            Clock clock) {
        this.interopClient = interopClient;
        this.stateStore = stateStore;
        this.stateGatherer = stateGatherer;
        this.predictionUseCase = predictionUseCase;
        this.timerCoordinator = timerCoordinator;
        this.cpaEstimator = cpaEstimator;
        this.lateralHelper = lateralHelper;
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    public ForesightTimelineVm applyResolution(ForesightApplyPostVm postVm) {
        if (postVm == null || postVm.maneuver() == null || postVm.maneuver().objectId() == null) {
            return predictionUseCase.predict(
                    postVm != null ? postVm.horizon() : null,
                    postVm != null ? postVm.step() : null,
                    List.of());
        }
        executeResolutionManeuver(postVm, true, null, null, null);
        return predictionUseCase.predict(postVm.horizon(), postVm.step(), List.of());
    }

    public void executeResolutionManeuver(
            ForesightApplyPostVm postVm,
            boolean allowDeferredAltitudeArming,
            List<AgentState> precomputedStates,
            LatLonVm conflictLocation,
            BypassSelection verifiedBypass) {
        if (postVm == null || postVm.maneuver() == null || postVm.maneuver().objectId() == null) {
            return;
        }
        ResolutionManeuverVm m = postVm.maneuver();
        String objectId = m.objectId().trim();
        long nowMs = clock.millis();

        if (objectId.startsWith("flight:")) {
            executeLiveFlightManeuver(
                    postVm, m, objectId, allowDeferredAltitudeArming, precomputedStates, conflictLocation, verifiedBypass, nowMs);
        } else if (objectId.startsWith("demo:")) {
            executeDemoObjectManeuver(postVm, m, objectId, nowMs);
        }
    }

    private void executeLiveFlightManeuver(
            ForesightApplyPostVm postVm, ResolutionManeuverVm m, String objectId,
            boolean allowDeferredAltitudeArming, List<AgentState> precomputedStates,
            LatLonVm conflictLocation, BypassSelection verifiedBypass, long nowMs) {
        String flightId = objectId.substring("flight:".length()).trim();
        String partnerFlightId = ForesightRiskScorer.extractPartnerFlightId(postVm.conflictId(), objectId);
        FlightClientVm flight = interopClient.getFlightById(flightId).orElse(null);
        if (flight == null || flight.droneId() == null || flight.droneId().isBlank()) {
            return;
        }
        TelemetryClientVm tel = interopClient.getLatestTelemetryByFlight(flightId).orElse(null);
        List<List<Double>> plannedCoords = flight.plannedRoute() != null ? flight.plannedRoute().coordinates() : null;
        InitialRouteVector routeVec = RouteWaypointExtractor.extractInitialRouteVector(plannedCoords);
        double curLat = (tel != null && tel.latitude() != null)
                ? tel.latitude() : (routeVec != null ? routeVec.lat() : 10.7769);
        double curLon = (tel != null && tel.longitude() != null)
                ? tel.longitude() : (routeVec != null ? routeVec.lon() : 106.7009);
        double baseCruiseAlt = flight.cruisingAltitudeM() != null && flight.cruisingAltitudeM() > 0.0
                ? flight.cruisingAltitudeM()
                : (tel != null && tel.altitude() != null && tel.altitude() > 20.0
                        ? tel.altitude() : ForesightConstants.DEMO_CRUISE_ALT_M);
        double curHeading = (tel != null && tel.heading() != null && tel.speed() != null && tel.speed() >= 1.0)
                ? tel.heading() : (routeVec != null ? routeVec.headingDeg() : 90.0);
        String flightLabel = flight.flightNumber() != null && !flight.flightNumber().isBlank()
                ? flight.flightNumber() : flightId;

        String kind = m.kind() != null ? m.kind().trim().toLowerCase(Locale.ROOT) : "";
        switch (kind) {
            case "altitude" -> applyAltitudeManeuver(postVm, m, objectId, flight, flightId, partnerFlightId,
                    flightLabel, baseCruiseAlt, allowDeferredAltitudeArming, nowMs);
            case "speed" -> applySpeedManeuver(postVm, m, objectId, flight, flightId, partnerFlightId,
                    flightLabel, baseCruiseAlt, tel, nowMs);
            case "hold" -> applyHoldManeuver(postVm, m, objectId, flight, flightId, partnerFlightId,
                    baseCruiseAlt, curHeading, nowMs);
            case "lateral" -> applyLateralManeuver(postVm, m, objectId, flight, flightId, partnerFlightId,
                    curLat, curLon, baseCruiseAlt, curHeading, precomputedStates, conflictLocation, verifiedBypass, nowMs);
            default -> log.warn("Unsupported Foresight resolution kind: {}", kind);
        }
    }

    private void applyAltitudeManeuver(
            ForesightApplyPostVm postVm, ResolutionManeuverVm m, String objectId, FlightClientVm flight,
            String flightId, String partnerFlightId, String flightLabel, double baseCruiseAlt,
            boolean allowDeferredArming, long nowMs) {
        double delta = m.altitudeDeltaM() != null ? m.altitudeDeltaM() : -50.0;
        double candidateAlt = baseCruiseAlt + delta;
        double targetAlt = Math.round(candidateAlt < 35.0
                ? Math.min(145.0, baseCruiseAlt + Math.max(45.0, Math.abs(delta)))
                : Math.max(35.0, Math.min(145.0, candidateAlt)));
        int leadSec = cpaEstimator.computeAltitudeTacticalLeadSec(baseCruiseAlt, targetAlt);
        int liveTcpaSec = -1;
        if (allowDeferredArming) {
            List<AgentState> preStates = stateGatherer.gatherNowState();
            AgentState selfState = ForesightGeoMath.findStateById(preStates, objectId);
            if (selfState != null) {
                String partnerObjId = partnerFlightId != null && !partnerFlightId.isBlank()
                        ? "flight:" + partnerFlightId : null;
                liveTcpaSec = cpaEstimator.estimateHorizontalCpaSec(
                        HorizontalCpaEstimator.withCleanAltitudeProbe(selfState, baseCruiseAlt),
                        preStates, baseCruiseAlt, partnerObjId, ForesightConstants.AUTO_MONITOR_HORIZON_SEC);
            }
        }

        if (allowDeferredArming && liveTcpaSec > leadSec) {
            timerCoordinator.cancelScheduledManeuverForObject(objectId);
            markConflictResolvedCooldown(postVm.conflictId(), nowMs);
            long activateAtMs = nowMs + (liveTcpaSec - leadSec) * 1000L;
            long armedTtlMs = (liveTcpaSec + ForesightConstants.ALTITUDE_RESUME_MAX_WAIT_SEC + 60L) * 1000L;
            ActiveManeuverOverride armed = new ActiveManeuverOverride(
                    "altitude", targetAlt, null, null, null, null, List.of(),
                    nowMs + armedTtlMs, baseCruiseAlt, nowMs, true, activateAtMs, partnerFlightId, leadSec, flightLabel, null);
            stateStore.putManeuverOverride(objectId, armed);
            timerCoordinator.scheduleArmedAltitudeActivation(
                    objectId, flight.droneId(), flightId, partnerFlightId,
                    targetAlt, baseCruiseAlt, leadSec, activateAtMs, armed);
            log.info("Armed tactical altitude maneuver for {} (flightId={}, targetAlt={}m, liveTcpa={}s, leadSec={}s)",
                    objectId, flightId, targetAlt, liveTcpaSec, leadSec);
            return;
        }

        boolean dispatched = interopClient.sendDroneCommand(
                flight.droneId(), flightId, "SET_ALTITUDE", 1, Map.of("targetAltitude", targetAlt));
        if (!dispatched) {
            throw new IllegalStateException("C2 command SET_ALTITUDE failed to dispatch for flight " + flightId);
        }
        timerCoordinator.cancelScheduledManeuverForObject(objectId);
        markConflictResolvedCooldown(postVm.conflictId(), nowMs);
        long overrideTtlMs = (ForesightConstants.ALTITUDE_RESUME_MAX_WAIT_SEC + 30L) * 1000L;
        ActiveManeuverOverride altOverride = new ActiveManeuverOverride(
                "altitude", targetAlt, null, null, null, null, List.of(),
                nowMs + overrideTtlMs, baseCruiseAlt, nowMs, false, null, partnerFlightId, leadSec, flightLabel, null);
        stateStore.putManeuverOverride(objectId, altOverride);
        timerCoordinator.scheduleAltitudeClearOfConflictResume(
                objectId, flight.droneId(), flightId, partnerFlightId, baseCruiseAlt, nowMs, altOverride);
        interopClient.resolveConflictsForFlight(
                flightId, partnerFlightId, "altitude_change", Map.of("targetAltitude", targetAlt));
    }

    private void applySpeedManeuver(
            ForesightApplyPostVm postVm, ResolutionManeuverVm m, String objectId, FlightClientVm flight,
            String flightId, String partnerFlightId, String flightLabel, double baseCruiseAlt,
            TelemetryClientVm tel, long nowMs) {
        double defaultSpeed = (flight.flightNumber() != null
                && flight.flightNumber().toUpperCase(Locale.ROOT).startsWith("FL-DEMO-"))
                        ? ForesightConstants.DEMO_CRUISE_SPEED_MPS : 15.0;
        double baseCruiseSpeed = (tel != null && tel.speed() != null && tel.speed() >= 8.0)
                ? Math.round(tel.speed() * 10.0) / 10.0 : defaultSpeed;
        double requestedSpeed = m.targetSpeedMps() != null
                ? m.targetSpeedMps() : Math.max(6.0, Math.round(baseCruiseSpeed * 0.75));
        double targetSpeed = Math.max(4.0, Math.min(22.0, requestedSpeed));
        boolean dispatched = interopClient.sendDroneCommand(
                flight.droneId(), flightId, "CONFIGURE", 2,
                Map.of("targetSpeedMps", targetSpeed, "speed", targetSpeed));
        if (!dispatched) {
            throw new IllegalStateException("C2 command CONFIGURE (speed) failed to dispatch for flight " + flightId);
        }
        timerCoordinator.cancelScheduledManeuverForObject(objectId);
        markConflictResolvedCooldown(postVm.conflictId(), nowMs);
        long overrideTtlMs = (ForesightConstants.SPEED_RESTORE_MAX_WAIT_SEC + 30L) * 1000L;
        ActiveManeuverOverride speedOverride = new ActiveManeuverOverride(
                "speed", baseCruiseAlt, null, null, targetSpeed, null, List.of(),
                nowMs + overrideTtlMs, baseCruiseAlt, nowMs, false, null, partnerFlightId, null, flightLabel, baseCruiseSpeed);
        stateStore.putManeuverOverride(objectId, speedOverride);
        timerCoordinator.scheduleSpeedClearOfConflictRestore(
                objectId, flight.droneId(), flightId, partnerFlightId, baseCruiseSpeed, nowMs, speedOverride);
        interopClient.resolveConflictsForFlight(
                flightId, partnerFlightId, "speed_adjustment",
                Map.of("targetSpeedMps", targetSpeed, "baseCruiseSpeedMps", baseCruiseSpeed));
    }

    private void applyHoldManeuver(
            ForesightApplyPostVm postVm, ResolutionManeuverVm m, String objectId, FlightClientVm flight,
            String flightId, String partnerFlightId, double baseCruiseAlt, double curHeading, long nowMs) {
        int delaySec = m.delaySec() != null && m.delaySec() > 0 ? m.delaySec() : 120;
        boolean dispatched = interopClient.sendDroneCommand(
                flight.droneId(), flightId, "HOVER", 1, Map.of("durationSeconds", delaySec));
        if (!dispatched) {
            throw new IllegalStateException("C2 command HOVER failed to dispatch for flight " + flightId);
        }
        timerCoordinator.cancelScheduledManeuverForObject(objectId);
        markConflictResolvedCooldown(postVm.conflictId(), nowMs);
        ActiveManeuverOverride holdOverride = new ActiveManeuverOverride(
                "hold", baseCruiseAlt, nowMs + delaySec * 1000L, curHeading,
                ForesightConstants.DEMO_CRUISE_SPEED_MPS, null, nowMs + (delaySec + 5L) * 1000L);
        stateStore.putManeuverOverride(objectId, holdOverride);
        timerCoordinator.scheduleDelayedResume(objectId, flight.droneId(), flightId, holdOverride, delaySec);
        interopClient.resolveConflictsForFlight(flightId, partnerFlightId, "hold", Map.of("durationSeconds", delaySec));
    }

    private void applyLateralManeuver(
            ForesightApplyPostVm postVm, ResolutionManeuverVm m, String objectId, FlightClientVm flight,
            String flightId, String partnerFlightId, double curLat, double curLon, double baseCruiseAlt,
            double curHeading, List<AgentState> precomputedStates, LatLonVm conflictLocation,
            BypassSelection verifiedBypass, long nowMs) {
        double offsetMag = m.lateralOffsetM() != null && Math.abs(m.lateralOffsetM()) >= 100.0
                ? Math.abs(m.lateralOffsetM()) : 500.0;
        BypassSelection selection = verifiedBypass != null ? verifiedBypass : lateralHelper.resolveLateralSelection(
                objectId, flight, partnerFlightId, curLat, curLon, baseCruiseAlt, curHeading,
                offsetMag, precomputedStates, conflictLocation);
        GeoPoint bypass = selection.waypoint();
        double bypassBearing = ForesightGeoMath.bearingDeg(curLat, curLon, bypass.lat(), bypass.lon());
        double distToBypassM = ForesightGeoMath.haversineMeters(curLat, curLon, bypass.lat(), bypass.lon());
        long resumeAfterSec = Math.max(35L, Math.min(180L,
                Math.round(distToBypassM / ForesightConstants.DEMO_CRUISE_SPEED_MPS)));
        boolean dispatched = interopClient.sendDroneCommand(
                flight.droneId(), flightId, "GOTO", 1,
                Map.of("latitude", bypass.lat(), "longitude", bypass.lon(), "altitude", baseCruiseAlt));
        if (!dispatched) {
            throw new IllegalStateException("C2 command GOTO failed to dispatch for flight " + flightId);
        }
        timerCoordinator.cancelScheduledManeuverForObject(objectId);
        markConflictResolvedCooldown(postVm.conflictId(), nowMs);
        ActiveManeuverOverride lateralOverride = new ActiveManeuverOverride(
                "lateral", baseCruiseAlt, null, bypassBearing, ForesightConstants.DEMO_CRUISE_SPEED_MPS,
                bypass, selection.bypassWaypoints(), nowMs + (resumeAfterSec + 5L) * 1000L);
        stateStore.putManeuverOverride(objectId, lateralOverride);
        timerCoordinator.scheduleDelayedResume(objectId, flight.droneId(), flightId, lateralOverride, resumeAfterSec);
        Map<String, Object> resolveActions = new LinkedHashMap<>();
        resolveActions.put("latitude", bypass.lat());
        resolveActions.put("longitude", bypass.lon());
        resolveActions.put("offsetMeters", offsetMag);
        resolveActions.put("usedAStar", selection.usedAStar());
        resolveActions.put("waypointCount", selection.bypassWaypoints().size());
        interopClient.resolveConflictsForFlight(flightId, partnerFlightId, "reroute", resolveActions);
    }

    private void executeDemoObjectManeuver(ForesightApplyPostVm postVm, ResolutionManeuverVm m, String objectId, long nowMs) {
        markConflictResolvedCooldown(postVm.conflictId(), nowMs);
        String kind = m.kind() != null ? m.kind().trim().toLowerCase(Locale.ROOT) : "";
        if ("altitude".equals(kind) && m.altitudeDeltaM() != null) {
            stateStore.putManeuverOverride(objectId, new ActiveManeuverOverride(
                    "altitude", Math.max(30.0, 120.0 + m.altitudeDeltaM()), null, null, null,
                    null, List.of(), nowMs + 600_000L, 120.0, nowMs));
        } else if ("hold".equals(kind) && m.delaySec() != null) {
            stateStore.putManeuverOverride(objectId, new ActiveManeuverOverride(
                    "hold", null, nowMs + m.delaySec() * 1000L, null, 15.0,
                    null, nowMs + (m.delaySec() + 60L) * 1000L));
        }
    }

    private void markConflictResolvedCooldown(String conflictId, long nowMs) {
        if (conflictId != null && !conflictId.isBlank()) {
            stateStore.markConflictCooldown(conflictId, nowMs);
            stateStore.removeCachedAiIntent(conflictId);
        }
    }
}
