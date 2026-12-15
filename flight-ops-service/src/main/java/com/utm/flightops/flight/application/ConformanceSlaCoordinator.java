package com.utm.flightops.flight.application;

import com.utm.flightops.flight.api.viewmodel.client.TelemetryBriefVm;
import com.utm.flightops.flight.application.ConformanceOutcomeModels.ConflictNotice;
import com.utm.flightops.flight.application.ConformanceOutcomeModels.EmergencyNotice;
import com.utm.flightops.flight.domain.engine.ConformanceHysteresisPolicy;
import com.utm.flightops.flight.domain.engine.ConformanceHysteresisPolicy.RollingExcursionRate;
import com.utm.flightops.flight.domain.engine.FlightStateMachine;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.ConformanceTuningConfig;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.ExcursionWindowState;
import com.utm.flightops.flight.domain.model.ConformanceStatus;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.domain.model.FlightWaypoint;
import com.utm.flightops.flight.domain.model.OperationalIntentState;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.entity.FlightConformance;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightRepository;
import com.utm.flightops.flight.infrastructure.redis.ConformanceStateStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
@Slf4j
public class ConformanceSlaCoordinator {

    private static final double DEFAULT_CORRIDOR_RADIUS_M = 15.0;
    private static final double DEFAULT_ALTITUDE_BUFFER_M = 10.0;

    private final FlightRepository flightRepository;
    private final ConformanceStateStore stateStore;
    private final FlightStateMachine stateMachine;
    private final ConformanceHysteresisPolicy hysteresisPolicy;

    void syncPerFlightThresholds(Flight flight, FlightConformance conformance) {
        if (flight != null && flight.getCorridorRadiusM() != null) {
            conformance.setCorridorRadiusM(flight.getCorridorRadiusM());
        } else if (conformance.getCorridorRadiusM() == null) {
            conformance.setCorridorRadiusM(DEFAULT_CORRIDOR_RADIUS_M);
        }
        if (flight != null && flight.getAltitudeBufferM() != null) {
            conformance.setAltitudeBufferM(flight.getAltitudeBufferM());
        } else if (conformance.getAltitudeBufferM() == null) {
            conformance.setAltitudeBufferM(DEFAULT_ALTITUDE_BUFFER_M);
        }
    }

    void updateFlightStatusAndSave(Flight flight, FlightConformance conformance) {
        boolean conformanceChanged = flight.getConformanceStatus() != conformance.getStatus();
        boolean operationalIntentChanged = false;
        OperationalIntentState desired = stateMachine.resolveDesiredOperationalIntentState(
                flight.getStatus(), flight.getOperationalIntentState(), conformance.getStatus());
        if (desired != null && flight.getOperationalIntentState() != desired) {
            flight.setOperationalIntentState(desired);
            operationalIntentChanged = true;
        }
        if (conformanceChanged || operationalIntentChanged) {
            flight.setConformanceStatus(conformance.getStatus());
            flightRepository.save(flight);
        }
    }

    TelemetryBriefVm resolveEffectiveTelemetry(
            Flight flight, FlightConformance conformance, TelemetryBriefVm liveTelemetry) {
        if (liveTelemetry != null && liveTelemetry.latitude() != null && liveTelemetry.longitude() != null) {
            return liveTelemetry;
        }
        Double lat = conformance != null ? conformance.getCurrentLatitude() : null;
        Double lon = conformance != null ? conformance.getCurrentLongitude() : null;
        Double alt = conformance != null ? conformance.getCurrentAltitude() : null;

        if ((lat == null || lon == null) && flight != null) {
            List<List<Double>> coords = FlightRouteAndTelemetrySupport.parseRouteCoordinates(flight.getPlannedRoute());
            if (!coords.isEmpty() && coords.getFirst() != null && coords.getFirst().size() >= 2) {
                lon = coords.getFirst().get(0);
                lat = coords.getFirst().get(1);
                if (alt == null && coords.getFirst().size() >= 3) {
                    alt = coords.getFirst().get(2);
                }
            } else if (flight.getWaypoints() != null && !flight.getWaypoints().isEmpty()) {
                FlightWaypoint firstWp = flight.getWaypoints().getFirst();
                if (firstWp != null) {
                    lat = firstWp.latitude();
                    lon = firstWp.longitude();
                    if (alt == null) {
                        alt = firstWp.altitude();
                    }
                }
            }
        }
        if (alt == null && flight != null) {
            alt = flight.getCruisingAltitudeM() != null ? flight.getCruisingAltitudeM() : 50.0;
        }
        Double battery = liveTelemetry != null && liveTelemetry.batteryPercentage() != null
                ? liveTelemetry.batteryPercentage()
                : (flight != null && flight.getId() != null ? stateStore.getLastKnownBatteryPct(flight.getId()) : null);
        ZonedDateTime ts = liveTelemetry != null && liveTelemetry.timestamp() != null
                ? liveTelemetry.timestamp()
                : (conformance != null ? conformance.getLastTelemetryTime() : null);

        return new TelemetryBriefVm(
                lat, lon, alt,
                conformance != null ? conformance.getCurrentSpeed() : null,
                conformance != null ? conformance.getCurrentHeading() : null,
                battery, ts);
    }

    Map<String, Object> buildSignalLostDetectionData(long lostSeconds, TelemetryBriefVm effectiveTel) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("lostSeconds", lostSeconds);
        if (effectiveTel != null && effectiveTel.batteryPercentage() != null) {
            data.put("batteryPercentage", effectiveTel.batteryPercentage());
        }
        return data;
    }

    void transitionStatus(
            Flight flight, FlightConformance conformance, ConformanceStatus newStatus, String message,
            TelemetryBriefVm telemetry, String conflictType, String alertType,
            List<ConflictNotice> conflictNotices, boolean reportNewTrajectoryViolation) {
        ConformanceStatus prevStatus = conformance.getStatus();
        conformance.setStatus(newStatus);
        if (prevStatus != newStatus
                || (reportNewTrajectoryViolation && newStatus == ConformanceStatus.NON_CONFORMING)) {
            if (prevStatus != newStatus) {
                log.info("Flight '{}' conformance transitioned: {} -> {}. Message: {}",
                        flight.getId(), prevStatus, newStatus, message);
            }
            if ((newStatus == ConformanceStatus.NON_CONFORMING || newStatus == ConformanceStatus.CONTINGENT)
                    && conflictType != null && !conflictType.isBlank()) {
                conflictNotices.add(new ConflictNotice(
                        flight, conformance, telemetry, message, conflictType, alertType));
            }
        }
    }

    void handleMissingTelemetry(
            Flight flight, FlightConformance conformance, ZonedDateTime now, long evalDeltaSec,
            ConformanceTuningConfig tuning, List<ConflictNotice> conflictNotices, List<EmergencyNotice> emergencyNotices) {
        if (flight.getStatus() != FlightStatus.ACTIVE && flight.getStatus() != FlightStatus.DIVERTED) {
            return;
        }
        ZonedDateTime referenceTime = conformance.getLastTelemetryTime() != null
                ? conformance.getLastTelemetryTime()
                : (flight.getActualDeparture() != null ? flight.getActualDeparture() : now);
        long missingSec = Math.max(0, Duration.between(referenceTime, now).getSeconds());
        TelemetryBriefVm effectiveTelemetry = resolveEffectiveTelemetry(flight, conformance, null);

        if (missingSec > tuning.telemetryTimeoutContingentSec()) {
            String msg = String.format("Telemetry stream absent for %d seconds (exceeded %ds emergency threshold)",
                    missingSec, tuning.telemetryTimeoutContingentSec());
            recordNonNominalSla(flight.getId(), conformance, ConformanceStatus.CONTINGENT, evalDeltaSec, now, List.of(msg));
            transitionStatus(flight, conformance, ConformanceStatus.CONTINGENT, msg,
                    effectiveTelemetry, null, null, conflictNotices, false);
            if (stateStore.markEmergencyReported(flight.getId(), "signal_lost")) {
                emergencyNotices.add(new EmergencyNotice(flight, "signal_lost", "critical", msg,
                        effectiveTelemetry, buildSignalLostDetectionData(missingSec, effectiveTelemetry)));
            }
        } else if (missingSec > tuning.telemetryTimeoutNonConformingSec()) {
            String msg = "Telemetry lost for " + missingSec + " seconds";
            List<String> staleViolations = new ArrayList<>();
            staleViolations.add(msg);
            ConformanceStatus finalStatus = resolveRecoverableTimeoutAndSla(
                    flight, conformance, ConformanceStatus.NON_CONFORMING, staleViolations,
                    evalDeltaSec, now, effectiveTelemetry, emergencyNotices);
            transitionStatus(flight, conformance, finalStatus,
                    String.join("; ", staleViolations), effectiveTelemetry, null, null, conflictNotices, false);
            if (stateStore.markEmergencyReported(flight.getId(), "signal_weak")) {
                emergencyNotices.add(new EmergencyNotice(flight, "signal_weak", "warning", msg,
                        effectiveTelemetry, buildSignalLostDetectionData(missingSec, effectiveTelemetry)));
            }
        } else {
            recordNominalSla(conformance, evalDeltaSec, false);
        }
    }

    void recordNominalSla(FlightConformance conformance, long evalDeltaSec, boolean resetExcursion) {
        long prevTotal = conformance.getTotalEvaluatedSeconds() != null ? conformance.getTotalEvaluatedSeconds() : 0L;
        long totalEval = prevTotal + evalDeltaSec;
        long totalNonConf = conformance.getTotalNonConformingSeconds() != null ? conformance.getTotalNonConformingSeconds() : 0L;
        conformance.setTotalEvaluatedSeconds(totalEval);
        conformance.setTotalNonConformingSeconds(totalNonConf);
        conformance.setConformanceRatePct(
                hysteresisPolicy.computeConformanceRatePct(totalEval, totalNonConf, conformance.getConformanceRatePct()));
        if (resetExcursion) {
            conformance.setNonConformingSince(null);
            conformance.setCurrentExcursionStartedAt(null);
        }
    }

    void recordNonNominalSla(
            String flightId, FlightConformance conformance, ConformanceStatus status,
            long evalDeltaSec, ZonedDateTime now, List<String> violations) {
        beginExcursionIfNeeded(flightId, conformance, status, now);
        long prevTotal = conformance.getTotalEvaluatedSeconds() != null ? conformance.getTotalEvaluatedSeconds() : 0L;
        long prevNonConf = conformance.getTotalNonConformingSeconds() != null ? conformance.getTotalNonConformingSeconds() : 0L;
        long totalEval = prevTotal + evalDeltaSec;
        long totalNonConf = prevNonConf + evalDeltaSec;
        conformance.setTotalEvaluatedSeconds(totalEval);
        conformance.setTotalNonConformingSeconds(totalNonConf);
        conformance.setConformanceRatePct(
                hysteresisPolicy.computeConformanceRatePct(totalEval, totalNonConf, conformance.getConformanceRatePct()));
        conformance.setViolations(violations == null || violations.isEmpty() ? null : new ArrayList<>(violations));
    }

    ConformanceStatus resolveRecoverableTimeoutAndSla(
            Flight flight, FlightConformance conformance, ConformanceStatus tentativeStatus,
            List<String> violations, long evalDeltaSec, ZonedDateTime now,
            TelemetryBriefVm effectiveTelemetry, List<EmergencyNotice> emergencyNotices) {
        String flightId = flight != null ? flight.getId() : null;
        ConformanceStatus resolved = tentativeStatus;
        boolean activelyNonNominal = tentativeStatus == ConformanceStatus.NON_CONFORMING
                || tentativeStatus == ConformanceStatus.CONTINGENT;
        if (activelyNonNominal) {
            beginExcursionIfNeeded(flightId, conformance, resolved, now);
            long excursionDurSec = hysteresisPolicy.computeExcursionDurationSeconds(
                    conformance.getCurrentExcursionStartedAt(), now);
            if (excursionDurSec > ConformanceHysteresisPolicy.OI_MAX_DURATION_PER_EXCURSION_SEC) {
                violations.add(String.format("Excursion duration %ds exceeded %ds ASTM F3548 limit",
                        excursionDurSec, ConformanceHysteresisPolicy.OI_MAX_DURATION_PER_EXCURSION_SEC));
            }
        }

        long prevTotal = conformance.getTotalEvaluatedSeconds() != null ? conformance.getTotalEvaluatedSeconds() : 0L;
        long prevNonConf = conformance.getTotalNonConformingSeconds() != null ? conformance.getTotalNonConformingSeconds() : 0L;
        long totalEval = prevTotal + evalDeltaSec;
        long totalNonConf = prevNonConf + (activelyNonNominal ? evalDeltaSec : 0L);
        conformance.setTotalEvaluatedSeconds(totalEval);
        conformance.setTotalNonConformingSeconds(totalNonConf);
        double rate = hysteresisPolicy.computeConformanceRatePct(totalEval, totalNonConf, conformance.getConformanceRatePct());
        conformance.setConformanceRatePct(rate);

        int excursionCount = conformance.getExcursionCount() != null ? conformance.getExcursionCount() : 0;
        ExcursionWindowState window = flightId != null ? stateStore.getExcursionWindow(flightId) : null;
        RollingExcursionRate rolling = hysteresisPolicy.computeRollingExcursionsPerHour(
                window, now.toInstant(), excursionCount, totalEval);
        if (flightId != null && rolling.prunedWindow() != null) {
            stateStore.putExcursionWindow(flightId, rolling.prunedWindow());
        }
        boolean excursionRateExceeded = hysteresisPolicy.isExcursionRateExceeded(rolling.ratePerHour());
        if (excursionRateExceeded) {
            violations.add(String.format("Excursion rate %.1f/hr exceeded %d/hr ASTM F3548 budget",
                    rolling.ratePerHour(), ConformanceHysteresisPolicy.OI_MAX_EXCURSIONS_PER_FLIGHT_HOUR));
            if (resolved == ConformanceStatus.CONFORMANT) {
                resolved = ConformanceStatus.NON_CONFORMING;
                if (conformance.getNonConformingSince() == null) {
                    conformance.setNonConformingSince(now);
                }
            }
        }
        if (hysteresisPolicy.isRateBelowMinimum(totalEval, rate)) {
            violations.add(String.format("Conformance rate %.1f%% below %.1f%% ASTM F3548 minimum",
                    rate, ConformanceHysteresisPolicy.OI_MIN_CONFORMANCE_PERCENT));
            if (resolved == ConformanceStatus.CONFORMANT) {
                resolved = ConformanceStatus.NON_CONFORMING;
            }
        }

        if (hysteresisPolicy.isRecoverableTimeoutExceeded(
                resolved, activelyNonNominal, excursionRateExceeded, conformance.getNonConformingSince(), now)) {
            long unrecoveredSec = Math.max(0L, Duration.between(conformance.getNonConformingSince(), now).getSeconds());
            resolved = ConformanceStatus.CONTINGENT;
            String timeoutMsg = String.format("Unrecovered non-conformance lasted %ds (exceeded %ds limit)",
                    unrecoveredSec, ConformanceHysteresisPolicy.MAX_RECOVERABLE_NON_CONFORMING_SEC);
            violations.add(timeoutMsg);
            if (stateStore.markEmergencyReported(flightId, "conformance_timeout")) {
                emergencyNotices.add(new EmergencyNotice(flight, "conformance_timeout", "critical",
                        timeoutMsg, effectiveTelemetry, Map.of("nonConformingSeconds", unrecoveredSec)));
            }
        } else if (hysteresisPolicy.shouldResetRecoverableTimers(resolved, activelyNonNominal, excursionRateExceeded)) {
            conformance.setNonConformingSince(null);
            conformance.setCurrentExcursionStartedAt(null);
        }
        conformance.setViolations(violations.isEmpty() ? null : new ArrayList<>(violations));
        return resolved;
    }

    private void beginExcursionIfNeeded(
            String flightId, FlightConformance conformance, ConformanceStatus status, ZonedDateTime now) {
        if (conformance.getCurrentExcursionStartedAt() == null) {
            conformance.setCurrentExcursionStartedAt(now);
            int prevCount = conformance.getExcursionCount() != null ? conformance.getExcursionCount() : 0;
            conformance.setExcursionCount(prevCount + 1);
            if (flightId != null) {
                stateStore.recordExcursion(flightId, now.toInstant());
            }
        }
        if (status == ConformanceStatus.NON_CONFORMING && conformance.getNonConformingSince() == null) {
            conformance.setNonConformingSince(now);
        }
    }
}
