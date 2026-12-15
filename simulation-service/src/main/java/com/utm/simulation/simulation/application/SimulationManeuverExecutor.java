package com.utm.simulation.simulation.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.utm.simulation.simulation.domain.engine.CorridorRejoinPlanner;
import com.utm.simulation.simulation.domain.engine.UavKinematicsEngine;
import com.utm.simulation.simulation.domain.model.SimulationSessionRuntime;
import com.utm.simulation.simulation.domain.model.SimulationStatus;
import com.utm.simulation.simulation.domain.model.SimulationWaypoint;
import com.utm.starter.math.GeoMath;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Locale;

@Component
@Slf4j
public class SimulationManeuverExecutor {

    public record ManeuverOutcome(
            boolean rejected,
            boolean nonManeuver,
            boolean instantCompleted,
            String eventMessage,
            String failureReason) {

        public static ManeuverOutcome executing(String message) {
            return new ManeuverOutcome(false, false, false, message, null);
        }

        public static ManeuverOutcome completed(String message) {
            return new ManeuverOutcome(false, false, true, message, null);
        }

        public static ManeuverOutcome rejected(String reason) {
            return new ManeuverOutcome(true, false, false, null, reason);
        }

        public static ManeuverOutcome nonManeuverAck() {
            return new ManeuverOutcome(false, true, false, null, null);
        }
    }

    private final SimulationCommandParser commandParser;
    private final CorridorRejoinPlanner rejoinPlanner;
    private final SimulationNavigationCommandExecutor navigationExecutor;

    public SimulationManeuverExecutor(
            SimulationCommandParser commandParser,
            CorridorRejoinPlanner rejoinPlanner,
            SimulationNavigationCommandExecutor navigationExecutor) {
        this.commandParser = commandParser;
        this.rejoinPlanner = rejoinPlanner;
        this.navigationExecutor = navigationExecutor;
    }

    public ManeuverOutcome applyCommand(
            SimulationSessionRuntime runtime,
            String commandId,
            String cmdType,
            JsonNode params) {
        return switch (cmdType) {
            case "TAKEOFF" -> navigationExecutor.applyTakeoff(runtime, commandId, cmdType, params);
            case "HOVER", "PAUSE" -> applyHover(runtime, commandId, cmdType);
            case "RESUME" -> navigationExecutor.applyResume(runtime, commandId, cmdType);
            case "LAND", "EMERGENCY_STOP" -> applyLandOrEstop(runtime, commandId, cmdType);
            case "RTL" -> navigationExecutor.applyRtl(runtime, commandId, cmdType, params);
            case "GOTO" -> navigationExecutor.applyGoto(runtime, commandId, cmdType, params);
            case "SET_ALTITUDE", "CLIMB", "DESCEND" -> applyAltitudeChange(runtime, commandId, cmdType, params);
            case "CONFIGURE" -> applyConfigure(runtime, params);
            case "SET_HOME" -> applySetHome(runtime, params);
            default -> ManeuverOutcome.nonManeuverAck();
        };
    }

    private ManeuverOutcome applyHover(SimulationSessionRuntime runtime, String commandId, String cmdType) {
        runtime.status = SimulationStatus.RUNNING;
        runtime.holdingByCommand = true;
        runtime.forcedDescentActive = false;
        runtime.emergencyStopActive = false;
        runtime.speed = 0.0;
        runtime.registerActiveCommand(commandId, cmdType);
        runtime.ackPendingOnNextTick = true;
        return ManeuverOutcome.executing("C2 command " + cmdType + " applied: holding current 3D loiter position");
    }

    private ManeuverOutcome applyLandOrEstop(SimulationSessionRuntime runtime, String commandId, String cmdType) {
        boolean isEstop = "EMERGENCY_STOP".equals(cmdType);
        runtime.status = SimulationStatus.RUNNING;
        runtime.forcedDescentActive = true;
        runtime.emergencyStopActive = isEstop;
        runtime.rtlActive = false;
        runtime.divertLandingActive = false;
        runtime.takeoffClimbActive = false;
        runtime.failsafeRerouteActive = false;
        runtime.operatorOverride = runtime.activeScenario != null;
        runtime.forcedDescentRateMps = isEstop ? 8.0 : 3.5;
        runtime.forcedDescentReason = isEstop
                ? "Executed emergency stop motor cut / rapid failsafe descent"
                : "Executed C2 controlled vertical landing";
        runtime.holdingByCommand = false;
        runtime.speed = 0.0;
        runtime.registerActiveCommand(commandId, cmdType);
        runtime.ackPendingOnNextTick = false;
        return ManeuverOutcome.executing(isEstop
                ? "C2 command EMERGENCY_STOP applied: initiating rapid failsafe descent (8.0 m/s)"
                : "C2 command LAND applied: initiating controlled vertical descent (3.5 m/s)");
    }

    private ManeuverOutcome applyAltitudeChange(
            SimulationSessionRuntime runtime, String commandId, String cmdType, JsonNode params) {
        Double targetAlt = commandParser.extractDouble(params, "targetAltitude", "targetAltitudeM", "altitude", "alt");
        if (targetAlt == null) {
            if ("CLIMB".equals(cmdType)) {
                targetAlt = Math.min(150.0, runtime.currentAlt + 30.0);
            } else if ("DESCEND".equals(cmdType)) {
                targetAlt = Math.max(25.0, runtime.currentAlt - 30.0);
            } else {
                log.warn("Ignoring SET_ALTITUDE command {} without targetAltitude", commandId);
                return ManeuverOutcome.rejected("Missing targetAltitude parameter");
            }
        }
        double clampedAlt = Math.max(10.0, Math.min(500.0, targetAlt));
        runtime.status = SimulationStatus.RUNNING;
        runtime.holdingByCommand = false;
        runtime.forcedDescentActive = false;
        runtime.emergencyStopActive = false;
        runtime.targetAltitudeOverride = clampedAlt;
        rejoinPlanner.updateRemainingAirborneWaypointsAltitude(runtime, clampedAlt);
        runtime.registerActiveCommand(commandId, cmdType);
        boolean alreadyAtTargetAlt = Math.abs(runtime.currentAlt - clampedAlt) <= 0.5;
        if (alreadyAtTargetAlt) {
            runtime.currentAlt = clampedAlt;
            runtime.targetAltitudeOverride = null;
        }
        runtime.ackPendingOnNextTick = alreadyAtTargetAlt;
        return ManeuverOutcome.executing(String.format(Locale.US,
                "C2 command %s applied: adjusting target altitude to %.1fm", cmdType, clampedAlt));
    }

    private ManeuverOutcome applyConfigure(SimulationSessionRuntime runtime, JsonNode params) {
        Double requestedSpeed = commandParser.extractDouble(params, "targetSpeedMps", "cruiseSpeedMs", "speed");
        if (requestedSpeed == null) {
            return ManeuverOutcome.completed("C2 command CONFIGURE applied: updated flight controller parameters");
        }
        double clampedSpeed = Math.max(2.0, Math.min(30.0, requestedSpeed));
        double prevCruiseSpeed = runtime.cruiseSpeed;
        runtime.cruiseSpeed = clampedSpeed;
        for (int i = 1; i < runtime.waypoints.size(); i++) {
            SimulationWaypoint prevWp = runtime.waypoints.get(i - 1);
            SimulationWaypoint wp = runtime.waypoints.get(i);
            double horiz = GeoMath.haversineMeters(prevWp.lat(), prevWp.lon(), wp.lat(), wp.lon());
            if (horiz > 1.0 && wp.speed() != null && Math.abs(wp.speed() - prevCruiseSpeed) < 0.01) {
                runtime.waypoints.set(i, new SimulationWaypoint(
                        wp.lat(), wp.lon(), wp.alt(), clampedSpeed, wp.hoverDurationSec(), wp.headingAtWaypoint()));
            }
        }
        UavKinematicsEngine.rebuildSegments(runtime);
        boolean c2Loitering = "c2_lost".equalsIgnoreCase(runtime.activeScenario) && !runtime.failsafeRerouteActive;
        if (!runtime.holdingByCommand && !runtime.forcedDescentActive && !c2Loitering) {
            runtime.speed = clampedSpeed;
        }
        return ManeuverOutcome.completed(String.format(Locale.US,
                "C2 command CONFIGURE applied: updated cruise speed to %.1f m/s", clampedSpeed));
    }

    private ManeuverOutcome applySetHome(SimulationSessionRuntime runtime, JsonNode params) {
        Double homeLat = commandParser.extractDouble(params, "latitude", "lat");
        Double homeLon = commandParser.extractDouble(params, "longitude", "lon", "lng");
        String targetHubId = commandParser.extractString(params, "targetHubId");
        boolean coordsUpdated = false;
        if (homeLat != null && homeLon != null
                && homeLat >= -90.0 && homeLat <= 90.0
                && homeLon >= -180.0 && homeLon <= 180.0) {
            runtime.homePadWaypoint = new SimulationWaypoint(homeLat, homeLon, 0.0);
            coordsUpdated = true;
        }
        if (targetHubId != null && !targetHubId.isBlank()) {
            runtime.departureHubId = targetHubId.trim();
        }
        return ManeuverOutcome.completed(coordsUpdated
                ? String.format(Locale.US, "C2 command SET_HOME applied: updated home pad to [%.5f, %.5f]", homeLat, homeLon)
                : "C2 command SET_HOME applied: updated home hub configuration");
    }
}
