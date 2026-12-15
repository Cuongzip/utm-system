package com.utm.simulation.simulation.domain.engine;

import com.utm.simulation.simulation.domain.model.EmergencyScenarioType;
import com.utm.simulation.simulation.domain.model.PendingEvent;
import com.utm.simulation.simulation.domain.model.SimulationSessionRuntime;
import com.utm.simulation.simulation.domain.model.SimulationStatus;
import com.utm.simulation.simulation.domain.model.SimulationWaypoint;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

@DisplayName("Pure Domain Unit Tests: EmergencyScenarioInjector")
class EmergencyScenarioInjectorTest {

    private EmergencyScenarioInjector injector;
    private SimulationSessionRuntime runtime;

    @BeforeEach
    void setUp() {
        injector = new EmergencyScenarioInjector();
        runtime = new SimulationSessionRuntime(
                "sim-scen-1", "drone-1", "flight-1", SimulationStatus.RUNNING,
                15.0, 1.0, 90.0, null,
                List.of(
                        new SimulationWaypoint(10.7700, 106.7000, 50.0),
                        new SimulationWaypoint(10.7800, 106.7000, 50.0)),
                null, "hub-dep", "hub-arr", 50.0, "land_immediately", 1.0, 0L);
    }

    @Test
    @DisplayName("activateScenarioFlags for c2_lost halts drone speed and clears active maneuver flags")
    void activateScenarioFlags_c2Lost_haltsAndResetsManeuvers() {
        runtime.takeoffClimbActive = true;
        runtime.rtlActive = true;
        runtime.holdingByCommand = true;

        injector.activateScenarioFlags(runtime, "c2_lost", Map.of("durationSeconds", 30), 30L);

        assertThat(runtime.activeScenario).isEqualTo("c2_lost");
        assertThat(runtime.speed).isEqualTo(0.0);
        assertThat(runtime.scenarioRemainingSimSeconds).isEqualTo(30.0);
        assertThat(runtime.takeoffClimbActive).isFalse();
        assertThat(runtime.rtlActive).isFalse();
        assertThat(runtime.holdingByCommand).isFalse();
    }

    @Test
    @DisplayName("clearScenarioFlags clears active scenario, resets drift, and restores cruise speed")
    void clearScenarioFlags_restoresCruiseSpeedAndResetsDrift() {
        injector.activateScenarioFlags(runtime, "c2_lost", Map.of(), 20L);
        runtime.ouDriftN = 12.0;
        runtime.ouDriftE = -8.0;

        injector.clearScenarioFlags(runtime);

        assertThat(runtime.activeScenario).isNull();
        assertThat(runtime.scenarioRemainingSimSeconds).isEqualTo(-1.0);
        assertThat(runtime.ouDriftN).isEqualTo(0.0);
        assertThat(runtime.ouDriftE).isEqualTo(0.0);
        assertThat(runtime.speed).isEqualTo(15.0);
    }

    @Test
    @DisplayName("tickScenarioExpiration auto-clears scenario once simulated duration elapses")
    void tickScenarioExpiration_countsDownSimTimeAndClears() {
        injector.activateScenarioFlags(runtime, "gps_failure", Map.of("durationSeconds", 10), 10L);

        assertThat(injector.tickScenarioExpiration(runtime, 4.0)).isNull();
        assertThat(runtime.activeScenario).isEqualTo("gps_failure");
        assertThat(runtime.scenarioRemainingSimSeconds).isCloseTo(6.0, within(0.01));

        PendingEvent cleared = injector.tickScenarioExpiration(runtime, 6.0);
        assertThat(cleared).isNotNull();
        assertThat(cleared.eventType()).isEqualTo("SCENARIO_CLEARED");
        assertThat(cleared.scenario()).isEqualTo("gps_failure");
        assertThat(runtime.activeScenario).isNull();
    }

    @Test
    @DisplayName("evaluatePendingTrigger fires conditional battery trigger and activates scenario")
    void evaluatePendingTrigger_batteryThresholdReached_firesAndActivates() {
        runtime.pendingScenario = "battery_drain";
        runtime.pendingScenarioConfig = Map.of("dischargeRatePerSecond", 4.0);
        runtime.pendingTrigger = Map.of("type", "battery", "value", 80);

        assertThat(injector.evaluatePendingTrigger(runtime)).isNull();

        runtime.currentBattery = 79.0;
        PendingEvent triggered = injector.evaluatePendingTrigger(runtime);
        assertThat(triggered).isNotNull();
        assertThat(triggered.eventType()).isEqualTo("SCENARIO_TRIGGERED");
        assertThat(triggered.scenario()).isEqualTo("battery_drain");
        assertThat(runtime.activeScenario).isEqualTo("battery_drain");
        assertThat(runtime.pendingScenario).isNull();
    }

    @Test
    @DisplayName("applyBatteryDrainScenario drains at configured rate and respects targetRemainingPercent floor")
    void applyBatteryDrainScenario_clampsAtTargetFloor() {
        Map<String, Object> config = Map.of("dischargeRatePerSecond", 10.0, "targetRemainingPercent", 15.0);

        double afterOneSec = injector.applyBatteryDrainScenario(22.0, config, 1.0);
        assertThat(afterOneSec).isCloseTo(15.0, within(0.01));
    }

    @Test
    @DisplayName("resolveOnboardFailsafeAction prefers explicit config override over flight lostC2LinkProcedure")
    void resolveOnboardFailsafeAction_respectsOverrideAndProcedureFallback() {
        assertThat(injector.resolveOnboardFailsafeAction(runtime)).isEqualTo("LAND");

        runtime.scenarioConfig = Map.of("failsafeAction", "hover");
        assertThat(injector.resolveOnboardFailsafeAction(runtime)).isEqualTo("HOVER");
    }

    @Test
    @DisplayName("computeScenarioPositionDriftDegrees clamps GPS drift within configured radius and applies geofence offset")
    void computeScenarioPositionDriftDegrees_gpsAndGeofence_produceBoundedOffsets() {
        injector.activateScenarioFlags(runtime, "gps_failure", Map.of("driftDistanceMeters", 30.0), null);
        for (int i = 0; i < 20; i++) {
            injector.computeScenarioPositionDriftDegrees(runtime, 1.0, runtime.getInvCosLat(), ThreadLocalRandom.current());
            assertThat(Math.hypot(runtime.ouDriftN, runtime.ouDriftE)).isLessThanOrEqualTo(30.0001);
        }

        injector.activateScenarioFlags(runtime, "geofence_breach", Map.of("deviationMeters", 80.0), null);
        double[] breachDrift = injector.computeScenarioPositionDriftDegrees(
                runtime, 1.0, runtime.getInvCosLat(), ThreadLocalRandom.current());
        assertThat(Math.hypot(breachDrift[0], breachDrift[1])).isGreaterThan(0.0);
    }

    @Test
    @DisplayName("getScenarioParams returns non-empty parameter definitions for every EmergencyScenarioType")
    void getScenarioParams_coversAllEnumValues() {
        for (EmergencyScenarioType type : EmergencyScenarioType.values()) {
            assertThat(injector.getScenarioParams(type)).isNotEmpty();
        }
    }
}
