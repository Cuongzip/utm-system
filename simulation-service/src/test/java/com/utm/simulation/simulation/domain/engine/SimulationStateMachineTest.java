package com.utm.simulation.simulation.domain.engine;

import com.utm.simulation.simulation.domain.model.SimulationStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Pure Domain Unit Tests: SimulationStateMachine")
class SimulationStateMachineTest {

    private SimulationStateMachine stateMachine;

    @BeforeEach
    void setUp() {
        stateMachine = new SimulationStateMachine();
    }

    @Test
    @DisplayName("isNonSimulatableFlightStatus blocks terminal and draft statuses while allowing authorized and active")
    void isNonSimulatableFlightStatus_distinguishesAllowedVsBlockedStatuses() {
        assertThat(stateMachine.isNonSimulatableFlightStatus("planned")).isTrue();
        assertThat(stateMachine.isNonSimulatableFlightStatus("SCHEDULED")).isTrue();
        assertThat(stateMachine.isNonSimulatableFlightStatus("completed")).isTrue();
        assertThat(stateMachine.isNonSimulatableFlightStatus("cancelled")).isTrue();
        assertThat(stateMachine.isNonSimulatableFlightStatus("rejected")).isTrue();
        assertThat(stateMachine.isNonSimulatableFlightStatus("emergency_landing")).isTrue();

        assertThat(stateMachine.isNonSimulatableFlightStatus("authorized")).isFalse();
        assertThat(stateMachine.isNonSimulatableFlightStatus("active")).isFalse();
        assertThat(stateMachine.isNonSimulatableFlightStatus("diverted")).isFalse();
        assertThat(stateMachine.isNonSimulatableFlightStatus(null)).isFalse();
    }

    @Test
    @DisplayName("canPause allows only RUNNING sessions and rejects PAUSED, STOPPED, COMPLETED")
    void canPause_enforcesRunningGuard() {
        assertThat(stateMachine.canPause(SimulationStatus.RUNNING).allowed()).isTrue();
        assertThat(stateMachine.canPause(SimulationStatus.PAUSED).allowed()).isFalse();
        assertThat(stateMachine.canPause(SimulationStatus.PAUSED).reason()).contains("already paused");
        assertThat(stateMachine.canPause(SimulationStatus.STOPPED).allowed()).isFalse();
        assertThat(stateMachine.canPause(SimulationStatus.COMPLETED).allowed()).isFalse();
    }

    @Test
    @DisplayName("canResume requires PAUSED status and an active in-memory runtime")
    void canResume_enforcesPausedAndRuntimeGuard() {
        assertThat(stateMachine.canResume(SimulationStatus.PAUSED, true, "sim-1").allowed()).isTrue();
        assertThat(stateMachine.canResume(SimulationStatus.PAUSED, false, "sim-1").allowed()).isFalse();
        assertThat(stateMachine.canResume(SimulationStatus.PAUSED, false, "sim-1").reason())
                .contains("No active in-memory runtime");
        assertThat(stateMachine.canResume(SimulationStatus.RUNNING, true, "sim-1").allowed()).isFalse();
        assertThat(stateMachine.canResume(SimulationStatus.STOPPED, true, "sim-1").allowed()).isFalse();
    }

    @Test
    @DisplayName("canUpdateTimeScale and canInjectScenario allow RUNNING and PAUSED only")
    void activeGuards_allowRunningAndPausedOnly() {
        assertThat(stateMachine.canUpdateTimeScale(SimulationStatus.RUNNING).allowed()).isTrue();
        assertThat(stateMachine.canUpdateTimeScale(SimulationStatus.PAUSED).allowed()).isTrue();
        assertThat(stateMachine.canUpdateTimeScale(SimulationStatus.STOPPED).allowed()).isFalse();
        assertThat(stateMachine.canUpdateTimeScale(SimulationStatus.COMPLETED).allowed()).isFalse();

        assertThat(stateMachine.canInjectScenario(SimulationStatus.RUNNING).allowed()).isTrue();
        assertThat(stateMachine.canInjectScenario(SimulationStatus.PAUSED).allowed()).isTrue();
        assertThat(stateMachine.canInjectScenario(SimulationStatus.STOPPED).allowed()).isFalse();
        assertThat(stateMachine.canInjectScenario(SimulationStatus.COMPLETED).allowed()).isFalse();
    }

    @Test
    @DisplayName("canStop rejects already STOPPED or COMPLETED sessions")
    void canStop_rejectsTerminalStates() {
        assertThat(stateMachine.canStop(SimulationStatus.RUNNING).allowed()).isTrue();
        assertThat(stateMachine.canStop(SimulationStatus.PAUSED).allowed()).isTrue();
        assertThat(stateMachine.canStop(SimulationStatus.STOPPED).allowed()).isFalse();
        assertThat(stateMachine.canStop(SimulationStatus.COMPLETED).allowed()).isFalse();
    }

    @Test
    @DisplayName("isCommandAllowedDuringC2Lost allows only priority-0 RTL, LAND, and EMERGENCY_STOP")
    void isCommandAllowedDuringC2Lost_enforcesPriorityZeroSafetyBackupOnly() {
        assertThat(stateMachine.isCommandAllowedDuringC2Lost("RTL", 0)).isTrue();
        assertThat(stateMachine.isCommandAllowedDuringC2Lost("LAND", 0)).isTrue();
        assertThat(stateMachine.isCommandAllowedDuringC2Lost("EMERGENCY_STOP", 0)).isTrue();

        assertThat(stateMachine.isCommandAllowedDuringC2Lost("RTL", 1)).isFalse();
        assertThat(stateMachine.isCommandAllowedDuringC2Lost("GOTO", 0)).isFalse();
        assertThat(stateMachine.isCommandAllowedDuringC2Lost("HOVER", 2)).isFalse();
        assertThat(stateMachine.isCommandAllowedDuringC2Lost("LAND", null)).isFalse();
    }

    @Test
    @DisplayName("isFlightStatusBootstrapEligible allows authorized only for TAKEOFF and active/diverted for maneuvers")
    void isFlightStatusBootstrapEligible_enforcesCommandSpecificEligibility() {
        assertThat(stateMachine.isFlightStatusBootstrapEligible("authorized", "TAKEOFF")).isTrue();
        assertThat(stateMachine.isFlightStatusBootstrapEligible("active", "TAKEOFF")).isTrue();
        assertThat(stateMachine.isFlightStatusBootstrapEligible("diverted", "TAKEOFF")).isFalse();

        assertThat(stateMachine.isFlightStatusBootstrapEligible("active", "GOTO")).isTrue();
        assertThat(stateMachine.isFlightStatusBootstrapEligible("diverted", "RTL")).isTrue();
        assertThat(stateMachine.isFlightStatusBootstrapEligible("authorized", "GOTO")).isFalse();
        assertThat(stateMachine.isFlightStatusBootstrapEligible("completed", "RTL")).isFalse();
    }

    @Test
    @DisplayName("targetStatusForTermination maps flight completion to COMPLETED and cancellations to STOPPED")
    void targetStatusForTermination_mapsCorrectly() {
        assertThat(stateMachine.targetStatusForTermination(true)).isEqualTo(SimulationStatus.COMPLETED);
        assertThat(stateMachine.targetStatusForTermination(false)).isEqualTo(SimulationStatus.STOPPED);
    }
}
