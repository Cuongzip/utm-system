package com.utm.intelligence.foresight.application;

import com.utm.intelligence.foresight.application.port.ForesightStateStore;
import com.utm.intelligence.foresight.domain.CandidateDeltaEvaluator;
import com.utm.intelligence.foresight.domain.HorizontalCpaEstimator;
import com.utm.intelligence.foresight.domain.model.ForesightConstants;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.ActiveManeuverOverride;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.AgentState;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.ForesightAgent;
import com.utm.intelligence.foresight.domain.model.ForesightGeoMath;
import com.utm.intelligence.shared.port.IntelligenceInteropClientService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Component
@Slf4j
public class ForesightAltitudeTimerSupport {

    private final IntelligenceInteropClientService interopClient;
    private final ForesightStateStore stateStore;
    private final ForesightStateGatherer stateGatherer;
    private final HorizontalCpaEstimator cpaEstimator;
    private final CandidateDeltaEvaluator deltaEvaluator;
    private final Clock clock;

    public ForesightAltitudeTimerSupport(
            IntelligenceInteropClientService interopClient,
            ForesightStateStore stateStore,
            ForesightStateGatherer stateGatherer,
            HorizontalCpaEstimator cpaEstimator,
            CandidateDeltaEvaluator deltaEvaluator,
            Clock clock) {
        this.interopClient = interopClient;
        this.stateStore = stateStore;
        this.stateGatherer = stateGatherer;
        this.cpaEstimator = cpaEstimator;
        this.deltaEvaluator = deltaEvaluator;
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    public record ActivationOutcome(boolean finished, ActiveManeuverOverride executedOverride) {
    }

    public boolean evaluateAltitudeResumeDecision(
            String objectId, String droneId, String flightId, String partnerFlightId,
            double baseCruiseAltM, long startedAtMs, ActiveManeuverOverride expectedOverride) {
        if (!Objects.equals(stateStore.getManeuverOverride(objectId), expectedOverride)) {
            return true;
        }
        long elapsedMs = Math.max(0L, clock.millis() - startedAtMs);
        if (elapsedMs < ForesightConstants.ALTITUDE_RESUME_MIN_HOLD_SEC * 1000L) {
            return false;
        }
        List<AgentState> states = stateGatherer.gatherNowState();
        AgentState selfState = ForesightGeoMath.findStateById(states, objectId);
        if (selfState == null) {
            stateStore.removeManeuverOverride(objectId, expectedOverride);
            return true;
        }
        boolean timedOut = elapsedMs >= ForesightConstants.ALTITUDE_RESUME_MAX_WAIT_SEC * 1000L;
        if (!timedOut && !isAltitudeClearOfConflictToResume(states, selfState, objectId, partnerFlightId, baseCruiseAltM)) {
            return false;
        }
        if (stateStore.removeManeuverOverride(objectId, expectedOverride)) {
            boolean dispatched = interopClient.sendDroneCommand(droneId, flightId, "RESUME", 1, Map.of());
            log.info("Foresight altitude RESUME triggered for {} (flightId={}, timedOut={}, dispatched={})",
                    objectId, flightId, timedOut, dispatched);
        }
        return true;
    }

    public ActivationOutcome evaluateAltitudeActivationDecision(
            String objectId, String droneId, String flightId, String partnerFlightId,
            double targetAltM, double baseCruiseAltM, int leadSec, long activateAtMs,
            ActiveManeuverOverride expectedOverride, boolean scheduleWallClockResumeTimers) {
        if (!Objects.equals(stateStore.getManeuverOverride(objectId), expectedOverride)) {
            stateStore.removeArmedClearPollCount(objectId);
            return new ActivationOutcome(true, null);
        }
        Map<String, Integer> refinedTcpa = new HashMap<>(4);
        List<AgentState> states = stateGatherer.gatherNowState(false, refinedTcpa);
        AgentState selfState = ForesightGeoMath.findStateById(states, objectId);
        if (selfState == null) {
            stateStore.removeArmedClearPollCount(objectId);
            stateStore.removeManeuverOverride(objectId, expectedOverride);
            return new ActivationOutcome(true, null);
        }

        String partnerObjectId = partnerFlightId != null && !partnerFlightId.isBlank()
                ? "flight:" + partnerFlightId : null;
        int liveTcpa = refinedTcpa.containsKey(objectId)
                ? refinedTcpa.get(objectId)
                : cpaEstimator.estimateHorizontalCpaSec(
                        HorizontalCpaEstimator.withCleanAltitudeProbe(selfState, baseCruiseAltM),
                        states, baseCruiseAltM, partnerObjectId, ForesightConstants.AUTO_MONITOR_HORIZON_SEC);
        boolean convergingWithinTrigger = isArmedPairConvergingWithinTriggerDistance(
                states, selfState.object(), partnerObjectId, baseCruiseAltM, leadSec);

        if (liveTcpa < 0 && !convergingWithinTrigger) {
            int clearStreak = stateStore.incrementArmedClearPollCount(objectId);
            if (clearStreak >= ForesightConstants.ALTITUDE_ARMED_CANCEL_CONSECUTIVE_CLEAR) {
                stateStore.removeArmedClearPollCount(objectId);
                stateStore.removeManeuverOverride(objectId, expectedOverride);
                log.info("Disarmed tactical altitude maneuver for {} - conflict resolved prior to entry window",
                        objectId);
                return new ActivationOutcome(true, null);
            }
            return new ActivationOutcome(false, null);
        }
        stateStore.removeArmedClearPollCount(objectId);

        long nowMs = clock.millis();
        boolean insideWindow = (liveTcpa >= 0 && liveTcpa <= leadSec)
                || convergingWithinTrigger || nowMs >= activateAtMs;
        if (!insideWindow) {
            return new ActivationOutcome(false, null);
        }

        boolean dispatched = interopClient.sendDroneCommand(
                droneId, flightId, "SET_ALTITUDE", 1, Map.of("targetAltitude", targetAltM));
        if (!dispatched) {
            log.warn("Armed SET_ALTITUDE dispatch failed for {} (will retry)", objectId);
            return new ActivationOutcome(false, null);
        }

        long overrideTtlMs = scheduleWallClockResumeTimers
                ? (ForesightConstants.ALTITUDE_RESUME_MAX_WAIT_SEC + 30L) * 1000L : 45_000L;
        ActiveManeuverOverride execOverride = new ActiveManeuverOverride(
                "altitude", targetAltM, null, null, null, null, List.of(),
                nowMs + overrideTtlMs, baseCruiseAltM, nowMs,
                false, null, partnerFlightId, leadSec, expectedOverride.flightLabel(), null);
        if (!stateStore.replaceManeuverOverride(objectId, expectedOverride, execOverride)) {
            return new ActivationOutcome(true, null);
        }

        interopClient.resolveConflictsForFlight(
                flightId, partnerFlightId, "altitude_change", Map.of("targetAltitude", targetAltM));
        log.info("Activated tactical altitude maneuver for {} (flightId={}, targetAlt={}m, liveTcpa={}s, leadSec={}s)",
                objectId, flightId, targetAltM, liveTcpa, leadSec);
        return new ActivationOutcome(true, execOverride);
    }

    public boolean evaluateSpeedRestoreDecision(
            String objectId, String droneId, String flightId, String partnerFlightId,
            double baseCruiseSpeedMps, long startedAtMs, ActiveManeuverOverride expectedOverride) {
        if (!Objects.equals(stateStore.getManeuverOverride(objectId), expectedOverride)) {
            return true;
        }
        long elapsedMs = Math.max(0L, clock.millis() - startedAtMs);
        if (elapsedMs < ForesightConstants.SPEED_RESTORE_MIN_HOLD_SEC * 1000L) {
            return false;
        }
        List<AgentState> states = stateGatherer.gatherNowState();
        AgentState selfState = ForesightGeoMath.findStateById(states, objectId);
        if (selfState == null) {
            stateStore.removeManeuverOverride(objectId, expectedOverride);
            return true;
        }
        boolean timedOut = elapsedMs >= ForesightConstants.SPEED_RESTORE_MAX_WAIT_SEC * 1000L;
        if (!timedOut && !isSpeedClearOfConflictToRestore(states, selfState, objectId, partnerFlightId, baseCruiseSpeedMps)) {
            return false;
        }
        if (stateStore.removeManeuverOverride(objectId, expectedOverride)) {
            boolean dispatched = interopClient.sendDroneCommand(
                    droneId, flightId, "CONFIGURE", 2,
                    Map.of("targetSpeedMps", baseCruiseSpeedMps, "speed", baseCruiseSpeedMps));
            log.info("Foresight cruise speed restore triggered for {} (flightId={}, speed={}m/s, timedOut={}, dispatched={})",
                    objectId, flightId, baseCruiseSpeedMps, timedOut, dispatched);
        }
        return true;
    }

    private boolean isAltitudeClearOfConflictToResume(
            List<AgentState> states, AgentState selfState, String objectId,
            String partnerFlightId, double baseCruiseAltM) {
        String partnerObjectId = (partnerFlightId != null && !partnerFlightId.isBlank()) ? "flight:" + partnerFlightId : null;
        ForesightAgent selfObj = selfState.object();
        if (partnerObjectId != null) {
            AgentState partner = ForesightGeoMath.findStateById(states, partnerObjectId);
            if (partner != null && ForesightGeoMath.isHorizontallyConvergingWithinBuffer(
                    selfObj, partner.object(), ForesightConstants.ALTITUDE_RESUME_HORIZ_BUFFER_M,
                    ForesightConstants.ALTITUDE_RESUME_CONVERGENCE_WINDOW_SEC)) {
                return false;
            }
        }
        for (AgentState other : states) {
            if (other == null || other.object() == null || objectId.equals(other.object().id())
                    || (partnerObjectId != null && partnerObjectId.equals(other.object().id()))) continue;
            boolean nearCruiseBand = Math.abs(other.object().altitudeM() - baseCruiseAltM) <= 45.0
                    || (other.targetAltitudeM() != null && Math.abs(other.targetAltitudeM() - baseCruiseAltM) <= 45.0);
            if (nearCruiseBand && ForesightGeoMath.isHorizontallyConvergingWithinBuffer(
                    selfObj, other.object(), ForesightConstants.ALTITUDE_RESUME_HORIZ_BUFFER_M,
                    ForesightConstants.ALTITUDE_RESUME_CONVERGENCE_WINDOW_SEC)) {
                return false;
            }
        }
        int selfIdx = ForesightGeoMath.findStateIndexById(states, objectId);
        if (selfIdx < 0) return true;
        AgentState s = states.get(selfIdx);
        ForesightAgent o = s.object();
        double climbRate = Math.abs(baseCruiseAltM - o.altitudeM()) > 1.0
                ? (baseCruiseAltM > o.altitudeM() ? 4.5 : -4.5) : 0.0;
        AgentState restoredSelf = new AgentState(
                new ForesightAgent(o.id(), o.kind(), o.label(), o.lat(), o.lon(), o.altitudeM(),
                        o.headingDeg(), o.speedMps(), climbRate),
                baseCruiseAltM, s.remainingHoldSec(), s.resumeHeadingDeg(), s.resumeSpeedMps(),
                s.remainingWaypoints(), s.flightType(), s.batteryPercentage(),
                null, null, 0, null, 0, s.priority(), s.specialOperation(), s.flightStatus());
        return deltaEvaluator.isSingleAgentClearOfConflicts(
                states, restoredSelf, selfIdx,
                ForesightConstants.ALTITUDE_RESUME_PREDICT_HORIZON_SEC,
                ForesightConstants.ALTITUDE_RESUME_PREDICT_STEP_SEC,
                ForesightVmMapper.toDomainWinds(interopClient.getMetarReports()));
    }

    private boolean isSpeedClearOfConflictToRestore(
            List<AgentState> states, AgentState selfState, String objectId,
            String partnerFlightId, double baseCruiseSpeedMps) {
        String partnerObjectId = (partnerFlightId != null && !partnerFlightId.isBlank()) ? "flight:" + partnerFlightId : null;
        ForesightAgent o0 = selfState.object();
        ForesightAgent restoredObj = new ForesightAgent(
                o0.id(), o0.kind(), o0.label(), o0.lat(), o0.lon(), o0.altitudeM(),
                o0.headingDeg(), baseCruiseSpeedMps, o0.verticalSpeedMps());
        if (partnerObjectId != null) {
            AgentState partner = ForesightGeoMath.findStateById(states, partnerObjectId);
            if (partner != null && ForesightGeoMath.isHorizontallyConvergingWithinBuffer(
                    restoredObj, partner.object(), ForesightConstants.ALTITUDE_RESUME_HORIZ_BUFFER_M,
                    ForesightConstants.ALTITUDE_RESUME_CONVERGENCE_WINDOW_SEC)) {
                return false;
            }
        }
        int selfIdx = ForesightGeoMath.findStateIndexById(states, objectId);
        if (selfIdx < 0) return true;
        AgentState s = states.get(selfIdx);
        AgentState restoredSelf = new AgentState(
                restoredObj, s.targetAltitudeM(), s.remainingHoldSec(), s.resumeHeadingDeg(),
                baseCruiseSpeedMps, s.remainingWaypoints(), s.flightType(), s.batteryPercentage(),
                null, null, 0, null, 0, s.priority(), s.specialOperation(), s.flightStatus());
        return deltaEvaluator.isSingleAgentClearOfConflicts(
                states, restoredSelf, selfIdx,
                ForesightConstants.ALTITUDE_RESUME_PREDICT_HORIZON_SEC,
                ForesightConstants.ALTITUDE_RESUME_PREDICT_STEP_SEC,
                ForesightVmMapper.toDomainWinds(interopClient.getMetarReports()));
    }

    private boolean isArmedPairConvergingWithinTriggerDistance(
            List<AgentState> states, ForesightAgent selfObj, String partnerObjectId,
            double baseCruiseAltM, int leadSec) {
        double windowSec = Math.max(leadSec + 20.0, 55.0);
        double bufferM = Math.max(ForesightConstants.ALTITUDE_RESUME_HORIZ_BUFFER_M, 300.0);
        for (AgentState other : states) {
            if (other == null || other.object() == null || selfObj.id().equals(other.object().id())) continue;
            boolean isPartner = partnerObjectId != null && partnerObjectId.equals(other.object().id());
            boolean nearBand = Math.abs(other.object().altitudeM() - baseCruiseAltM) <= 45.0
                    || (other.targetAltitudeM() != null && Math.abs(other.targetAltitudeM() - baseCruiseAltM) <= 45.0);
            if (!isPartner && !nearBand) continue;
            double dist = ForesightGeoMath.haversineMeters(
                    selfObj.lat(), selfObj.lon(), other.object().lat(), other.object().lon());
            if (dist <= ForesightConstants.ALTITUDE_ARMED_HORIZ_TRIGGER_M
                    && ForesightGeoMath.isHorizontallyConvergingWithinBuffer(selfObj, other.object(), bufferM, windowSec)) {
                return true;
            }
        }
        return false;
    }
}
