package com.utm.simulation.simulation.application;

import com.utm.simulation.simulation.application.SimulationTickSideEffectPublisher.TickEffects;
import com.utm.simulation.simulation.domain.engine.EmergencyScenarioInjector;
import com.utm.simulation.simulation.domain.engine.TrajectoryRoutePlanner;
import com.utm.simulation.simulation.domain.engine.UavKinematicsEngine;
import com.utm.simulation.simulation.domain.model.CachedSegment;
import com.utm.simulation.simulation.domain.model.PendingEvent;
import com.utm.simulation.simulation.domain.model.SimulationSessionRuntime;
import com.utm.simulation.simulation.domain.model.SimulationStatus;
import com.utm.simulation.simulation.domain.model.SimulationWaypoint;
import com.utm.simulation.simulation.infrastructure.mapper.SimulationModelConverter;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class SimulationTickStepProcessor {

    private final SimulationRuntimeRegistry runtimeRegistry;
    private final UavKinematicsEngine kinematicsEngine;
    private final EmergencyScenarioInjector scenarioInjector;
    private final TrajectoryRoutePlanner routePlanner;
    private final SimulationTickFailsafeHandler failsafeHandler;

    public SimulationTickStepProcessor(
            SimulationRuntimeRegistry runtimeRegistry,
            UavKinematicsEngine kinematicsEngine,
            EmergencyScenarioInjector scenarioInjector,
            TrajectoryRoutePlanner routePlanner,
            SimulationTickFailsafeHandler failsafeHandler) {
        this.runtimeRegistry = runtimeRegistry;
        this.kinematicsEngine = kinematicsEngine;
        this.scenarioInjector = scenarioInjector;
        this.routePlanner = routePlanner;
        this.failsafeHandler = failsafeHandler;
    }

    public TickEffects executeLockedTick(SimulationSessionRuntime runtime) {
        TickEffects effects = new TickEffects();
        runtime.lock.lock();
        try {
            if (runtime.status != SimulationStatus.RUNNING) {
                return null;
            }
            double timeStepSeconds = runtime.tickPeriodSec * runtime.timeScale;
            PendingEvent triggered = scenarioInjector.evaluatePendingTrigger(runtime);
            if (triggered != null) {
                effects.snapshotToPersist = runtime.snapshot();
                effects.pendingEvent = triggered;
            }
            if (runtime.currentBattery <= 0.0) {
                terminateBatteryExhausted(runtime, effects, "Battery depleted to 0% before command completion");
                return effects;
            }

            boolean c2Severed = "c2_lost".equalsIgnoreCase(runtime.activeScenario);
            boolean sendTelemetry = !c2Severed && runtime.currentBattery > 0.0;
            if (runtime.ackPendingOnNextTick && !runtime.activeCommandIds.isEmpty()) {
                runtime.drainActiveCommandsToAcks(effects.pendingAcks, "COMPLETED",
                        "C2 command " + runtime.activeCommandType + " active on flight controller");
                runtime.ackPendingOnNextTick = false;
            }

            double[] velocities = computeInstantaneousVelocities(runtime, c2Severed, timeStepSeconds);
            double segHorizSpeed = velocities[0];
            double segVertSpeed = velocities[1];
            runtime.lastVertSpeedMps = segVertSpeed;

            String flightMode = kinematicsEngine.resolveFlightMode(runtime, segVertSpeed);
            double powerDrawWatts = kinematicsEngine.computePowerDrawWatts(
                    runtime, segHorizSpeed, segVertSpeed, runtime.currentAlt);
            if (sendTelemetry) {
                runtime.lastReportedBattery = runtime.currentBattery;
                effects.telemetryPush = SimulationModelConverter.toTelemetryPushVm(
                        kinematicsEngine.synthesizeTelemetryFrame(
                                runtime, segHorizSpeed, segVertSpeed, powerDrawWatts,
                                timeStepSeconds, c2Severed, flightMode, scenarioInjector));
            }

            if (runtime.isFinished()) {
                handleFinishedRoute(runtime, sendTelemetry, effects);
                return effects;
            }
            stepActiveFlight(runtime, c2Severed, sendTelemetry, powerDrawWatts, timeStepSeconds, effects);
            return effects;
        } finally {
            runtime.lock.unlock();
        }
    }

    private double[] computeInstantaneousVelocities(
            SimulationSessionRuntime runtime, boolean c2Severed, double timeStepSeconds) {
        boolean loiteringOnC2Loss = c2Severed && !runtime.failsafeRerouteActive && !runtime.forcedDescentActive;
        double segHorizSpeed = 0.0;
        double segVertSpeed = 0.0;
        if (runtime.forcedDescentActive) {
            segVertSpeed = -runtime.forcedDescentRateMps;
        } else if ("motor_failure".equalsIgnoreCase(runtime.activeScenario)) {
            segHorizSpeed = Math.max(3.0, runtime.speed * Math.exp(-UavKinematicsEngine.MOTOR_FAILURE_DRAG_K * timeStepSeconds));
            segVertSpeed = -Math.max(1.0, scenarioInjector.extractDoubleParam(runtime.scenarioConfig, 8.0, "descentRateMps"));
        } else if (!loiteringOnC2Loss && !runtime.holdingByCommand && runtime.remainingHoverSeconds <= 0.0
                && runtime.currentSegment < runtime.cachedSegments.length) {
            CachedSegment curSeg = runtime.cachedSegments[runtime.currentSegment];
            segHorizSpeed = curSeg.horizSpeedMps();
            segVertSpeed = curSeg.vertSpeedMps();
        }
        if (runtime.targetAltitudeOverride != null && !runtime.forcedDescentActive
                && !"motor_failure".equalsIgnoreCase(runtime.activeScenario)) {
            double altDelta = runtime.targetAltitudeOverride - runtime.currentAlt;
            double vertRate = altDelta >= 0.0
                    ? UavKinematicsEngine.MAX_CONTROLLED_CLIMB_MPS
                    : UavKinematicsEngine.MAX_CONTROLLED_DESCENT_MPS;
            segVertSpeed = Math.abs(altDelta) > 0.5 ? Math.signum(altDelta) * vertRate : 0.0;
        }
        return new double[] {segHorizSpeed, segVertSpeed};
    }

    private void handleFinishedRoute(SimulationSessionRuntime runtime, boolean sendTelemetry, TickEffects effects) {
        if ("GOTO".equals(runtime.activeCommandType) && runtime.currentAlt > 2.0
                && !runtime.rtlActive && !runtime.divertLandingActive) {
            runtime.holdingByCommand = true;
            runtime.speed = 0.0;
            SimulationWaypoint holdPt = new SimulationWaypoint(runtime.currentLat, runtime.currentLon, runtime.currentAlt);
            routePlanner.reroutePath(runtime, List.of(holdPt, holdPt));
            runtime.drainActiveCommandsToAcks(effects.pendingAcks, "COMPLETED", "Reached GOTO coordinates; holding position");
            effects.snapshotToPersist = runtime.snapshot();
            return;
        }
        boolean wasRtl = runtime.rtlActive;
        boolean wasDivertLanding = runtime.divertLandingActive;
        boolean endsAtGround = !runtime.waypoints.isEmpty() && runtime.waypoints.getLast().alt() <= 1.0;
        runtime.currentAlt = (wasRtl || wasDivertLanding || endsAtGround) ? 0.0 : runtime.currentAlt;
        runtime.speed = 0.0;
        runtime.status = SimulationStatus.COMPLETED;
        runtime.cancelFutures(false);
        runtimeRegistry.unregister(runtime.sessionId);
        effects.snapshotToPersist = runtime.snapshot();
        effects.completionLandingHubId = wasRtl ? runtime.departureHubId : runtime.arrivalHubId;
        String ackMsg = wasRtl ? "RTH touchdown completed at departure hub (0m AGL)"
                : (wasDivertLanding ? "Diverted landing completed at alternate hub (0m AGL)" : "Flight maneuver completed");
        runtime.drainActiveCommandsToAcks(effects.pendingAcks, "COMPLETED", ackMsg);
        if (sendTelemetry) {
            effects.telemetryPush = SimulationModelConverter.toTelemetryPushVm(
                    kinematicsEngine.buildTouchdownTelemetryFrame(runtime));
        }
        String completeMsg = wasRtl ? "Return-to-home touchdown completed at departure hub"
                : (wasDivertLanding ? "Diverted landing completed at alternate hub"
                        : "Flight simulation completed at final waypoint");
        effects.pendingEvent = new PendingEvent(runtime.sessionId, "SESSION_COMPLETED", null, completeMsg, "LOW", null);
        effects.terminalLog = "Simulation session '" + runtime.sessionId
                + (wasRtl ? "' completed RTH landing at departure hub"
                        : (wasDivertLanding ? "' completed diverted landing at alternate hub"
                                : "' completed flight path successfully"));
    }

    private void stepActiveFlight(
            SimulationSessionRuntime runtime, boolean c2Severed, boolean sendTelemetry,
            double powerDrawWatts, double timeStepSeconds, TickEffects effects) {
        if (runtime.forcedDescentActive) {
            var res = failsafeHandler.handleForcedDescentStep(
                    runtime, timeStepSeconds, sendTelemetry, effects.pendingAcks, runtimeRegistry);
            if (res.completed()) {
                effects.snapshotToPersist = runtime.snapshot();
                effects.completionLandingHubId = res.completionLandingHubId();
                if (res.touchdownFrame() != null) {
                    effects.telemetryPush = SimulationModelConverter.toTelemetryPushVm(res.touchdownFrame());
                }
                effects.pendingEvent = res.event();
                effects.terminalLog = res.terminalLog();
                return;
            }
        } else if ("motor_failure".equalsIgnoreCase(runtime.activeScenario)) {
            double descentRate = Math.max(1.0, scenarioInjector.extractDoubleParam(
                    runtime.scenarioConfig, 8.0, "descentRateMps"));
            if (kinematicsEngine.applyMotorFailureGlide(runtime, timeStepSeconds, descentRate)) {
                runtime.speed = 0.0;
                runtime.status = SimulationStatus.STOPPED;
                runtime.cancelFutures(false);
                runtimeRegistry.unregister(runtime.sessionId);
                effects.snapshotToPersist = runtime.snapshot();
                runtime.drainActiveCommandsToAcks(effects.pendingAcks, "FAILED", "Drone grounded due to motor failure");
                effects.pendingEvent = new PendingEvent(runtime.sessionId, "MOTOR_CRASH", runtime.activeScenario,
                        "Drone reached ground after motor failure. Flight simulation stopped.", "CRITICAL", null);
                effects.terminalLog = "Simulation session '" + runtime.sessionId
                        + "' stopped: drone grounded due to motor failure";
                return;
            }
        }

        if (c2Severed) {
            PendingEvent failsafeEvent = failsafeHandler.handleC2LinkLossFailsafe(runtime, timeStepSeconds);
            if (failsafeEvent != null) {
                effects.failsafeEvent = failsafeEvent;
                effects.snapshotToPersist = runtime.snapshot();
            }
        }
        double stepTimeSeconds = resolveStepTime(runtime, c2Severed, timeStepSeconds);
        updateBatteryAndAltitude(runtime, powerDrawWatts, timeStepSeconds, effects);
        if (runtime.currentBattery <= 0.0 || (runtime.currentBattery <= 5.0 && runtime.currentAlt <= 0.0)) {
            terminateBatteryExhausted(runtime, effects, "Battery exhausted before completing command");
            return;
        }
        int prevSegment = runtime.currentSegment;
        kinematicsEngine.advance(runtime, stepTimeSeconds);
        if (runtime.takeoffClimbActive
                && (runtime.currentSegment >= runtime.takeoffClimbEndSegment
                        || runtime.currentAlt >= runtime.takeoffClimbTargetAlt - 0.5)) {
            runtime.takeoffClimbActive = false;
            effects.snapshotToPersist = runtime.snapshot();
            if ("TAKEOFF".equals(runtime.activeCommandType)) {
                runtime.drainActiveCommandsToAcks(effects.pendingAcks, "COMPLETED",
                        "Takeoff climb completed; transitioning to autonomous cruise");
            }
        }
        runtime.elapsedSimSeconds += timeStepSeconds;
        runtime.tickCount++;
        PendingEvent expired = scenarioInjector.tickScenarioExpiration(runtime, timeStepSeconds);
        if (expired != null) {
            effects.snapshotToPersist = runtime.snapshot();
            effects.scenarioClearedEvent = expired;
        }
        if (runtime.tickCount % 5 == 0 || runtime.currentSegment != prevSegment) {
            effects.snapshotToPersist = runtime.snapshot();
        }
    }

    private double resolveStepTime(SimulationSessionRuntime runtime, boolean c2Severed, double timeStepSeconds) {
        boolean loiteringOnC2Loss = c2Severed && !runtime.failsafeRerouteActive && !runtime.forcedDescentActive;
        if (loiteringOnC2Loss || runtime.holdingByCommand || runtime.forcedDescentActive) {
            runtime.speed = 0.0;
            return 0.0;
        }
        if (runtime.remainingHoverSeconds > 0.0) {
            runtime.speed = 0.0;
            runtime.remainingHoverSeconds = Math.max(0.0, runtime.remainingHoverSeconds - timeStepSeconds);
            return 0.0;
        }
        if (!"motor_failure".equalsIgnoreCase(runtime.activeScenario) && runtime.currentBattery > 0.0) {
            runtime.speed = runtime.targetSpeedForCurrentSegment();
            return timeStepSeconds;
        }
        return 0.0;
    }

    private void updateBatteryAndAltitude(
            SimulationSessionRuntime runtime, double powerDrawWatts, double timeStepSeconds, TickEffects effects) {
        if ("battery_drain".equalsIgnoreCase(runtime.activeScenario)) {
            runtime.currentBattery = scenarioInjector.applyBatteryDrainScenario(
                    runtime.currentBattery, runtime.scenarioConfig, timeStepSeconds);
        } else {
            runtime.currentBattery = kinematicsEngine.consumeNominalBattery(
                    runtime.currentBattery, powerDrawWatts, timeStepSeconds);
        }
        if (runtime.currentBattery <= 5.0) {
            runtime.currentAlt = Math.max(0.0, runtime.currentAlt - (3.0 * timeStepSeconds));
            if (runtime.currentAlt <= 0.0) {
                runtime.speed = 0.0;
            }
        } else if (runtime.targetAltitudeOverride != null && !runtime.forcedDescentActive
                && !"motor_failure".equalsIgnoreCase(runtime.activeScenario)) {
            double delta = runtime.targetAltitudeOverride - runtime.currentAlt;
            double vertRate = delta >= 0.0
                    ? UavKinematicsEngine.MAX_CONTROLLED_CLIMB_MPS
                    : UavKinematicsEngine.MAX_CONTROLLED_DESCENT_MPS;
            double maxStep = vertRate * timeStepSeconds;
            if (Math.abs(delta) <= maxStep) {
                double reachedAlt = runtime.targetAltitudeOverride;
                runtime.currentAlt = reachedAlt;
                runtime.targetAltitudeOverride = null;
                if (runtime.currentSegment == 0 && runtime.hasGroundTakeoffFirstSeg) {
                    runtime.currentSegment = 1;
                    runtime.distanceInSegment = 0.0;
                }
                effects.snapshotToPersist = runtime.snapshot();
                if ("SET_ALTITUDE".equals(runtime.activeCommandType)
                        || "CLIMB".equals(runtime.activeCommandType)
                        || "DESCEND".equals(runtime.activeCommandType)) {
                    runtime.drainActiveCommandsToAcks(effects.pendingAcks, "COMPLETED",
                            "Reached commanded altitude " + reachedAlt + "m");
                }
            } else {
                runtime.currentAlt += Math.signum(delta) * maxStep;
            }
        }
    }

    private void terminateBatteryExhausted(SimulationSessionRuntime runtime, TickEffects effects, String ackMessage) {
        runtime.status = SimulationStatus.STOPPED;
        runtime.cancelFutures(false);
        runtimeRegistry.unregister(runtime.sessionId);
        effects.snapshotToPersist = runtime.snapshot();
        runtime.drainActiveCommandsToAcks(effects.pendingAcks, "FAILED", ackMessage);
        effects.pendingEvent = new PendingEvent(runtime.sessionId, "BATTERY_EXHAUSTED", runtime.activeScenario,
                "Drone battery depleted to 0.0%. Flight simulation stopped and telemetry downlink severed.",
                "CRITICAL", null);
        effects.terminalLog = "Simulation session '" + runtime.sessionId
                + "' stopped: battery depleted for drone '" + runtime.droneId + "'";
    }
}
