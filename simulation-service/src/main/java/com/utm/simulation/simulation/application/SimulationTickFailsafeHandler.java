package com.utm.simulation.simulation.application;

import com.utm.simulation.simulation.domain.engine.EmergencyScenarioInjector;
import com.utm.simulation.simulation.domain.engine.TrajectoryRoutePlanner;
import com.utm.simulation.simulation.domain.engine.UavKinematicsEngine;
import com.utm.simulation.simulation.domain.model.PendingAck;
import com.utm.simulation.simulation.domain.model.PendingEvent;
import com.utm.simulation.simulation.domain.model.SimulationSessionRuntime;
import com.utm.simulation.simulation.domain.model.SimulationStatus;
import com.utm.simulation.simulation.domain.model.SimulationWaypoint;
import com.utm.simulation.simulation.domain.model.TelemetryFrame;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class SimulationTickFailsafeHandler {

    public record ForcedDescentResult(
            boolean completed,
            String completionLandingHubId,
            TelemetryFrame touchdownFrame,
            PendingEvent event,
            String terminalLog) {
    }

    private final EmergencyScenarioInjector scenarioInjector;
    private final TrajectoryRoutePlanner routePlanner;
    private final UavKinematicsEngine kinematicsEngine;

    public SimulationTickFailsafeHandler(
            EmergencyScenarioInjector scenarioInjector,
            TrajectoryRoutePlanner routePlanner,
            UavKinematicsEngine kinematicsEngine) {
        this.scenarioInjector = scenarioInjector;
        this.routePlanner = routePlanner;
        this.kinematicsEngine = kinematicsEngine;
    }

    public ForcedDescentResult handleForcedDescentStep(
            SimulationSessionRuntime runtime,
            double timeStepSeconds,
            boolean sendTelemetry,
            List<PendingAck> pendingAcks,
            SimulationRuntimeRegistry runtimeRegistry) {
        runtime.speed = 0.0;
        runtime.lastYawRateRadPerSec = 0.0;
        runtime.currentAlt = Math.max(0.0, runtime.currentAlt - (runtime.forcedDescentRateMps * timeStepSeconds));
        if (runtime.currentAlt > 0.0) {
            return new ForcedDescentResult(false, null, null, null, null);
        }
        boolean isEstop = runtime.emergencyStopActive;
        String landedHubId = isEstop ? null : routePlanner.resolveNearbyHubId(runtime, 120.0);
        runtime.status = (landedHubId != null) ? SimulationStatus.COMPLETED : SimulationStatus.STOPPED;
        runtime.cancelFutures(false);
        runtimeRegistry.unregister(runtime.sessionId);
        runtime.drainActiveCommandsToAcks(pendingAcks, "COMPLETED",
                isEstop ? "Emergency stop touchdown completed at 0m AGL"
                        : "Controlled vertical landing completed at 0m AGL");
        TelemetryFrame touchdown = sendTelemetry ? kinematicsEngine.buildTouchdownTelemetryFrame(runtime) : null;
        if (landedHubId != null) {
            PendingEvent event = new PendingEvent(
                    runtime.sessionId, "SESSION_COMPLETED", null,
                    "Controlled vertical landing completed at hub (0m AGL)", "LOW", null);
            String logMsg = "Simulation session '" + runtime.sessionId
                    + "' completed controlled landing at hub '" + landedHubId + "'";
            return new ForcedDescentResult(true, landedHubId, touchdown, event, logMsg);
        }
        String reasonMsg = runtime.forcedDescentReason != null
                ? runtime.forcedDescentReason + " - touchdown completed at alt 0m"
                : "Emergency vertical landing completed at ground level";
        PendingEvent event = new PendingEvent(
                runtime.sessionId, "EMERGENCY_LANDED", runtime.activeScenario, reasonMsg, "HIGH", null);
        String logMsg = "Simulation session '" + runtime.sessionId
                + "' stopped: vertical landing completed for drone '" + runtime.droneId + "'";
        return new ForcedDescentResult(true, null, touchdown, event, logMsg);
    }

    public PendingEvent handleC2LinkLossFailsafe(SimulationSessionRuntime runtime, double timeStepSeconds) {
        runtime.c2LostSeconds += timeStepSeconds;
        double failsafeTimeoutSec = Math.max(5.0, scenarioInjector.extractDoubleParam(
                runtime.scenarioConfig, 25.0, "reconnectionTimeoutSeconds", "failsafeTimeoutSeconds"));
        if (runtime.failsafeRerouteActive || runtime.forcedDescentActive
                || runtime.c2LostSeconds < failsafeTimeoutSec) {
            return null;
        }
        String actionCfg = scenarioInjector.resolveOnboardFailsafeAction(runtime);
        long lostSec = Math.round(runtime.c2LostSeconds);
        if ("LAND".equals(actionCfg) || runtime.currentBattery <= 15.0) {
            runtime.forcedDescentActive = true;
            runtime.divertLandingActive = false;
            runtime.forcedDescentRateMps = 3.5;
            runtime.forcedDescentReason = "Onboard C2 link-loss failsafe vertical landing";
            runtime.holdingByCommand = false;
            runtime.speed = 0.0;
            return new PendingEvent(runtime.sessionId, "ONBOARD_FAILSAFE_ACTIVATED", runtime.activeScenario,
                    "Onboard autopilot activated LAND failsafe after " + lostSec + "s of C2 link loss", "HIGH", null);
        }
        if ("HOVER".equals(actionCfg)) {
            if (runtime.holdingByCommand) {
                return null;
            }
            runtime.holdingByCommand = true;
            runtime.speed = 0.0;
            return new PendingEvent(runtime.sessionId, "ONBOARD_FAILSAFE_ACTIVATED", runtime.activeScenario,
                    "Onboard autopilot holding hover position (HOVER_AND_WAIT) after " + lostSec + "s of C2 link loss",
                    "HIGH", null);
        }
        if ("CONTINUE".equals(actionCfg)) {
            runtime.failsafeRerouteActive = true;
            runtime.holdingByCommand = false;
            runtime.forcedDescentActive = false;
            runtime.speed = runtime.cruiseSpeed;
            return new PendingEvent(runtime.sessionId, "ONBOARD_FAILSAFE_ACTIVATED", runtime.activeScenario,
                    "Onboard autopilot resumed planned mission corridor (CONTINUE_MISSION) after " + lostSec
                            + "s of C2 link loss",
                    "HIGH", null);
        }
        double targetLat = runtime.homePadWaypoint.lat();
        double targetLon = runtime.homePadWaypoint.lon();
        boolean isAlternateDivert = "DIVERT".equals(actionCfg)
                && scenarioInjector.hasAlternateCoordinates(runtime.scenarioConfig);
        double safeRtlAlt = Math.max(runtime.currentAlt, Math.max(runtime.defaultCruiseAlt, 40.0));
        List<SimulationWaypoint> failsafePath;
        if (isAlternateDivert) {
            targetLat = scenarioInjector.extractDoubleParam(runtime.scenarioConfig, targetLat, "alternateLat", "divertLat");
            targetLon = scenarioInjector.extractDoubleParam(runtime.scenarioConfig, targetLon, "alternateLon", "divertLon");
            runtime.divertLandingActive = true;
            runtime.rtlActive = false;
            failsafePath = routePlanner.buildDirectPadApproachPath(
                    runtime.currentLat, runtime.currentLon, runtime.currentAlt,
                    targetLat, targetLon, safeRtlAlt, runtime.cruiseSpeed);
        } else {
            runtime.rtlActive = true;
            runtime.divertLandingActive = false;
            failsafePath = routePlanner.buildBacktrackReturnWaypoints(runtime, targetLat, targetLon, safeRtlAlt);
        }
        runtime.failsafeRerouteActive = true;
        runtime.holdingByCommand = false;
        runtime.forcedDescentActive = false;
        runtime.targetAltitudeOverride = null;
        runtime.speed = runtime.cruiseSpeed;
        routePlanner.reroutePath(runtime, failsafePath);
        String msg = (isAlternateDivert
                ? "Onboard autopilot activated alternate-hub DIVERT failsafe after "
                : "Onboard autopilot activated backtrack RTL failsafe to departure hub after ")
                + lostSec + "s of C2 link loss";
        return new PendingEvent(runtime.sessionId, "ONBOARD_FAILSAFE_ACTIVATED", runtime.activeScenario, msg, "HIGH", null);
    }
}
