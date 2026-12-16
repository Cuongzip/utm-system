package com.utm.flightops.flight.application;

import com.utm.flightops.flight.api.viewmodel.client.TelemetryBriefVm;
import com.utm.flightops.flight.application.ConformanceOutcomeModels.ConflictNotice;
import com.utm.flightops.flight.application.ConformanceOutcomeModels.EmergencyNotice;
import com.utm.flightops.flight.application.ConformanceOutcomeModels.EvaluationOutcome;
import com.utm.flightops.flight.application.ConformanceOutcomeModels.ExternalLandingCompletion;
import com.utm.flightops.flight.domain.engine.ConformanceEnvelopeEvaluator;
import com.utm.flightops.flight.domain.engine.ConformanceHysteresisPolicy;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.ConformanceTuningConfig;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.CrossTrackResult;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.ReachedWaypointInfo;
import com.utm.flightops.flight.domain.model.ConformanceStatus;
import com.utm.flightops.flight.domain.model.FlightDomainModels.SpatialEnvelopeEvaluation;
import com.utm.flightops.flight.domain.model.FlightDomainModels.SpatialEnvelopeInput;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.infrastructure.mapper.FlightConformanceMapper;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.entity.FlightConformance;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightConformanceRepository;
import com.utm.flightops.flight.infrastructure.redis.ConformanceStateStore;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Component
@RequiredArgsConstructor
public class ConformanceSampleEvaluator {

    private static final double DEFAULT_CORRIDOR_RADIUS_M = 15.0;
    private static final double DEFAULT_ALTITUDE_BUFFER_M = 10.0;

    private final FlightConformanceRepository conformanceRepository;
    private final FlightConformanceMapper conformanceMapper;
    private final ConformanceStateStore stateStore;
    private final ConformanceEnvelopeEvaluator envelopeEvaluator;
    private final ConformanceHysteresisPolicy hysteresisPolicy;
    private final ConformanceSlaCoordinator slaCoordinator;
    private final ConformanceTrackingHelper trackingHelper;

    EvaluationOutcome evaluateAndPersistState(
            Flight flight, Optional<TelemetryBriefVm> telemetryOpt, ConformanceTuningConfig tuning, ZonedDateTime now) {
        FlightConformance conformance = conformanceRepository.findByFlightId(flight.getId())
                .orElseGet(() -> {
                    FlightConformance created = conformanceMapper.toEntity(flight);
                    if (created != null && created.getId() == null) {
                        created.setLastEvaluatedAt(now);
                    }
                    return created;
                });
        return evaluateState(flight, conformance, telemetryOpt, tuning, now, true);
    }

    EvaluationOutcome evaluateState(
            Flight flight, FlightConformance conformance, Optional<TelemetryBriefVm> telemetryOpt,
            ConformanceTuningConfig tuning, ZonedDateTime now, boolean persist) {
        List<ConflictNotice> conflictNotices = new ArrayList<>();
        List<EmergencyNotice> emergencyNotices = new ArrayList<>();
        long evalDeltaSec = hysteresisPolicy.computeEvalDeltaSeconds(conformance.getLastEvaluatedAt(), now);
        conformance.setLastEvaluatedAt(now);
        slaCoordinator.syncPerFlightThresholds(flight, conformance);

        if (telemetryOpt.isEmpty()) {
            slaCoordinator.handleMissingTelemetry(
                    flight, conformance, now, evalDeltaSec, tuning, conflictNotices, emergencyNotices);
            return saveOutcome(flight, conformance, conflictNotices, emergencyNotices, persist);
        }
        TelemetryBriefVm telemetry = telemetryOpt.get();
        if (telemetry.batteryPercentage() != null && flight.getId() != null) {
            stateStore.putLastKnownBatteryPct(flight.getId(), telemetry.batteryPercentage());
        }
        Double prevAlt = conformance.getCurrentAltitude();
        ZonedDateTime prevTime = conformance.getLastTelemetryTime();
        conformanceMapper.updateFromTelemetry(conformance, telemetry);
        String normalizedOpStatus = envelopeEvaluator.normalizeOperationalStatus(telemetry.operationalStatus());
        if (normalizedOpStatus != null) {
            conformance.setOperationalStatus(normalizedOpStatus);
        }
        Double rawDriftSec = telemetry.timestamp() != null
                ? Math.abs(Duration.between(telemetry.timestamp(), now).toMillis()) / 1000.0 : null;
        if (rawDriftSec != null) {
            conformance.setLastTimeSyncDriftS(Math.round(rawDriftSec * 100.0) / 100.0);
        }
        TelemetryBriefVm effectiveTel = slaCoordinator.resolveEffectiveTelemetry(flight, conformance, telemetry);
        Double effectiveAlt = telemetry.getEffectiveAltitudeAgl();

        EvaluationOutcome earlyOutcome = ConformancePreCheckEvaluator.evaluateCriticalPreChecks(
                conformanceRepository, stateStore, envelopeEvaluator, slaCoordinator,
                flight, conformance, telemetry, effectiveTel, normalizedOpStatus, effectiveAlt,
                prevAlt, prevTime, evalDeltaSec, now, tuning, conflictNotices, emergencyNotices, persist);
        if (earlyOutcome != null) {
            return earlyOutcome;
        }
        return evaluateSpatialAndFinalize(
                flight, conformance, telemetry, effectiveTel, normalizedOpStatus, effectiveAlt,
                rawDriftSec, evalDeltaSec, now, tuning, conflictNotices, emergencyNotices, persist);
    }

    private EvaluationOutcome evaluateSpatialAndFinalize(
            Flight flight, FlightConformance conformance, TelemetryBriefVm telemetry, TelemetryBriefVm effectiveTel,
            String normalizedOpStatus, Double effectiveAlt, Double rawDriftSec, long evalDeltaSec, ZonedDateTime now,
            ConformanceTuningConfig tuning, List<ConflictNotice> conflictNotices, List<EmergencyNotice> emergencyNotices,
            boolean persist) {
        String modeUpper = telemetry.flightMode() != null ? telemetry.flightMode().trim().toUpperCase() : "";
        List<List<Double>> activeContingency = trackingHelper.resolveActiveContingencyCorridor(flight);
        boolean executingDivergence = flight.getStatus() == FlightStatus.DIVERTED && activeContingency != null && activeContingency.size() >= 2;
        Double battery = telemetry.batteryPercentage();
        boolean isLowBattery = !executingDivergence && battery != null && battery <= 20.0;
        boolean isRidFailure = "REMOTE_ID_SYSTEM_FAILURE".equals(normalizedOpStatus);
        boolean isTimeSyncBreached = telemetry.isExternalSource() && rawDriftSec != null
                && rawDriftSec > ConformanceEnvelopeEvaluator.TIME_SYNC_MAX_DIFFERENTIAL_SEC;
        boolean isScheduleOverrun = !executingDivergence && envelopeEvaluator.isAirborneBeyondSchedule(
                flight.getStatus(), flight.getScheduledArrival(), normalizedOpStatus, modeUpper, effectiveAlt, now);

        if (telemetry.latitude() == null || telemetry.longitude() == null || effectiveAlt == null) {
            return handleNonSpatialSample(flight, conformance, effectiveTel, isRidFailure, isTimeSyncBreached,
                    rawDriftSec, isScheduleOverrun, isLowBattery, battery, evalDeltaSec, now,
                    conflictNotices, emergencyNotices, persist);
        }

        List<List<Double>> routeCoords = FlightRouteAndTelemetrySupport.parseRouteCoordinates(flight.getPlannedRoute());
        List<List<Double>> corridorCoords = executingDivergence ? activeContingency : routeCoords;
        double corridorRadiusM = conformance.getCorridorRadiusM() != null && conformance.getCorridorRadiusM() > 0.0
                ? conformance.getCorridorRadiusM() : DEFAULT_CORRIDOR_RADIUS_M;
        double altitudeBufferM = conformance.getAltitudeBufferM() != null && conformance.getAltitudeBufferM() > 0.0
                ? conformance.getAltitudeBufferM() : DEFAULT_ALTITUDE_BUFFER_M;

        ReachedWaypointInfo reachedInfo = flight.getStatus() == FlightStatus.DIVERTED
                ? null : trackingHelper.detectReachedWaypoint(flight, telemetry.latitude(), telemetry.longitude(), routeCoords);
        CrossTrackResult result = trackingHelper.evaluateCrossTrack(flight.getId(), telemetry.latitude(),
                telemetry.longitude(), effectiveAlt, corridorCoords, flight.getCruisingAltitudeM(), corridorRadiusM, altitudeBufferM);

        boolean inContingencyTransition = executingDivergence && trackingHelper.isInContingencyTransitionGrace(flight.getId(), now.toInstant());
        if (inContingencyTransition && !routeCoords.isEmpty() && result.crossTrackDistanceM() > corridorRadiusM) {
            CrossTrackResult plannedResult = trackingHelper.evaluateCrossTrack(null, telemetry.latitude(),
                    telemetry.longitude(), effectiveAlt, routeCoords, flight.getCruisingAltitudeM(), corridorRadiusM, altitudeBufferM);
            if (plannedResult.crossTrackDistanceM() < result.crossTrackDistanceM()) {
                result = plannedResult;
            }
        }

        boolean takeoffOrLanding = envelopeEvaluator.isTakeoffOrLandingPhase(normalizedOpStatus, modeUpper);
        boolean commandedVert = envelopeEvaluator.isCommandedVerticalPhase(normalizedOpStatus, modeUpper);
        double effectiveVertErrM = trackingHelper.computeEffectiveVerticalErrorM(
                flight, effectiveAlt, takeoffOrLanding, tuning.minSafeAltitudeM(), result, altitudeBufferM, now.toInstant());
        conformance.setCrossTrackErrorM(Math.round(result.crossTrackDistanceM() * 10.0) / 10.0);
        conformance.setVerticalErrorM(Math.round(effectiveVertErrM * 10.0) / 10.0);

        boolean hadPrevViolations = conformance.getViolations() != null && !conformance.getViolations().isEmpty();
        SpatialEnvelopeEvaluation eval = envelopeEvaluator.evaluateSpatialEnvelope(new SpatialEnvelopeInput(
                result.crossTrackDistanceM(), result.verticalErrorM(), result.expectedAltitudeM(),
                effectiveVertErrM, effectiveAlt, corridorRadiusM, altitudeBufferM, tuning.minSafeAltitudeM(),
                flight.getMaxAltitudeM(), takeoffOrLanding, commandedVert, inContingencyTransition,
                flight.getId() != null ? stateStore.getBreachHysteresis(flight.getId()) : null,
                isRidFailure, isTimeSyncBreached, rawDriftSec, isScheduleOverrun, isLowBattery, battery), hysteresisPolicy);

        if (flight.getId() != null) {
            stateStore.putBreachHysteresis(flight.getId(), eval.nextHysteresis());
        }
        if (isLowBattery && stateStore.markEmergencyReported(flight.getId(), "battery_low")) {
            emergencyNotices.add(new EmergencyNotice(flight, "battery_low", "warning",
                    String.format("Low battery level: %.1f%%. Return to base recommended", battery),
                    effectiveTel, Map.of("batteryPercentage", battery)));
        }

        List<String> violations = new ArrayList<>(eval.violations());
        ConformanceStatus finalStatus = slaCoordinator.resolveRecoverableTimeoutAndSla(
                flight, conformance, eval.tentativeStatus(), violations, evalDeltaSec, now, effectiveTel, emergencyNotices);
        boolean recovered = applySpatialStatusTransition(
                flight, conformance, finalStatus, eval, violations, hadPrevViolations, result, effectiveVertErrM,
                effectiveAlt, effectiveTel, conflictNotices, emergencyNotices);

        ExternalLandingCompletion landing = trackingHelper.evaluateExternalTouchdownCompletion(
                flight, telemetry, normalizedOpStatus, modeUpper, effectiveAlt, routeCoords, activeContingency, now, tuning);
        FlightConformance saved = conformance;
        if (persist) {
            slaCoordinator.updateFlightStatusAndSave(flight, conformance);
            saved = conformanceRepository.save(conformance);
        }
        return new EvaluationOutcome(flight, saved, conflictNotices, emergencyNotices,
                reachedInfo != null ? reachedInfo.waypointSequence() : null,
                reachedInfo != null && reachedInfo.waitForConfirmation(), recovered, landing);
    }

    private EvaluationOutcome handleNonSpatialSample(
            Flight flight, FlightConformance conformance, TelemetryBriefVm effectiveTel,
            boolean isRidFailure, boolean isTimeSyncBreached, Double rawDriftSec, boolean isScheduleOverrun,
            boolean isLowBattery, Double battery, long evalDeltaSec, ZonedDateTime now,
            List<ConflictNotice> conflictNotices, List<EmergencyNotice> emergencyNotices, boolean persist) {
        List<String> violations = new ArrayList<>();
        envelopeEvaluator.appendRegulatoryViolations(violations, isRidFailure, isTimeSyncBreached, rawDriftSec, isScheduleOverrun);
        if (isLowBattery) {
            String lowBatMsg = String.format("Low battery level: %.1f%%. Return to base recommended", battery);
            violations.add(lowBatMsg);
            if (stateStore.markEmergencyReported(flight.getId(), "battery_low")) {
                emergencyNotices.add(new EmergencyNotice(flight, "battery_low", "warning", lowBatMsg,
                        effectiveTel, Map.of("batteryPercentage", battery)));
            }
        }
        if (!violations.isEmpty()) {
            ConformanceStatus finalStatus = slaCoordinator.resolveRecoverableTimeoutAndSla(
                    flight, conformance, ConformanceStatus.NON_CONFORMING, violations, evalDeltaSec, now, effectiveTel, emergencyNotices);
            slaCoordinator.transitionStatus(flight, conformance, finalStatus, String.join("; ", violations),
                    effectiveTel, null, null, conflictNotices, false);
        } else {
            conformance.setViolations(null);
            ConformanceStatus preserved = conformance.getStatus() != null ? conformance.getStatus() : ConformanceStatus.UNKNOWN;
            if (preserved == ConformanceStatus.NON_CONFORMING || preserved == ConformanceStatus.CONTINGENT) {
                ConformanceStatus finalStatus = slaCoordinator.resolveRecoverableTimeoutAndSla(
                        flight, conformance, preserved, violations, evalDeltaSec, now, effectiveTel, emergencyNotices);
                if (finalStatus != preserved) {
                    slaCoordinator.transitionStatus(flight, conformance, finalStatus, String.join("; ", violations),
                            effectiveTel, null, null, conflictNotices, false);
                }
            } else {
                slaCoordinator.recordNominalSla(conformance, evalDeltaSec, false);
            }
        }
        return saveOutcome(flight, conformance, conflictNotices, emergencyNotices, persist);
    }

    private boolean applySpatialStatusTransition(
            Flight flight, FlightConformance conformance, ConformanceStatus finalStatus, SpatialEnvelopeEvaluation eval,
            List<String> violations, boolean hadPrevViolations, CrossTrackResult result, double effectiveVertErrM,
            double effectiveAlt, TelemetryBriefVm effectiveTel, List<ConflictNotice> conflictNotices,
            List<EmergencyNotice> emergencyNotices) {
        if (finalStatus == ConformanceStatus.CONTINGENT) {
            String msg = violations.isEmpty() ? "Contingency conformance state triggered" : String.join("; ", violations);
            slaCoordinator.transitionStatus(flight, conformance, ConformanceStatus.CONTINGENT, msg, effectiveTel,
                    eval.conflictType(), eval.alertType(), conflictNotices, eval.hasTrajectoryBreach() && !hadPrevViolations);
            if ((eval.lateralEmergencyBreach() || eval.criticalFloorBreach() || eval.criticalVerticalBreach())
                    && stateStore.markEmergencyReported(flight.getId(), "geofence_breach")) {
                Map<String, Object> breachData = new LinkedHashMap<>();
                breachData.put("crossTrackDistanceM", result.crossTrackDistanceM());
                breachData.put("verticalErrorM", effectiveVertErrM);
                breachData.put("altitude", effectiveAlt);
                emergencyNotices.add(new EmergencyNotice(flight, "geofence_breach", "critical",
                        "Severe 4D trajectory deviation: " + String.join("; ", violations), effectiveTel, breachData));
            }
            return false;
        }
        if (finalStatus == ConformanceStatus.NON_CONFORMING) {
            if (!violations.isEmpty() || eval.hasTrajectoryBreach()) {
                String msg = violations.isEmpty() ? "Non-conforming flight parameters detected" : String.join("; ", violations);
                slaCoordinator.transitionStatus(flight, conformance, ConformanceStatus.NON_CONFORMING, msg, effectiveTel,
                        eval.conflictType(), eval.alertType(), conflictNotices, eval.hasTrajectoryBreach() && !hadPrevViolations);
            }
            return false;
        }
        ConformanceStatus prevStatus = conformance.getStatus();
        slaCoordinator.transitionStatus(flight, conformance, ConformanceStatus.CONFORMANT,
                "Drone on planned 4D corridor trajectory", effectiveTel, null, null, conflictNotices, false);
        stateStore.clearReportedEmergencies(flight.getId());
        return prevStatus == ConformanceStatus.NON_CONFORMING || prevStatus == ConformanceStatus.CONTINGENT;
    }

    private EvaluationOutcome saveOutcome(
            Flight flight, FlightConformance conformance, List<ConflictNotice> conflicts,
            List<EmergencyNotice> emergencies, boolean persist) {
        FlightConformance saved = conformance;
        if (persist) {
            slaCoordinator.updateFlightStatusAndSave(flight, conformance);
            saved = conformanceRepository.save(conformance);
        }
        return new EvaluationOutcome(flight, saved, conflicts, emergencies, null);
    }
}
