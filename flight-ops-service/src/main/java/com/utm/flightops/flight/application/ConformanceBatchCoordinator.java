package com.utm.flightops.flight.application;

import com.utm.flightops.flight.api.viewmodel.client.TelemetryBriefVm;
import com.utm.flightops.flight.application.ConformanceOutcomeModels.EvaluationOutcome;
import com.utm.flightops.flight.domain.engine.FlightStateMachine;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.ConformanceTuningConfig;
import com.utm.flightops.flight.domain.model.ConformanceStatus;
import com.utm.flightops.flight.domain.model.OperationalIntentState;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.entity.FlightConformance;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightConformanceRepository;
import com.utm.flightops.flight.infrastructure.redis.ConformanceStateSession;
import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

@Slf4j
final class ConformanceBatchCoordinator {

    private static final FlightStateMachine STATE_MACHINE = new FlightStateMachine();

    record PendingTransition(Flight flight, Optional<TelemetryBriefVm> telemetryOpt) {
    }

    private ConformanceBatchCoordinator() {
    }

    static List<PendingTransition> evaluateSteadyStateBatch(
            List<Flight> activeFlights,
            Set<String> activeIds,
            Map<String, Optional<TelemetryBriefVm>> telemetryByFlight,
            ConformanceStateSession redisSession,
            ConformanceTuningConfig tuning,
            ZonedDateTime now,
            FlightConformanceRepository conformanceRepository,
            ConformanceSampleEvaluator sampleEvaluator) {
        List<FlightConformance> existingList = activeIds.isEmpty()
                ? List.of()
                : conformanceRepository.findByFlightIdIn(activeIds);
        Map<String, FlightConformance> existingByFlightId = new HashMap<>(
                existingList != null ? existingList.size() * 2 : 4);
        if (existingList != null) {
            for (FlightConformance fc : existingList) {
                String fid = fc != null ? fc.resolveFlightId() : null;
                if (fid != null) {
                    existingByFlightId.put(fid, fc);
                }
            }
        }

        List<PendingTransition> transitions = new ArrayList<>();
        List<FlightConformance> steadyStateUpdates = new ArrayList<>();
        for (Flight flight : activeFlights) {
            String flightId = flight != null ? flight.getId() : null;
            if (flightId == null || !telemetryByFlight.containsKey(flightId)) {
                continue;
            }
            Optional<TelemetryBriefVm> telemetryOpt = telemetryByFlight.get(flightId);
            FlightConformance existing = existingByFlightId.get(flightId);
            if (existing == null
                    || existing.getStatus() != ConformanceStatus.CONFORMANT
                    || flight.getConformanceStatus() != ConformanceStatus.CONFORMANT) {
                transitions.add(new PendingTransition(flight, telemetryOpt));
                continue;
            }
            redisSession.beginSpeculative(flightId);
            try {
                FlightConformance working = copyConformance(existing, flight);
                EvaluationOutcome outcome = sampleEvaluator.evaluateState(
                        flight, working, telemetryOpt, tuning, now, false);
                if (isSteadyStateConformant(flight, outcome, redisSession.hasSpeculativeEmergency(flightId))) {
                    redisSession.commitSpeculative(flightId);
                    if (hasPersistedChange(working, existing)) {
                        applyMutableFields(working, existing);
                        steadyStateUpdates.add(existing);
                    }
                } else {
                    redisSession.rollbackSpeculative(flightId);
                    transitions.add(new PendingTransition(flight, telemetryOpt));
                }
            } catch (Exception ex) {
                redisSession.rollbackSpeculative(flightId);
                redisSession.discardFlight(flightId);
                log.error("Failed to evaluate conformance for flight '{}': {}", flightId, ex.getMessage(), ex);
            }
        }
        if (!steadyStateUpdates.isEmpty()) {
            conformanceRepository.saveAll(steadyStateUpdates);
        }
        return transitions;
    }

    private static boolean isSteadyStateConformant(
            Flight flight, EvaluationOutcome outcome, boolean hasSpeculativeEmergency) {
        if (outcome == null || hasSpeculativeEmergency) {
            return false;
        }
        ConformanceStatus nextStatus = outcome.conformance() != null ? outcome.conformance().getStatus() : null;
        if (nextStatus != ConformanceStatus.CONFORMANT || flight.getConformanceStatus() != ConformanceStatus.CONFORMANT) {
            return false;
        }
        OperationalIntentState desired = STATE_MACHINE.resolveDesiredOperationalIntentState(
                flight.getStatus(), flight.getOperationalIntentState(), nextStatus);
        if (desired != null && flight.getOperationalIntentState() != desired) {
            return false;
        }
        return outcome.conflictNotices().isEmpty()
                && outcome.emergencyNotices().isEmpty()
                && !outcome.recoveredToConformant()
                && outcome.reachedWaypointIndex() == null
                && outcome.landingCompletion() == null;
    }

    private static FlightConformance copyConformance(FlightConformance src, Flight flight) {
        FlightConformance copy = new FlightConformance();
        copy.setId(src.getId());
        copy.setFlight(flight);
        applyMutableFields(src, copy);
        return copy;
    }

    private static boolean hasPersistedChange(FlightConformance src, FlightConformance dst) {
        if (dst.getLastEvaluatedAt() == null || src.getLastEvaluatedAt() == null) {
            return true;
        }
        boolean secondAdvanced = !src.getLastEvaluatedAt().toInstant().truncatedTo(ChronoUnit.SECONDS)
                .equals(dst.getLastEvaluatedAt().toInstant().truncatedTo(ChronoUnit.SECONDS));
        return secondAdvanced
                || src.getStatus() != dst.getStatus()
                || !Objects.equals(src.getCrossTrackErrorM(), dst.getCrossTrackErrorM())
                || !Objects.equals(src.getVerticalErrorM(), dst.getVerticalErrorM())
                || !Objects.equals(src.getCorridorRadiusM(), dst.getCorridorRadiusM())
                || !Objects.equals(src.getAltitudeBufferM(), dst.getAltitudeBufferM())
                || !Objects.equals(src.getCurrentLatitude(), dst.getCurrentLatitude())
                || !Objects.equals(src.getCurrentLongitude(), dst.getCurrentLongitude())
                || !Objects.equals(src.getCurrentAltitude(), dst.getCurrentAltitude())
                || !Objects.equals(src.getCurrentSpeed(), dst.getCurrentSpeed())
                || !Objects.equals(src.getCurrentHeading(), dst.getCurrentHeading())
                || !sameInstant(src.getLastTelemetryTime(), dst.getLastTelemetryTime())
                || !sameInstant(src.getNonConformingSince(), dst.getNonConformingSince())
                || !sameInstant(src.getCurrentExcursionStartedAt(), dst.getCurrentExcursionStartedAt())
                || !Objects.equals(src.getExcursionCount(), dst.getExcursionCount())
                || !Objects.equals(src.getTotalEvaluatedSeconds(), dst.getTotalEvaluatedSeconds())
                || !Objects.equals(src.getTotalNonConformingSeconds(), dst.getTotalNonConformingSeconds())
                || !Objects.equals(src.getConformanceRatePct(), dst.getConformanceRatePct())
                || !Objects.equals(src.getLastTimeSyncDriftS(), dst.getLastTimeSyncDriftS())
                || !Objects.equals(src.getOperationalStatus(), dst.getOperationalStatus())
                || !Objects.equals(src.getViolations(), dst.getViolations());
    }

    private static boolean sameInstant(ZonedDateTime a, ZonedDateTime b) {
        if (a == b) {
            return true;
        }
        if (a == null || b == null) {
            return false;
        }
        return Math.abs(a.toInstant().getEpochSecond() - b.toInstant().getEpochSecond()) <= 1L
                && Math.abs(Duration.between(a.toInstant(), b.toInstant()).toNanos()) <= 1_000L;
    }

    private static void applyMutableFields(FlightConformance src, FlightConformance dst) {
        dst.setStatus(src.getStatus());
        dst.setCrossTrackErrorM(src.getCrossTrackErrorM());
        dst.setVerticalErrorM(src.getVerticalErrorM());
        dst.setCorridorRadiusM(src.getCorridorRadiusM());
        dst.setAltitudeBufferM(src.getAltitudeBufferM());
        dst.setCurrentLatitude(src.getCurrentLatitude());
        dst.setCurrentLongitude(src.getCurrentLongitude());
        dst.setCurrentAltitude(src.getCurrentAltitude());
        dst.setCurrentSpeed(src.getCurrentSpeed());
        dst.setCurrentHeading(src.getCurrentHeading());
        dst.setLastTelemetryTime(src.getLastTelemetryTime());
        dst.setLastEvaluatedAt(src.getLastEvaluatedAt());
        dst.setNonConformingSince(src.getNonConformingSince());
        dst.setCurrentExcursionStartedAt(src.getCurrentExcursionStartedAt());
        dst.setExcursionCount(src.getExcursionCount());
        dst.setTotalEvaluatedSeconds(src.getTotalEvaluatedSeconds());
        dst.setTotalNonConformingSeconds(src.getTotalNonConformingSeconds());
        dst.setConformanceRatePct(src.getConformanceRatePct());
        dst.setLastTimeSyncDriftS(src.getLastTimeSyncDriftS());
        dst.setOperationalStatus(src.getOperationalStatus());
        dst.setViolations(src.getViolations() != null ? new ArrayList<>(src.getViolations()) : null);
    }
}
