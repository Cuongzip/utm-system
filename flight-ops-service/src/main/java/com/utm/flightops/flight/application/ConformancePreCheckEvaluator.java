package com.utm.flightops.flight.application;

import com.utm.flightops.flight.api.viewmodel.client.TelemetryBriefVm;
import com.utm.flightops.flight.application.ConformanceOutcomeModels.ConflictNotice;
import com.utm.flightops.flight.application.ConformanceOutcomeModels.EmergencyNotice;
import com.utm.flightops.flight.application.ConformanceOutcomeModels.EvaluationOutcome;
import com.utm.flightops.flight.domain.engine.ConformanceEnvelopeEvaluator;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.ConformanceTuningConfig;
import com.utm.flightops.flight.domain.model.ConformanceStatus;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.entity.FlightConformance;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightConformanceRepository;
import com.utm.flightops.flight.infrastructure.redis.ConformanceStateStore;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class ConformancePreCheckEvaluator {

    private ConformancePreCheckEvaluator() {
    }

    static EvaluationOutcome evaluateCriticalPreChecks(
            FlightConformanceRepository conformanceRepository,
            ConformanceStateStore stateStore,
            ConformanceEnvelopeEvaluator envelopeEvaluator,
            ConformanceSlaCoordinator slaCoordinator,
            Flight flight, FlightConformance conformance, TelemetryBriefVm telemetry, TelemetryBriefVm effectiveTel,
            String normalizedOpStatus, Double effectiveAlt, Double prevAlt, ZonedDateTime prevTime,
            long evalDeltaSec, ZonedDateTime now, ConformanceTuningConfig tuning,
            List<ConflictNotice> conflictNotices, List<EmergencyNotice> emergencyNotices) {
        return evaluateCriticalPreChecks(
                conformanceRepository, stateStore, envelopeEvaluator, slaCoordinator,
                flight, conformance, telemetry, effectiveTel, normalizedOpStatus, effectiveAlt,
                prevAlt, prevTime, evalDeltaSec, now, tuning, conflictNotices, emergencyNotices, true);
    }

    static EvaluationOutcome evaluateCriticalPreChecks(
            FlightConformanceRepository conformanceRepository,
            ConformanceStateStore stateStore,
            ConformanceEnvelopeEvaluator envelopeEvaluator,
            ConformanceSlaCoordinator slaCoordinator,
            Flight flight, FlightConformance conformance, TelemetryBriefVm telemetry, TelemetryBriefVm effectiveTel,
            String normalizedOpStatus, Double effectiveAlt, Double prevAlt, ZonedDateTime prevTime,
            long evalDeltaSec, ZonedDateTime now, ConformanceTuningConfig tuning,
            List<ConflictNotice> conflictNotices, List<EmergencyNotice> emergencyNotices, boolean persist) {
        long ageSeconds = Math.max(0, Duration.between(telemetry.getEffectiveTimestamp(), now).getSeconds());
        if (ageSeconds > tuning.telemetryTimeoutContingentSec()) {
            String msg = String.format("Telemetry lost for %d seconds (exceeded %ds emergency threshold)",
                    ageSeconds, tuning.telemetryTimeoutContingentSec());
            slaCoordinator.recordNonNominalSla(flight.getId(), conformance, ConformanceStatus.CONTINGENT, evalDeltaSec, now, List.of(msg));
            slaCoordinator.transitionStatus(flight, conformance, ConformanceStatus.CONTINGENT, msg, effectiveTel, null, null, conflictNotices, false);
            if (stateStore.markEmergencyReported(flight.getId(), "signal_lost")) {
                emergencyNotices.add(new EmergencyNotice(flight, "signal_lost", "critical", msg, effectiveTel,
                        slaCoordinator.buildSignalLostDetectionData(ageSeconds, effectiveTel)));
            }
            return saveOutcome(conformanceRepository, slaCoordinator, flight, conformance, conflictNotices, emergencyNotices, persist);
        }
        if (ageSeconds > tuning.telemetryTimeoutNonConformingSec()) {
            String msg = String.format("Telemetry lost for %d seconds (exceeded %ds warning threshold)",
                    ageSeconds, tuning.telemetryTimeoutNonConformingSec());
            List<String> staleViolations = new ArrayList<>(List.of(msg));
            ConformanceStatus finalStaleStatus = slaCoordinator.resolveRecoverableTimeoutAndSla(
                    flight, conformance, ConformanceStatus.NON_CONFORMING, staleViolations, evalDeltaSec, now, effectiveTel, emergencyNotices);
            slaCoordinator.transitionStatus(flight, conformance, finalStaleStatus, String.join("; ", staleViolations),
                    effectiveTel, null, null, conflictNotices, false);
            if (stateStore.markEmergencyReported(flight.getId(), "signal_weak")) {
                emergencyNotices.add(new EmergencyNotice(flight, "signal_weak", "warning", msg, effectiveTel,
                        slaCoordinator.buildSignalLostDetectionData(ageSeconds, effectiveTel)));
            }
            return saveOutcome(conformanceRepository, slaCoordinator, flight, conformance, conflictNotices, emergencyNotices, persist);
        }
        if ("EMERGENCY".equals(normalizedOpStatus)) {
            String msg = "Remote ID emergency operational status declared";
            slaCoordinator.recordNonNominalSla(flight.getId(), conformance, ConformanceStatus.CONTINGENT, evalDeltaSec, now, List.of(msg));
            slaCoordinator.transitionStatus(flight, conformance, ConformanceStatus.CONTINGENT, msg, effectiveTel, null, null, conflictNotices, false);
            if (stateStore.markEmergencyReported(flight.getId(), "rid_emergency")) {
                emergencyNotices.add(new EmergencyNotice(flight, "rid_emergency", "critical", msg, effectiveTel,
                        Map.of("operationalStatus", "EMERGENCY")));
            }
            return saveOutcome(conformanceRepository, slaCoordinator, flight, conformance, conflictNotices, emergencyNotices, persist);
        }
        String modeUpper = telemetry.flightMode() != null ? telemetry.flightMode().trim().toUpperCase() : "";
        boolean commandedVert = envelopeEvaluator.isCommandedVerticalPhase(normalizedOpStatus, modeUpper);
        if (effectiveAlt != null) {
            Double vz = envelopeEvaluator.computeVerticalSpeedMs(
                    telemetry.verticalSpeed(), effectiveAlt, prevAlt, prevTime, telemetry.getEffectiveTimestamp());
            if (envelopeEvaluator.isRapidDescent(commandedVert, vz)) {
                String msg = String.format("Rapid descent rate %.1f m/s detected! Suspected motor or propulsion failure", vz);
                slaCoordinator.recordNonNominalSla(flight.getId(), conformance, ConformanceStatus.CONTINGENT, evalDeltaSec, now, List.of(msg));
                slaCoordinator.transitionStatus(flight, conformance, ConformanceStatus.CONTINGENT, msg, effectiveTel, null, null, conflictNotices, false);
                if (stateStore.markEmergencyReported(flight.getId(), "motor_failure")) {
                    Map<String, Object> data = new LinkedHashMap<>();
                    data.put("descentRateMs", Math.round(vz * 10.0) / 10.0);
                    if (prevAlt != null) {
                        data.put("previousAltitude", prevAlt);
                    }
                    data.put("currentAltitude", effectiveAlt);
                    emergencyNotices.add(new EmergencyNotice(flight, "motor_failure", "critical", msg, effectiveTel, data));
                }
                return saveOutcome(conformanceRepository, slaCoordinator, flight, conformance, conflictNotices, emergencyNotices, persist);
            }
        }
        Double battery = telemetry.batteryPercentage();
        if (battery != null && battery <= 10.0) {
            String msg = String.format("Critical battery depletion: %.1f%%! Immediate failsafe landing or RTH required", battery);
            slaCoordinator.recordNonNominalSla(flight.getId(), conformance, ConformanceStatus.CONTINGENT, evalDeltaSec, now, List.of(msg));
            slaCoordinator.transitionStatus(flight, conformance, ConformanceStatus.CONTINGENT, msg, effectiveTel, null, null, conflictNotices, false);
            if (stateStore.markEmergencyReported(flight.getId(), "battery_critical")) {
                emergencyNotices.add(new EmergencyNotice(flight, "battery_critical", "critical", msg, effectiveTel,
                        Map.of("batteryPercentage", battery)));
            }
            return saveOutcome(conformanceRepository, slaCoordinator, flight, conformance, conflictNotices, emergencyNotices, persist);
        }
        return null;
    }

    private static EvaluationOutcome saveOutcome(
            FlightConformanceRepository conformanceRepository,
            ConformanceSlaCoordinator slaCoordinator,
            Flight flight, FlightConformance conformance,
            List<ConflictNotice> conflicts, List<EmergencyNotice> emergencies, boolean persist) {
        FlightConformance saved = conformance;
        if (persist) {
            slaCoordinator.updateFlightStatusAndSave(flight, conformance);
            saved = conformanceRepository.save(conformance);
        }
        return new EvaluationOutcome(flight, saved, conflicts, emergencies, null);
    }
}
