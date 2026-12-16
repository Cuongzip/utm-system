package com.utm.safety.emergency;

import com.utm.safety.emergency.domain.model.EmergencyDomainModels.AdsbAircraftPoint;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.BatteryDischargeEvaluationResult;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.BatteryWindowSnapshot;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.SensorEvaluationResult;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.SensorPersistenceSnapshot;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.TelemetryAnomalyCandidate;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.TelemetrySample;
import com.utm.safety.emergency.domain.model.EmergencySeverity;
import com.utm.safety.emergency.domain.model.EmergencyType;
import com.utm.safety.emergency.domain.policy.TelemetryAnomalyDetector;
import com.utm.starter.math.GeoMath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Standards Equivalence: Emergency Sensor Anomaly, 2-of-3 Persistence & OLS Battery Slope")
class EmergencyStandardsEquivalenceTest {

    private static final int SAMPLES = Integer.getInteger("equivalence.samples", 1000);
    private static final Instant BASE_TIME = Instant.parse("2026-12-16T08:00:00Z");

    private final TelemetryAnomalyDetector detector = new TelemetryAnomalyDetector();

    @Test
    @DisplayName("Sensor thresholds and 2-of-3 persistence match independent reference state machine")
    void evaluateSensorThresholds_randomizedStream_matchesOracle() {
        Random rng = new Random(20261216L);
        SensorPersistenceSnapshot actualState = SensorPersistenceSnapshot.empty();
        int sigMask = 0, gpsMask = 0;
        boolean sigLatched = false, gpsLatched = false;
        String[] modes = {"AUTONOMOUS", "GUIDED", "LOITER", "LANDING", "RTL"};

        for (int i = 0; i < SAMPLES; i++) {
            String mode = modes[rng.nextInt(modes.length)];
            boolean activeManeuver = mode.equals("LANDING") || mode.equals("RTL");
            double batt = rng.nextDouble() * 35.0;
            double sig = rng.nextDouble() * 80.0;
            double hdop = 0.8 + rng.nextDouble() * 6.0;
            int sats = 1 + rng.nextInt(12);
            double vs = -8.0 + rng.nextDouble() * 10.0;
            double alt = 2.0 + rng.nextDouble() * 60.0;
            TelemetrySample sample = new TelemetrySample(
                    "d1", "f1", 10.77, 106.70, alt, alt, batt, sig, hdop, sats, vs, mode, BASE_TIME.plusSeconds(i));

            SensorEvaluationResult res = detector.evaluateSensorThresholds(sample, mode, activeManeuver, actualState);
            actualState = res.updatedPersistence();

            List<EmergencySeverity> expectedBattSev = new ArrayList<>();
            if (batt <= 5.0) expectedBattSev.add(EmergencySeverity.EMERGENCY);
            else if (batt <= 10.0) expectedBattSev.add(EmergencySeverity.CRITICAL);
            else if (!activeManeuver && batt <= 20.0) expectedBattSev.add(EmergencySeverity.WARNING);

            boolean expectSigLost = false, expectSigWeak = false;
            if (sig < 20.0) { sigMask = 0; sigLatched = false; expectSigLost = true; }
            else if (sig < 50.0) {
                sigMask = ((sigMask << 1) | 1) & 0b111;
                if (sigLatched || Integer.bitCount(sigMask) >= 2) { sigLatched = true; expectSigWeak = true; }
            } else if (sig >= 55.0) { sigMask = 0; sigLatched = false; }
            else { sigMask = (sigMask << 1) & 0b111; }

            boolean gpsLost = hdop > 5.0 || sats < 4;
            boolean gpsDeg = !gpsLost && (hdop > 2.0 || sats < 6);
            boolean gpsClear = !gpsLost && !gpsDeg && hdop <= 1.8 && sats >= 7;
            boolean expectGpsLost = false, expectGpsDeg = false;
            if (gpsLost) { gpsMask = 0; gpsLatched = false; expectGpsLost = true; }
            else if (gpsDeg) {
                gpsMask = ((gpsMask << 1) | 1) & 0b111;
                if (gpsLatched || Integer.bitCount(gpsMask) >= 2) { gpsLatched = true; expectGpsDeg = true; }
            } else if (gpsClear) { gpsMask = 0; gpsLatched = false; }
            else { gpsMask = (gpsMask << 1) & 0b111; }

            boolean commanded = mode.equals("LANDING") || mode.equals("RTL");
            boolean expectMotor = !commanded && vs <= -5.0 && alt > 5.0;

            List<TelemetryAnomalyCandidate> out = res.anomalies();
            assertThat(out.stream().filter(a -> a.emergencyType() == EmergencyType.BATTERY_CRITICAL
                    || a.emergencyType() == EmergencyType.BATTERY_LOW).map(TelemetryAnomalyCandidate::severity).toList())
                    .isEqualTo(expectedBattSev);
            assertThat(out.stream().anyMatch(a -> a.emergencyType() == EmergencyType.SIGNAL_LOST)).isEqualTo(expectSigLost);
            assertThat(out.stream().anyMatch(a -> a.emergencyType() == EmergencyType.SIGNAL_WEAK)).isEqualTo(expectSigWeak);
            assertThat(out.stream().anyMatch(a -> a.emergencyType() == EmergencyType.GPS_LOST)).isEqualTo(expectGpsLost);
            assertThat(out.stream().anyMatch(a -> a.emergencyType() == EmergencyType.GPS_DEGRADED)).isEqualTo(expectGpsDeg);
            assertThat(out.stream().anyMatch(a -> a.emergencyType() == EmergencyType.MOTOR_FAILURE)).isEqualTo(expectMotor);
            assertThat(actualState.signalWeakMask()).isEqualTo(sigMask);
            assertThat(actualState.gpsDegradedMask()).isEqualTo(gpsMask);
        }
    }

    @Test
    @DisplayName("OLS battery discharge slope triggers warning at >=2.0%/min and critical at >=5.0%/min when drop >=2.5%")
    void evaluateBatteryDischarge_linearSlopes_matchOlsOracle() {
        double[] ratesPerMin = {1.0, 2.6, 3.5, 5.2, 12.0};
        for (double rate : ratesPerMin) {
            BatteryWindowSnapshot win = BatteryWindowSnapshot.empty();
            TelemetryAnomalyCandidate last = null;
            for (int sec = 0; sec <= 60; sec += 1) {
                double soc = 90.0 - (rate / 60.0) * sec;
                TelemetrySample s = new TelemetrySample(
                        "d1", "f1", 10.77, 106.70, 50.0, 50.0, soc, 80.0, 1.0, 12, 0.0, "AUTONOMOUS", BASE_TIME.plusSeconds(sec));
                BatteryDischargeEvaluationResult r = detector.evaluateBatteryDischarge(s, false, win);
                win = r.updatedWindow();
                last = r.anomaly();
            }
            if (rate < 2.5) {
                assertThat(last).isNull();
            } else if (rate < 5.0) {
                assertThat(last).isNotNull();
                assertThat(last.severity()).isEqualTo(EmergencySeverity.WARNING);
            } else {
                assertThat(last).isNotNull();
                assertThat(last.severity()).isEqualTo(EmergencySeverity.CRITICAL);
            }
        }
    }

    @Test
    @DisplayName("ADS-B spatial grid proximity matches brute-force Haversine scan with zero false negatives")
    void evaluateAdsbProximity_randomizedAircraft_matchesBruteForce() {
        Random rng = new Random(20261216L + 17L);
        List<AdsbAircraftPoint> aircraft = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            aircraft.add(new AdsbAircraftPoint(
                    "H" + i, "CS" + i,
                    10.74 + rng.nextDouble() * 0.06,
                    106.67 + rng.nextDouble() * 0.06,
                    rng.nextDouble() * 400.0,
                    rng.nextInt(10) == 0));
        }
        Map<Long, List<AdsbAircraftPoint>> grid = detector.buildAdsbSpatialGrid(aircraft);
        for (int i = 0; i < SAMPLES; i++) {
            double lat = 10.74 + rng.nextDouble() * 0.06;
            double lon = 106.67 + rng.nextDouble() * 0.06;
            double alt = rng.nextDouble() * 350.0;
            TelemetrySample s = new TelemetrySample(
                    "d1", "f1", lat, lon, alt, alt, 80.0, 80.0, 1.0, 12, 0.0, "AUTONOMOUS", BASE_TIME);
            TelemetryAnomalyCandidate actual = detector.evaluateAdsbProximity(s, grid);

            double bestDist = 1000.0;
            String bestCallsign = null;
            for (AdsbAircraftPoint ac : aircraft) {
                if (Boolean.TRUE.equals(ac.onGround())) continue;
                if (Math.abs(ac.effectiveAltitudeM() - alt) > 150.0) continue;
                double d = GeoMath.haversineMeters(lat, lon, ac.latitude(), ac.longitude());
                if (d < bestDist) {
                    bestDist = d;
                    bestCallsign = ac.callsign();
                }
            }
            if (bestCallsign == null) {
                assertThat(actual).isNull();
            } else {
                assertThat(actual).isNotNull();
                assertThat(actual.detectionData().get("aircraftCallsign")).isEqualTo(bestCallsign);
                assertThat(actual.severity()).isEqualTo(bestDist < 500.0 ? EmergencySeverity.EMERGENCY : EmergencySeverity.CRITICAL);
            }
        }
    }
}
