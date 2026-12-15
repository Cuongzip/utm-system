package com.utm.safety.emergency.domain.policy;

import com.utm.safety.emergency.domain.model.EmergencyDomainModels.AdsbAircraftPoint;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.BatteryDischargeEvaluationResult;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.BatteryWindowSnapshot;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.ComplianceContext;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.DroneEnergyProfile;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.PhysicsEnergyResult;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.ProtocolRule;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.SensorEvaluationResult;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.SensorPersistenceSnapshot;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.TelemetryAnomalyCandidate;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.TelemetrySample;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.WindVector;
import com.utm.safety.emergency.domain.model.EmergencySeverity;
import com.utm.safety.emergency.domain.model.EmergencyType;
import com.utm.safety.emergency.domain.model.ResponseAction;
import com.utm.safety.emergency.domain.model.VnAuthorityTier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Unit Tests: Emergency Pure-Java Domain Policies")
class EmergencyDomainPoliciesTest {

    private final EmergencyProtocolMatcher protocolMatcher = new EmergencyProtocolMatcher();
    private final ContingencyActionValidator actionValidator = new ContingencyActionValidator();
    private final TelemetryAnomalyDetector anomalyDetector = new TelemetryAnomalyDetector();

    @Test
    @DisplayName("EmergencyProtocolMatcher selects exact or nearest severity and enforces SORA ESTOP safety gate")
    void protocolMatcher_selectsNearestSeverityAndEvaluatesCompliance() {
        List<ProtocolRule> rules = List.of(
                new ProtocolRule("p-warn", EmergencyType.BATTERY_LOW, EmergencySeverity.WARNING,
                        ResponseAction.RTH, ResponseAction.LAND, true, 30, true, 40),
                new ProtocolRule("p-crit", EmergencyType.BATTERY_CRITICAL, EmergencySeverity.CRITICAL,
                        ResponseAction.LAND, ResponseAction.ESTOP, false, 0, true, 10));

        ProtocolRule fallback = protocolMatcher.findMatchingRule(rules, EmergencyType.BATTERY_LOW, EmergencySeverity.CRITICAL);
        assertThat(fallback).isNotNull();
        assertThat(fallback.id()).isEqualTo("p-warn");

        ComplianceContext urbanCtx = new ComplianceContext(
                "fl-1", "COMMERCIAL", "active", 130.0, 120.0, "DENSE_URBAN_UNDER_50000", "LAND_NOW");
        assertThat(protocolMatcher.shouldTriggerEstopSafetyGate(ResponseAction.ESTOP, ResponseAction.LAND, urbanCtx, 120.0))
                .isTrue();
        assertThat(protocolMatcher.resolveVnAuthorityTier(urbanCtx, 120.0))
                .isEqualTo(VnAuthorityTier.CUC_TAC_CHIEN);
        assertThat(protocolMatcher.mapLostC2Procedure("LAND_NOW")).isEqualTo(ResponseAction.LAND);
    }

    @Test
    @DisplayName("ContingencyActionValidator uses EnergyMath wind-triangle to distinguish headwind vs tailwind")
    void contingencyValidator_distinguishesHeadwindFromTailwind() {
        DroneEnergyProfile profile = new DroneEnergyProfile(400.0, 95.0, 400.0, 320.0, 12.0, 12.0);
        PhysicsEnergyResult headwind = actionValidator.evaluatePhysicsEnergy(
                5500.0, 0.0, 0.0, 24.0, profile, new WindVector(8.0, 0.0));
        PhysicsEnergyResult tailwind = actionValidator.evaluatePhysicsEnergy(
                5500.0, 0.0, 0.0, 24.0, profile, new WindVector(8.0, 180.0));

        assertThat(headwind.feasible()).isFalse();
        assertThat(tailwind.feasible()).isTrue();
        assertThat(tailwind.marginPct()).isGreaterThan(headwind.marginPct());
    }

    @Test
    @DisplayName("TelemetryAnomalyDetector applies M-of-N sensor persistence, OLS discharge slope, and ADS-B proximity")
    void anomalyDetector_evaluatesPersistenceSlopeAndAdsb() {
        Instant t0 = Instant.parse("2026-12-14T10:00:00Z");
        TelemetrySample weak1 = new TelemetrySample(
                "dr-1", "fl-1", 10.77, 106.70, 80.0, 80.0, 80.0, 38.0, 1.0, 12, 0.0, "AUTONOMOUS", t0);
        TelemetrySample weak2 = new TelemetrySample(
                "dr-1", "fl-1", 10.77, 106.70, 80.0, 80.0, 75.0, 37.0, 1.0, 12, 0.0, "AUTONOMOUS", t0.plusSeconds(20));
        TelemetrySample weak3 = new TelemetrySample(
                "dr-1", "fl-1", 10.77, 106.70, 80.0, 80.0, 70.0, 36.0, 1.0, 12, 0.0, "AUTONOMOUS", t0.plusSeconds(40));

        SensorEvaluationResult s1 = anomalyDetector.evaluateSensorThresholds(weak1, "AUTONOMOUS", false, SensorPersistenceSnapshot.empty());
        assertThat(s1.anomalies()).isEmpty();
        SensorEvaluationResult s2 = anomalyDetector.evaluateSensorThresholds(weak2, "AUTONOMOUS", false, s1.updatedPersistence());
        assertThat(s2.anomalies()).extracting(TelemetryAnomalyCandidate::emergencyType).contains(EmergencyType.SIGNAL_WEAK);

        BatteryDischargeEvaluationResult b1 = anomalyDetector.evaluateBatteryDischarge(weak1, false, BatteryWindowSnapshot.empty());
        BatteryDischargeEvaluationResult b2 = anomalyDetector.evaluateBatteryDischarge(weak2, false, b1.updatedWindow());
        BatteryDischargeEvaluationResult b3 = anomalyDetector.evaluateBatteryDischarge(weak3, false, b2.updatedWindow());
        assertThat(b3.anomaly()).isNotNull();
        assertThat(b3.anomaly().emergencyType()).isEqualTo(EmergencyType.BATTERY_RAPID_DISCHARGE);
        assertThat(b3.anomaly().severity()).isEqualTo(EmergencySeverity.CRITICAL);

        Map<Long, List<AdsbAircraftPoint>> grid = anomalyDetector.buildAdsbSpatialGrid(List.of(
                new AdsbAircraftPoint("888123", "HVN214", 10.771, 106.700, 90.0, false)));
        TelemetryAnomalyCandidate adsb = anomalyDetector.evaluateAdsbProximity(weak1, grid);
        assertThat(adsb).isNotNull();
        assertThat(adsb.emergencyType()).isEqualTo(EmergencyType.COLLISION_AIRCRAFT);
        assertThat(adsb.severity()).isEqualTo(EmergencySeverity.EMERGENCY);
    }
}
