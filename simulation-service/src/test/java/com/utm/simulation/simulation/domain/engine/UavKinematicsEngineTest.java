package com.utm.simulation.simulation.domain.engine;

import com.utm.simulation.simulation.domain.model.RuntimeSnapshot;
import com.utm.simulation.simulation.domain.model.SimulationSessionRuntime;
import com.utm.simulation.simulation.domain.model.SimulationStatus;
import com.utm.simulation.simulation.domain.model.SimulationWaypoint;
import com.utm.simulation.simulation.domain.model.TelemetryFrame;
import com.utm.starter.math.EnergyMath;
import com.utm.starter.math.GeoMath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

@DisplayName("Pure Domain Unit Tests: UavKinematicsEngine")
class UavKinematicsEngineTest {

    private UavKinematicsEngine engine;
    private EmergencyScenarioInjector scenarioInjector;

    @BeforeEach
    void setUp() {
        engine = new UavKinematicsEngine();
        scenarioInjector = new EmergencyScenarioInjector();
    }

    @Test
    @DisplayName("calculateTotalDistance matches GeoMath haversine sum across waypoints")
    void calculateTotalDistance_multiLegRoute_matchesGeoMathSum() {
        List<SimulationWaypoint> waypoints = List.of(
                new SimulationWaypoint(10.7700, 106.7000, 50.0),
                new SimulationWaypoint(10.7750, 106.7000, 50.0),
                new SimulationWaypoint(10.7750, 106.7060, 50.0));

        double expected = GeoMath.haversineMeters(10.7700, 106.7000, 10.7750, 106.7000)
                + GeoMath.haversineMeters(10.7750, 106.7000, 10.7750, 106.7060);

        assertThat(engine.calculateTotalDistance(waypoints)).isCloseTo(expected, within(0.01));
    }

    @Test
    @DisplayName("ensureGroundTakeoffWaypoints builds 20m pad clearance plus slant TOC when leg >= 80m")
    void ensureGroundTakeoffWaypoints_longFirstLeg_createsTwoPhaseClimb() {
        List<SimulationWaypoint> raw = List.of(
                new SimulationWaypoint(10.7700, 106.7000, 0.0),
                new SimulationWaypoint(10.7800, 106.7000, 80.0));

        List<SimulationWaypoint> normalized = engine.ensureGroundTakeoffWaypoints(raw, 10.7700, 106.7000, 80.0);

        assertThat(normalized).hasSize(4);
        assertThat(normalized.get(0).alt()).isEqualTo(0.0);
        assertThat(normalized.get(1).alt()).isEqualTo(UavKinematicsEngine.TAKEOFF_SAFE_CLEARANCE_M);
        assertThat(normalized.get(2).alt()).isEqualTo(80.0);
        assertThat(normalized.get(2).lat()).isGreaterThan(10.7700).isLessThan(10.7800);
        assertThat(normalized.get(3).lat()).isEqualTo(10.7800);
    }

    @Test
    @DisplayName("rebuildSegments caps vertical climb and descent speeds to controlled physics limits")
    void rebuildSegments_verticalAndSteepSegments_capsVerticalRates() {
        List<SimulationWaypoint> waypoints = List.of(
                new SimulationWaypoint(10.7700, 106.7000, 0.0),
                new SimulationWaypoint(10.7700, 106.7000, 40.0, 20.0),
                new SimulationWaypoint(10.7700, 106.7000, 0.0, 20.0));
        SimulationSessionRuntime runtime = createRuntime(waypoints, 15.0);

        assertThat(runtime.cachedSegments).hasSize(2);
        assertThat(runtime.cachedSegments[0].isVerticalOnly()).isTrue();
        assertThat(runtime.cachedSegments[0].vertSpeedMps())
                .isCloseTo(UavKinematicsEngine.MAX_CONTROLLED_CLIMB_MPS, within(0.01));
        assertThat(runtime.cachedSegments[1].isVerticalOnly()).isTrue();
        assertThat(runtime.cachedSegments[1].vertSpeedMps())
                .isCloseTo(-UavKinematicsEngine.MAX_CONTROLLED_DESCENT_MPS, within(0.01));
    }

    @Test
    @DisplayName("advance respects time-budget speed cap transition from cruise into vertical descent")
    void advance_cruiseToVerticalDescent_clampsDescentDistanceToSegmentCap() {
        List<SimulationWaypoint> waypoints = List.of(
                new SimulationWaypoint(10.7700, 106.7000, 60.0),
                new SimulationWaypoint(10.770135, 106.7000, 60.0),
                new SimulationWaypoint(10.770135, 106.7000, 0.0));
        SimulationSessionRuntime runtime = createRuntime(waypoints, 15.0);

        engine.advance(runtime, 2.0);

        assertThat(runtime.currentSegment).isEqualTo(1);
        assertThat(runtime.currentAlt).isBetween(55.5, 58.0);
    }

    @Test
    @DisplayName("advance enforces yaw-rate limit during sharp heading reversal")
    void advance_sharpTurn_limitsYawRatePerSecond() {
        List<SimulationWaypoint> waypoints = List.of(
                new SimulationWaypoint(10.7700, 106.7000, 50.0),
                new SimulationWaypoint(10.7800, 106.7000, 50.0));
        SimulationSessionRuntime runtime = createRuntime(waypoints, 15.0);
        runtime.currentHeading = 180.0;

        engine.advance(runtime, 1.0);

        assertThat(Math.abs(Math.toDegrees(runtime.lastYawRateRadPerSec)))
                .isLessThanOrEqualTo(UavKinematicsEngine.MAX_YAW_RATE_DEG_PER_SEC + 0.01);
        assertThat(runtime.currentHeading).isCloseTo(135.0, within(0.5));
    }

    @Test
    @DisplayName("consumeNominalBattery matches EnergyMath remainingBatteryPct exact calculation")
    void consumeNominalBattery_matchesEnergyMathFormula() {
        double powerW = 368.0;
        double dtSec = 10.0;

        double result = engine.consumeNominalBattery(85.0, powerW, dtSec);
        double expected = EnergyMath.remainingBatteryPct(
                85.0, powerW * (dtSec / 3600.0), UavKinematicsEngine.BATTERY_CAPACITY_WH, 100.0);

        assertThat(result).isCloseTo(expected, within(1e-9));
        assertThat(result).isLessThan(85.0);
    }

    @Test
    @DisplayName("applyMotorFailureGlide decelerates horizontally with drag and descends until touchdown")
    void applyMotorFailureGlide_descendsAndReportsGroundImpact() {
        List<SimulationWaypoint> waypoints = List.of(
                new SimulationWaypoint(10.7700, 106.7000, 20.0),
                new SimulationWaypoint(10.7800, 106.7000, 20.0));
        SimulationSessionRuntime runtime = createRuntime(waypoints, 15.0);
        runtime.activeScenario = "motor_failure";

        boolean groundedFirst = engine.applyMotorFailureGlide(runtime, 1.0, 8.0);
        assertThat(groundedFirst).isFalse();
        assertThat(runtime.currentAlt).isCloseTo(12.0, within(0.01));
        assertThat(runtime.speed).isLessThan(15.0).isGreaterThanOrEqualTo(3.0);
        assertThat(runtime.currentLat).isGreaterThan(10.7700);

        boolean groundedSecond = engine.applyMotorFailureGlide(runtime, 2.0, 8.0);
        assertThat(groundedSecond).isTrue();
        assertThat(runtime.currentAlt).isEqualTo(0.0);
    }

    @Test
    @DisplayName("synthesizeTelemetryFrame emits degraded GPS accuracy under gps_failure and nominal under normal flight")
    void synthesizeTelemetryFrame_gpsFailureVsNominal_setsExpectedAccuracyAndSats() {
        List<SimulationWaypoint> waypoints = List.of(
                new SimulationWaypoint(10.7700, 106.7000, 50.0),
                new SimulationWaypoint(10.7800, 106.7000, 50.0));
        SimulationSessionRuntime runtime = createRuntime(waypoints, 15.0);

        TelemetryFrame nominal = engine.synthesizeTelemetryFrame(
                runtime, 15.0, 0.0, 368.0, 1.0, false, "AUTONOMOUS", scenarioInjector);
        assertThat(nominal.gpsSatellites()).isEqualTo(14);
        assertThat(nominal.gpsHdop()).isEqualTo(0.9);
        assertThat(nominal.horizontalAccuracy()).isEqualTo("HA3m");
        assertThat(nominal.verticalAccuracy()).isEqualTo("VA3m");
        assertThat(nominal.operationalStatus()).isEqualTo("airborne");

        scenarioInjector.activateScenarioFlags(runtime, "gps_failure", Map.of("driftDistanceMeters", 40.0), null);
        TelemetryFrame degraded = engine.synthesizeTelemetryFrame(
                runtime, 15.0, 0.0, 368.0, 1.0, false, "CONTINGENCY", scenarioInjector);
        assertThat(degraded.gpsSatellites()).isEqualTo(3);
        assertThat(degraded.gpsHdop()).isEqualTo(6.5);
        assertThat(degraded.horizontalAccuracy()).isEqualTo("HA30m");
        assertThat(degraded.verticalAccuracy()).isEqualTo("VA25m");
    }

    @Test
    @DisplayName("computeFlightPhase maps completed, emergency, takeoff, landing, hover, climb, descent, and cruise")
    void computeFlightPhase_allStates_returnsExpectedPhase() {
        assertThat(UavKinematicsEngine.computeFlightPhase(snapshot(SimulationStatus.COMPLETED, null, false, false, false, false, 0.0, 0.0)))
                .isEqualTo("LANDED");
        assertThat(UavKinematicsEngine.computeFlightPhase(snapshot(SimulationStatus.RUNNING, "gps_failure", false, false, false, false, 15.0, 0.0)))
                .isEqualTo("EMERGENCY");
        assertThat(UavKinematicsEngine.computeFlightPhase(snapshot(SimulationStatus.RUNNING, null, true, false, false, false, 4.0, 4.0)))
                .isEqualTo("TAKEOFF");
        assertThat(UavKinematicsEngine.computeFlightPhase(snapshot(SimulationStatus.RUNNING, null, false, true, false, false, 0.0, -3.5)))
                .isEqualTo("LANDING");
        assertThat(UavKinematicsEngine.computeFlightPhase(snapshot(SimulationStatus.RUNNING, null, false, false, true, false, 0.0, 0.0)))
                .isEqualTo("HOVER");
        assertThat(UavKinematicsEngine.computeFlightPhase(snapshot(SimulationStatus.RUNNING, null, false, false, false, false, 15.0, 2.0)))
                .isEqualTo("CLIMB");
        assertThat(UavKinematicsEngine.computeFlightPhase(snapshot(SimulationStatus.RUNNING, null, false, false, false, false, 15.0, -2.0)))
                .isEqualTo("DESCENT");
        assertThat(UavKinematicsEngine.computeFlightPhase(snapshot(SimulationStatus.RUNNING, null, false, false, false, false, 15.0, 0.0)))
                .isEqualTo("CRUISE");
    }

    private SimulationSessionRuntime createRuntime(List<SimulationWaypoint> waypoints, double speed) {
        return new SimulationSessionRuntime(
                "sim-kin-1", "drone-1", "flight-1", SimulationStatus.RUNNING,
                speed, 1.0, 100.0, null, waypoints, null,
                "hub-dep", "hub-arr", 50.0, null, 1.0, 0L);
    }

    private RuntimeSnapshot snapshot(
            SimulationStatus status, String scenario, boolean takeoff, boolean forcedDescent,
            boolean holding, boolean terminalDescent, double speed, double vertSpeed) {
        return new RuntimeSnapshot(
                "sim-1", "drone-1", status, speed, 1.0,
                10.77, 106.70, 50.0, 0.0, 90.0, 90.0, 50.0, 500.0, 0,
                scenario, false, takeoff, forcedDescent, holding, terminalDescent, vertSpeed);
    }
}
