package com.utm.simulation.simulation.domain.model;

import com.utm.simulation.simulation.domain.engine.UavKinematicsEngine;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;

public class SimulationSessionRuntime {

    public final ReentrantLock lock = new ReentrantLock();
    public final Object tickLifecycleMonitor = new Object();
    public final AtomicBoolean tickInFlight = new AtomicBoolean(false);
    public volatile boolean tickerSuspended = false;

    public final String sessionId;
    public final String droneId;
    public final String flightId;
    public final String bearerToken;
    public String departureHubId;
    public String arrivalHubId;
    public final String originalArrivalHubId;
    public final double defaultCruiseAlt;
    public final String lostC2LinkProcedure;
    public final double tickPeriodSec;
    public final List<SimulationWaypoint> originalWaypoints;
    public final List<SimulationWaypoint> waypoints;
    public final SimulationWaypoint originWaypoint;
    public SimulationWaypoint homePadWaypoint;
    public SimulationWaypoint arrivalPadWaypoint;
    public final SimulationWaypoint originalArrivalPadWaypoint;

    public double totalDistance;
    public CachedSegment[] cachedSegments = new CachedSegment[0];
    public boolean hasGroundTakeoffFirstSeg = false;
    public boolean hasTwoPhaseTakeoff = false;
    public int takeoffClimbEndSegment = 1;
    public double takeoffClimbTargetAlt;
    public boolean hasTwoPhaseTerminalDescent = false;
    public boolean hasTerminalVerticalFinalSeg = false;
    public double cruiseSpeed;

    public SimulationStatus status;
    public double speed;
    public double timeScale;
    public int currentSegment = 0;
    public double distanceInSegment = 0.0;
    public double cumulativeTraveled = 0.0;
    public double currentLat;
    public double currentLon;
    public double currentAlt;
    public double currentHeading;
    public double lastYawRateRadPerSec = 0.0;
    public double lastVertSpeedMps = 0.0;
    public double cachedCosLatDeg = Double.NaN;
    public double cachedInvCosLat = 1.0;
    public double currentBattery;
    public double lastReportedBattery;
    public String activeScenario;
    public Map<String, Object> scenarioConfig;
    public double scenarioRemainingSimSeconds = -1.0;
    public double ouDriftN = 0.0;
    public double ouDriftE = 0.0;
    public String pendingScenario;
    public Map<String, Object> pendingScenarioConfig;
    public Map<String, Object> pendingTrigger;
    public double elapsedSimSeconds = 0.0;
    public double remainingHoverSeconds = 0.0;
    public boolean holdingByCommand = false;
    public boolean forcedDescentActive = false;
    public boolean emergencyStopActive = false;
    public boolean failsafeRerouteActive = false;
    public boolean rtlActive = false;
    public boolean divertLandingActive = false;
    public boolean takeoffClimbActive = false;
    public boolean operatorOverride = false;
    public boolean ackPendingOnNextTick = false;
    public final List<String> activeCommandIds = new ArrayList<>();
    public String activeCommandType = null;
    public double c2LostSeconds = 0.0;
    public double forcedDescentRateMps = 3.5;
    public String forcedDescentReason = null;
    public Double targetAltitudeOverride = null;
    public long tickCount = 0;
    public volatile long lastExternalCheckMs;
    public volatile ScheduledFuture<?> scheduledFuture;

    public SimulationSessionRuntime(
            String sessionId,
            String droneId,
            String flightId,
            SimulationStatus status,
            Double speed,
            Double timeScale,
            Double currentBattery,
            String activeScenario,
            List<SimulationWaypoint> waypoints,
            String bearerToken,
            String departureHubId,
            String arrivalHubId,
            Double defaultCruiseAlt,
            String lostC2LinkProcedure,
            double tickPeriodSec,
            long initialExternalCheckMs) {
        this.sessionId = sessionId;
        this.droneId = droneId;
        this.flightId = flightId;
        this.bearerToken = bearerToken;
        this.departureHubId = departureHubId;
        this.arrivalHubId = arrivalHubId;
        this.originalArrivalHubId = arrivalHubId;
        this.lostC2LinkProcedure = lostC2LinkProcedure;
        this.tickPeriodSec = tickPeriodSec > 0.0 ? tickPeriodSec : 1.0;
        this.originalWaypoints = List.copyOf(waypoints);
        this.waypoints = new ArrayList<>(waypoints);
        this.originWaypoint = waypoints.getFirst();
        SimulationWaypoint lastWp = waypoints.getLast();
        this.homePadWaypoint = new SimulationWaypoint(originWaypoint.lat(), originWaypoint.lon(), 0.0);
        this.arrivalPadWaypoint = new SimulationWaypoint(lastWp.lat(), lastWp.lon(), 0.0);
        this.originalArrivalPadWaypoint = this.arrivalPadWaypoint;
        this.defaultCruiseAlt = defaultCruiseAlt != null && defaultCruiseAlt > 0.0
                ? defaultCruiseAlt
                : (originWaypoint.alt() > 0.0 ? originWaypoint.alt() : 50.0);
        this.takeoffClimbTargetAlt = this.defaultCruiseAlt;
        this.status = status;
        this.cruiseSpeed = speed != null && speed > 0 ? speed : 15.0;
        this.speed = this.cruiseSpeed;
        this.timeScale = timeScale != null ? timeScale : 1.0;
        this.currentBattery = currentBattery != null ? currentBattery : 100.0;
        this.lastReportedBattery = this.currentBattery;
        this.activeScenario = activeScenario;
        this.lastExternalCheckMs = initialExternalCheckMs;

        UavKinematicsEngine.rebuildSegments(this);

        SimulationWaypoint first = waypoints.getFirst();
        this.currentLat = first.lat();
        this.currentLon = first.lon();
        this.currentAlt = first.alt();
        this.currentHeading = first.headingAtWaypoint() != null
                ? first.headingAtWaypoint()
                : (cachedSegments.length > 0 && !cachedSegments[0].isVerticalOnly()
                        ? cachedSegments[0].bearingDeg()
                        : 0.0);
        getInvCosLat();
    }

    public double getInvCosLat() {
        if (Double.isNaN(cachedCosLatDeg) || Math.abs(currentLat - cachedCosLatDeg) > 0.05) {
            cachedCosLatDeg = currentLat;
            cachedInvCosLat = 1.0 / Math.max(1e-6, Math.cos(Math.toRadians(currentLat)));
        }
        return cachedInvCosLat;
    }

    public boolean isCurrentSegmentTerminalDescent() {
        int n = waypoints.size();
        if (hasTerminalVerticalFinalSeg && currentSegment == n - 2) {
            return true;
        }
        return hasTwoPhaseTerminalDescent && currentSegment == n - 3;
    }

    public RuntimeSnapshot snapshot() {
        boolean terminalDescent = !takeoffClimbActive && !rtlActive && !divertLandingActive
                && isCurrentSegmentTerminalDescent();
        return new RuntimeSnapshot(
                sessionId,
                droneId,
                status,
                speed,
                timeScale,
                currentLat,
                currentLon,
                currentAlt,
                currentHeading,
                currentBattery,
                lastReportedBattery,
                calculateProgress(),
                cumulativeTraveled,
                currentSegment,
                activeScenario,
                failsafeRerouteActive,
                takeoffClimbActive,
                forcedDescentActive,
                holdingByCommand,
                terminalDescent,
                lastVertSpeedMps);
    }

    public void cancelFutures(boolean mayInterruptIfRunning) {
        ScheduledFuture<?> tickFuture = this.scheduledFuture;
        if (tickFuture != null) {
            tickFuture.cancel(mayInterruptIfRunning);
        }
    }

    public void registerActiveCommand(String commandId, String cmdType) {
        if (!cmdType.equals(this.activeCommandType)) {
            this.activeCommandIds.clear();
            this.activeCommandType = cmdType;
        }
        if (commandId != null && !commandId.isBlank() && !this.activeCommandIds.contains(commandId)) {
            this.activeCommandIds.add(commandId);
        }
    }

    public List<String> drainActiveCommandIdsExcept(String keepCommandId) {
        List<String> drained = new ArrayList<>();
        for (String id : activeCommandIds) {
            if (!id.equals(keepCommandId)) {
                drained.add(id);
            }
        }
        activeCommandIds.clear();
        activeCommandType = null;
        return drained;
    }

    public void drainActiveCommandsToAcks(List<PendingAck> out, String ackStatus, String message) {
        if (activeCommandIds.isEmpty()) {
            return;
        }
        String cmdType = this.activeCommandType;
        for (String cmdId : activeCommandIds) {
            out.add(new PendingAck(cmdId, droneId, flightId, cmdType, ackStatus, message));
        }
        activeCommandIds.clear();
        activeCommandType = null;
    }

    public double targetSpeedForCurrentSegment() {
        if (currentSegment < cachedSegments.length) {
            return cachedSegments[currentSegment].targetSpeed3dMps();
        }
        return cruiseSpeed;
    }

    public boolean isFinished() {
        return currentSegment >= cachedSegments.length;
    }

    public double calculateProgress() {
        return Math.min(100.0, Math.round((cumulativeTraveled / totalDistance) * 1000.0) / 10.0);
    }
}
