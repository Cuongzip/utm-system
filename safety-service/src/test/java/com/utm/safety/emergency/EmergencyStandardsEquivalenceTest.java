package com.utm.safety.emergency;

import com.utm.safety.emergency.api.viewmodel.client.TelemetryStreamVm;
import com.utm.safety.emergency.api.viewmodel.incident.EmergencyIncidentPostVm;
import com.utm.safety.emergency.application.EmergencyIncidentService;
import com.utm.safety.emergency.application.TelemetryAnomalyDetectionUseCase;
import com.utm.safety.emergency.application.port.EmergencyDetectorStateStore;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.AdsbAircraftPoint;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.BatteryDischargeEvaluationResult;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.BatteryWindowSnapshot;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.MutableBatteryRing;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.SensorEvaluationResult;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.SensorPersistenceSnapshot;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.TelemetryAnomalyCandidate;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.TelemetrySample;
import com.utm.safety.emergency.domain.model.EmergencySeverity;
import com.utm.safety.emergency.domain.model.EmergencyType;
import com.utm.safety.emergency.domain.policy.TelemetryAnomalyDetector;
import com.utm.safety.emergency.infrastructure.redis.RedisEmergencyDetectorStateStore;
import com.utm.starter.math.GeoMath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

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

    @Test
    @DisplayName("Debounced Redis store and in-place battery ring match un-debounced reference across 10,000 multi-drone packets")
    @SuppressWarnings("unchecked")
    void debouncedStoreAndInPlaceRing_10000Packets_matchUndebouncedReference() {
        Map<String, String> backing = new ConcurrentHashMap<>();
        AtomicInteger redisSets = new AtomicInteger();
        StringRedisTemplate template = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(template.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(anyString())).thenAnswer(inv -> backing.get(inv.getArgument(0)));
        doAnswer(inv -> {
            backing.put(inv.getArgument(0), inv.getArgument(1));
            redisSets.incrementAndGet();
            return null;
        }).when(valueOps).set(anyString(), anyString(), any(Duration.class));
        when(template.delete(anyString())).thenAnswer(inv -> backing.remove(inv.getArgument(0)) != null);

        AtomicReference<Instant> nowRef = new AtomicReference<>(BASE_TIME);
        Clock clock = new Clock() {
            @Override public ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(ZoneId zone) { return this; }
            @Override public Instant instant() { return nowRef.get(); }
        };

        RedisEmergencyDetectorStateStore debouncedStore = new RedisEmergencyDetectorStateStore(
                EmergencyTestAssembler.providerOf(template), EmergencyTestAssembler.providerOf(null), clock, 2_000L);
        EmergencyDetectorStateStore referenceStore = new EmergencyDetectorStateStore() {
            private final Map<String, SensorPersistenceSnapshot> sensors = new ConcurrentHashMap<>();
            private final Map<String, BatteryWindowSnapshot> batteries = new ConcurrentHashMap<>();
            private final Map<String, Instant> cooldowns = new ConcurrentHashMap<>();

            @Override
            public SensorPersistenceSnapshot updateSensorPersistence(
                    String droneId, Function<SensorPersistenceSnapshot, SensorPersistenceSnapshot> updater) {
                return sensors.compute(droneId, (k, v) -> updater.apply(v));
            }

            @Override
            public BatteryWindowSnapshot updateBatteryWindow(
                    String droneId, Function<BatteryWindowSnapshot, BatteryWindowSnapshot> updater) {
                return batteries.compute(droneId, (k, v) -> updater.apply(v));
            }

            @Override
            public boolean isCooldownActive(String droneId, String key, Instant sampleTime, long cooldownSeconds) {
                Instant last = cooldowns.get(key);
                return last != null && Duration.between(last, sampleTime).getSeconds() < cooldownSeconds;
            }

            @Override
            public void stampCooldown(String droneId, String key, Instant sampleTime, long cooldownSeconds) {
                cooldowns.put(key, sampleTime);
            }

            @Override
            public void evictStaleState(Instant now, long windowSeconds, long cooldownSeconds) {
            }
        };

        List<String> debouncedEvents = new ArrayList<>();
        List<String> referenceEvents = new ArrayList<>();
        EmergencyIncidentService debouncedSvc = mock(EmergencyIncidentService.class);
        EmergencyIncidentService referenceSvc = mock(EmergencyIncidentService.class);
        when(debouncedSvc.createIncident(any(EmergencyIncidentPostVm.class), anyString())).thenAnswer(inv -> {
            debouncedEvents.add(formatIncident(inv.getArgument(0)));
            return null;
        });
        when(referenceSvc.createIncident(any(EmergencyIncidentPostVm.class), anyString())).thenAnswer(inv -> {
            referenceEvents.add(formatIncident(inv.getArgument(0)));
            return null;
        });

        TelemetryAnomalyDetectionUseCase debouncedUc = new TelemetryAnomalyDetectionUseCase(debouncedSvc, null, debouncedStore, detector);
        TelemetryAnomalyDetectionUseCase referenceUc = new TelemetryAnomalyDetectionUseCase(referenceSvc, null, referenceStore, detector);

        Random rng = new Random(20261216L + 55L);
        int drones = 5;
        double[] soc = {95.0, 95.0, 95.0, 95.0, 95.0};
        long[] sampleSec = {0, 0, 0, 0, 0};
        String[] modes = {"AUTONOMOUS", "AUTONOMOUS", "GUIDED", "RTL", "LANDING"};
        int totalPackets = Math.max(10_000, SAMPLES);

        for (int i = 0; i < totalPackets; i++) {
            int d = i % drones;
            nowRef.set(nowRef.get().plusMillis(d == 0 ? 150L : 50L));
            long deltaSec = rng.nextInt(12) == 0 ? -rng.nextInt(4) : 1L + rng.nextInt(2);
            sampleSec[d] = Math.max(0L, sampleSec[d] + deltaSec);
            double drain = switch (d) {
                case 0 -> 0.002;
                case 1 -> 0.018;
                case 2 -> (i % 400 < 80) ? 0.055 : 0.01;
                case 3 -> (i % 300 < 35) ? 0.14 : 0.008;
                default -> rng.nextDouble() * 0.09;
            };
            soc[d] = soc[d] - drain;
            if (soc[d] < 2.0) soc[d] = 95.0;

            double sig = (d == 4 && rng.nextInt(4) == 0) ? rng.nextDouble() * 65.0 : 85.0;
            double hdop = (d == 4 && rng.nextInt(5) == 0) ? 1.5 + rng.nextDouble() * 5.0 : 1.0;
            int sats = (d == 4 && rng.nextInt(5) == 0) ? 2 + rng.nextInt(8) : 14;
            double vSpeed = (d == 3 && rng.nextInt(20) == 0) ? -6.5 : 0.0;
            double alt = (d == 3 && rng.nextInt(20) == 0) ? 3.5 : 50.0;
            String mode = modes[d == 4 ? rng.nextInt(modes.length) : 0];
            ZonedDateTime ts = BASE_TIME.plusSeconds(sampleSec[d]).atZone(ZoneOffset.UTC);

            TelemetryStreamVm vm = new TelemetryStreamVm(
                    "drone-" + d, "flight-" + d, 10.77, 106.70, alt, alt, 90.0,
                    soc[d], ts, sig, hdop, sats, vSpeed, mode, 60.0, "airborne");
            debouncedUc.processTelemetry(vm);
            referenceUc.processTelemetry(vm);
        }

        assertThat(debouncedEvents).isNotEmpty();
        assertThat(debouncedEvents).isEqualTo(referenceEvents);
        assertThat(redisSets.get()).isLessThan(totalPackets / 2);

        MutableBatteryRing ring = new MutableBatteryRing();
        BatteryWindowSnapshot win = BatteryWindowSnapshot.empty();
        for (int i = 0; i < 2_000; i++) {
            long sec = BASE_TIME.getEpochSecond() + i / 2 + (rng.nextInt(10) == 0 ? -3 : 0);
            double batt = Math.max(1.0, 90.0 - (i % 200) * 0.12 + (rng.nextDouble() - 0.5) * 0.3);
            TelemetrySample s = new TelemetrySample(
                    "d-ring", "f-ring", 10.77, 106.70, 50.0, 50.0, batt, 85.0, 1.0, 14, 0.0,
                    "AUTONOMOUS", Instant.ofEpochSecond(sec));
            BatteryDischargeEvaluationResult refRes = detector.evaluateBatteryDischarge(s, i % 17 == 0, win);
            win = refRes.updatedWindow();
            TelemetryAnomalyCandidate inPlaceRes = detector.evaluateBatteryDischargeInPlace(s, i % 17 == 0, ring);
            assertThat(inPlaceRes).as("in-place anomaly mismatch at step %d", i).isEqualTo(refRes.anomaly());
            assertThat(Arrays.equals(ring.epochSec(), win.epochSec())).isTrue();
            assertThat(Arrays.equals(ring.soc(), win.soc())).isTrue();
            assertThat(ring.latestEpochSec()).isEqualTo(win.latestEpochSec());
        }
    }

    private static String formatIncident(EmergencyIncidentPostVm vm) {
        return vm.droneId() + "|" + vm.emergencyType() + "|" + vm.severity() + "|" + vm.message() + "|" + vm.detectionData();
    }
}
