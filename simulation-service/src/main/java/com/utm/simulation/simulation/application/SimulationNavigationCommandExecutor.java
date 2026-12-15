package com.utm.simulation.simulation.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.utm.simulation.simulation.application.SimulationManeuverExecutor.ManeuverOutcome;
import com.utm.simulation.simulation.domain.engine.CorridorRejoinPlanner;
import com.utm.simulation.simulation.domain.engine.TrajectoryRoutePlanner;
import com.utm.simulation.simulation.domain.model.SimulationSessionRuntime;
import com.utm.simulation.simulation.domain.model.SimulationStatus;
import com.utm.simulation.simulation.domain.model.SimulationWaypoint;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;

@Component
@Slf4j
public class SimulationNavigationCommandExecutor {

    private final SimulationCommandParser commandParser;
    private final TrajectoryRoutePlanner routePlanner;
    private final CorridorRejoinPlanner rejoinPlanner;

    public SimulationNavigationCommandExecutor(
            SimulationCommandParser commandParser,
            TrajectoryRoutePlanner routePlanner,
            CorridorRejoinPlanner rejoinPlanner) {
        this.commandParser = commandParser;
        this.routePlanner = routePlanner;
        this.rejoinPlanner = rejoinPlanner;
    }

    public ManeuverOutcome applyTakeoff(
            SimulationSessionRuntime runtime, String commandId, String cmdType, JsonNode params) {
        runtime.status = SimulationStatus.RUNNING;
        runtime.holdingByCommand = false;
        runtime.forcedDescentActive = false;
        runtime.emergencyStopActive = false;
        runtime.rtlActive = false;
        runtime.divertLandingActive = false;
        runtime.failsafeRerouteActive = false;
        runtime.operatorOverride = runtime.activeScenario != null;
        double targetClimbAlt = Math.max(runtime.defaultCruiseAlt, 20.0);
        Double requestedAlt = commandParser.extractDouble(params, "altitude", "alt", "targetAltitude");
        if (requestedAlt != null && requestedAlt > 5.0) {
            targetClimbAlt = requestedAlt;
        }
        runtime.registerActiveCommand(commandId, cmdType);
        if (runtime.currentAlt < targetClimbAlt - 1.0) {
            runtime.takeoffClimbActive = true;
            runtime.ackPendingOnNextTick = false;
            List<SimulationWaypoint> path = routePlanner.buildTakeoffClimbPath(runtime, targetClimbAlt, requestedAlt);
            routePlanner.reroutePath(runtime, path);
            runtime.speed = runtime.cruiseSpeed;
            return ManeuverOutcome.executing(String.format(Locale.US,
                    "C2 command TAKEOFF applied: two-phase ascent from %.1fm via 20m pad clearance to %.1fm cruise altitude",
                    runtime.currentAlt, targetClimbAlt));
        }
        runtime.takeoffClimbActive = false;
        runtime.ackPendingOnNextTick = true;
        runtime.speed = runtime.cruiseSpeed;
        return ManeuverOutcome.executing("C2 command TAKEOFF applied: aircraft already airborne at cruise altitude");
    }

    public ManeuverOutcome applyResume(SimulationSessionRuntime runtime, String commandId, String cmdType) {
        runtime.status = SimulationStatus.RUNNING;
        boolean wasRerouted = runtime.rtlActive || runtime.divertLandingActive || runtime.failsafeRerouteActive;
        runtime.holdingByCommand = false;
        runtime.forcedDescentActive = false;
        runtime.emergencyStopActive = false;
        runtime.failsafeRerouteActive = false;
        runtime.takeoffClimbActive = false;
        runtime.divertLandingActive = false;
        runtime.targetAltitudeOverride = null;
        runtime.operatorOverride = runtime.activeScenario != null;
        runtime.arrivalHubId = runtime.originalArrivalHubId;
        runtime.arrivalPadWaypoint = runtime.originalArrivalPadWaypoint;
        if (wasRerouted) {
            runtime.rtlActive = false;
            rejoinPlanner.rejoinOriginalRoute(runtime);
        } else {
            rejoinPlanner.restoreOriginalWaypointsAltitude(runtime);
        }
        runtime.speed = runtime.cruiseSpeed;
        runtime.registerActiveCommand(commandId, cmdType);
        runtime.ackPendingOnNextTick = true;
        return ManeuverOutcome.executing("C2 command RESUME applied: intercepting and resuming planned cruise trajectory");
    }

    public ManeuverOutcome applyRtl(
            SimulationSessionRuntime runtime, String commandId, String cmdType, JsonNode params) {
        runtime.status = SimulationStatus.RUNNING;
        runtime.holdingByCommand = false;
        runtime.forcedDescentActive = false;
        runtime.emergencyStopActive = false;
        runtime.takeoffClimbActive = false;
        runtime.divertLandingActive = false;
        runtime.failsafeRerouteActive = true;
        runtime.rtlActive = true;
        runtime.operatorOverride = runtime.activeScenario != null;
        runtime.targetAltitudeOverride = null;
        runtime.speed = runtime.cruiseSpeed;
        Double targetLat = commandParser.extractDouble(params, "latitude", "lat");
        Double targetLon = commandParser.extractDouble(params, "longitude", "lon", "lng");
        double homeLat = targetLat != null ? targetLat : runtime.homePadWaypoint.lat();
        double homeLon = targetLon != null ? targetLon : runtime.homePadWaypoint.lon();
        double safeRtlAlt = Math.max(runtime.currentAlt, Math.max(runtime.defaultCruiseAlt, 40.0));
        List<SimulationWaypoint> customWps = commandParser.extractCommandWaypoints(params, safeRtlAlt, runtime.cruiseSpeed);
        List<SimulationWaypoint> rtlPath = !customWps.isEmpty()
                ? routePlanner.buildCustomRtlPath(runtime, customWps, homeLat, homeLon, safeRtlAlt)
                : routePlanner.buildBacktrackReturnWaypoints(runtime, homeLat, homeLon, safeRtlAlt);
        routePlanner.reroutePath(runtime, rtlPath);
        runtime.registerActiveCommand(commandId, cmdType);
        runtime.ackPendingOnNextTick = false;
        return ManeuverOutcome.executing(String.format(Locale.US,
                "C2 command RTL applied: executing 3D return-to-home via %.0fm AGL to [%.5f, %.5f] -> 0m touchdown",
                safeRtlAlt, homeLat, homeLon));
    }

    public ManeuverOutcome applyGoto(
            SimulationSessionRuntime runtime, String commandId, String cmdType, JsonNode params) {
        Double targetLat = commandParser.extractDouble(params, "latitude", "lat");
        Double targetLon = commandParser.extractDouble(params, "longitude", "lon", "lng");
        if (targetLat == null || targetLon == null) {
            log.warn("Ignoring GOTO command {} without valid coordinates", commandId);
            return ManeuverOutcome.rejected("Missing target latitude/longitude for GOTO");
        }
        String targetHubId = commandParser.extractString(params, "targetHubId");
        Double targetAlt = commandParser.extractDouble(params, "altitude", "alt", "targetAltitude");
        runtime.status = SimulationStatus.RUNNING;
        runtime.holdingByCommand = false;
        runtime.forcedDescentActive = false;
        runtime.emergencyStopActive = false;
        runtime.rtlActive = false;
        runtime.takeoffClimbActive = false;
        runtime.failsafeRerouteActive = true;
        runtime.operatorOverride = runtime.activeScenario != null;
        runtime.targetAltitudeOverride = null;
        runtime.speed = runtime.cruiseSpeed;
        String eventMessage;
        if (targetHubId != null && !targetHubId.isBlank()) {
            runtime.arrivalHubId = targetHubId.trim();
            runtime.arrivalPadWaypoint = new SimulationWaypoint(targetLat, targetLon, 0.0);
            runtime.divertLandingActive = true;
            double requestedCruiseAlt = targetAlt != null && targetAlt > 10.0 ? targetAlt : runtime.defaultCruiseAlt;
            double safeAlt = Math.max(runtime.currentAlt, Math.max(requestedCruiseAlt, 40.0));
            List<SimulationWaypoint> customWps = commandParser.extractCommandWaypoints(params, safeAlt, runtime.cruiseSpeed);
            List<SimulationWaypoint> divertPath = !customWps.isEmpty()
                    ? routePlanner.buildCustomRtlPath(runtime, customWps, targetLat, targetLon, safeAlt)
                    : routePlanner.buildDirectPadApproachPath(
                            runtime.currentLat, runtime.currentLon, runtime.currentAlt,
                            targetLat, targetLon, safeAlt, runtime.cruiseSpeed);
            routePlanner.reroutePath(runtime, divertPath);
            eventMessage = String.format(Locale.US,
                    "C2 command GOTO applied: diverting to hub %s via %.0fm AGL [%.5f, %.5f] -> 0m touchdown",
                    runtime.arrivalHubId, safeAlt, targetLat, targetLon);
        } else {
            runtime.divertLandingActive = false;
            double effectiveAlt = targetAlt != null ? targetAlt : runtime.currentAlt;
            routePlanner.rerouteTo(runtime, new SimulationWaypoint(targetLat, targetLon, effectiveAlt));
            eventMessage = String.format(Locale.US,
                    "C2 command GOTO applied: diverting to [%.5f, %.5f, %.1fm]", targetLat, targetLon, effectiveAlt);
        }
        runtime.registerActiveCommand(commandId, cmdType);
        runtime.ackPendingOnNextTick = false;
        return ManeuverOutcome.executing(eventMessage);
    }
}
