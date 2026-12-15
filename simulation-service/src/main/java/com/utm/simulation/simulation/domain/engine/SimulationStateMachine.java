package com.utm.simulation.simulation.domain.engine;

import com.utm.simulation.simulation.domain.model.SimulationStatus;

import java.util.Locale;
import java.util.Set;

public final class SimulationStateMachine {

    private static final Set<String> NON_SIMULATABLE_FLIGHT_STATUSES = Set.of(
            "planned", "scheduled", "completed", "cancelled", "rejected", "emergency_landing");

    public record TransitionDecision(boolean allowed, String reason) {
        public static TransitionDecision allow() {
            return new TransitionDecision(true, null);
        }

        public static TransitionDecision deny(String reason) {
            return new TransitionDecision(false, reason);
        }
    }

    public boolean isNonSimulatableFlightStatus(String flightStatus) {
        if (flightStatus == null) {
            return false;
        }
        return NON_SIMULATABLE_FLIGHT_STATUSES.contains(flightStatus.trim().toLowerCase(Locale.ROOT));
    }

    public boolean isActiveStatus(SimulationStatus status) {
        return status == SimulationStatus.RUNNING || status == SimulationStatus.PAUSED;
    }

    public boolean isTerminalStatus(SimulationStatus status) {
        return status == SimulationStatus.COMPLETED || status == SimulationStatus.STOPPED;
    }

    public TransitionDecision canPause(SimulationStatus current) {
        if (current == SimulationStatus.PAUSED) {
            return TransitionDecision.deny("Simulation session is already paused");
        }
        if (current != SimulationStatus.RUNNING) {
            String value = current != null ? current.getValue() : "unknown";
            return TransitionDecision.deny(
                    "Cannot pause a " + value + " simulation session. Only running sessions can be paused.");
        }
        return TransitionDecision.allow();
    }

    public TransitionDecision canResume(SimulationStatus current, boolean hasRuntime, String sessionId) {
        if (current == SimulationStatus.RUNNING) {
            return TransitionDecision.deny("Simulation session is already running");
        }
        if (current != SimulationStatus.PAUSED) {
            String value = current != null ? current.getValue() : "unknown";
            return TransitionDecision.deny(
                    "Cannot resume a " + value + " simulation session. Only paused sessions can be resumed.");
        }
        if (!hasRuntime) {
            return TransitionDecision.deny("No active in-memory runtime found for simulation session: " + sessionId);
        }
        return TransitionDecision.allow();
    }

    public TransitionDecision canUpdateTimeScale(SimulationStatus current) {
        if (!isActiveStatus(current)) {
            String value = current != null ? current.getValue() : "unknown";
            return TransitionDecision.deny("Cannot update time scale on a " + value + " simulation session");
        }
        return TransitionDecision.allow();
    }

    public TransitionDecision canInjectScenario(SimulationStatus current) {
        if (!isActiveStatus(current)) {
            String value = current != null ? current.getValue() : "unknown";
            return TransitionDecision.deny("Cannot inject scenario into a " + value + " simulation session");
        }
        return TransitionDecision.allow();
    }

    public TransitionDecision canStop(SimulationStatus current) {
        if (current == SimulationStatus.STOPPED) {
            return TransitionDecision.deny("Simulation session is already stopped");
        }
        if (current == SimulationStatus.COMPLETED) {
            return TransitionDecision.deny("Cannot stop an already completed simulation session");
        }
        return TransitionDecision.allow();
    }

    public boolean isCommandAllowedDuringC2Lost(String commandType, Integer priority) {
        if (priority == null || priority != 0 || commandType == null) {
            return false;
        }
        return "RTL".equals(commandType)
                || "LAND".equals(commandType)
                || "EMERGENCY_STOP".equals(commandType);
    }

    public boolean isFlightStatusBootstrapEligible(String flightStatus, String commandType) {
        if (flightStatus == null) {
            return false;
        }
        String normalized = flightStatus.trim().toLowerCase(Locale.ROOT);
        if ("TAKEOFF".equals(commandType)) {
            return "authorized".equals(normalized) || "active".equals(normalized);
        }
        return "active".equals(normalized) || "diverted".equals(normalized);
    }

    public SimulationStatus targetStatusForTermination(boolean isFlightCompleted) {
        return isFlightCompleted ? SimulationStatus.COMPLETED : SimulationStatus.STOPPED;
    }
}
