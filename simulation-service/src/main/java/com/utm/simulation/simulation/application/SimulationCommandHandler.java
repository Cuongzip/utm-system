package com.utm.simulation.simulation.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.utm.contracts.kafka.event.DroneCommandEvent;
import com.utm.simulation.simulation.domain.engine.SimulationStateMachine;
import com.utm.simulation.simulation.domain.model.RuntimeSnapshot;
import com.utm.simulation.simulation.domain.model.SimulationSessionRuntime;
import com.utm.simulation.simulation.infrastructure.kafka.SimulationCommandAckPublisher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;

@Service
@Slf4j
public class SimulationCommandHandler {

    private final SimulationRuntimeRegistry runtimeRegistry;
    private final SimulationBootstrapUseCase bootstrapUseCase;
    private final SimulationTickCoordinator tickCoordinator;
    private final SimulationStatePersistenceService persistenceService;
    private final SimulationCommandParser commandParser;
    private final SimulationManeuverExecutor maneuverExecutor;
    private final SimulationCommandAckPublisher commandAckPublisher;
    private final SimulationStateMachine stateMachine;

    public SimulationCommandHandler(
            SimulationRuntimeRegistry runtimeRegistry,
            SimulationBootstrapUseCase bootstrapUseCase,
            SimulationTickCoordinator tickCoordinator,
            SimulationStatePersistenceService persistenceService,
            SimulationCommandParser commandParser,
            SimulationManeuverExecutor maneuverExecutor,
            SimulationCommandAckPublisher commandAckPublisher,
            SimulationStateMachine stateMachine) {
        this.runtimeRegistry = runtimeRegistry;
        this.bootstrapUseCase = bootstrapUseCase;
        this.tickCoordinator = tickCoordinator;
        this.persistenceService = persistenceService;
        this.commandParser = commandParser;
        this.maneuverExecutor = maneuverExecutor;
        this.commandAckPublisher = commandAckPublisher;
        this.stateMachine = stateMachine;
    }

    public void handleDroneCommand(DroneCommandEvent commandEvent) {
        if (commandEvent == null || commandEvent.commandType() == null || commandEvent.commandType().isBlank()) {
            return;
        }
        String cmdType = commandEvent.commandType().trim().toUpperCase(Locale.ROOT);
        SimulationSessionRuntime runtime = runtimeRegistry.findActive(commandEvent.flightId(), commandEvent.droneId());
        if (runtime == null) {
            var attempt = bootstrapUseCase.bootstrapRuntimeForCommand(
                    commandEvent, cmdType, tickCoordinator::dispatchSimulationTick);
            if (attempt.skippedForExternalHardware()) {
                return;
            }
            runtime = attempt.runtime();
        }
        if (runtime == null) {
            log.debug("No simulatable flight runtime available for command {} (drone={}, flight={})",
                    cmdType, commandEvent.droneId(), commandEvent.flightId());
            publishAck(commandEvent.commandId(), commandEvent.droneId(), commandEvent.flightId(),
                    cmdType, "FAILED", "No active or authorized flight available for C2 simulation");
            return;
        }

        JsonNode params = commandParser.parseCommandParameters(commandEvent.parameters());
        RuntimeSnapshot snapshot = null;
        List<String> preemptedCmdIds = List.of();
        String preemptedCmdType = null;
        SimulationManeuverExecutor.ManeuverOutcome outcome;

        runtime.lock.lock();
        try {
            if (!stateMachine.isActiveStatus(runtime.status)) {
                publishAck(commandEvent.commandId(), runtime.droneId, runtime.flightId,
                        cmdType, "FAILED", "Simulation session has already terminated");
                return;
            }
            if ("c2_lost".equalsIgnoreCase(runtime.activeScenario)
                    && !stateMachine.isCommandAllowedDuringC2Lost(cmdType, commandEvent.priority())) {
                publishAck(commandEvent.commandId(), runtime.droneId, runtime.flightId, cmdType, "FAILED",
                        "Primary C2 uplink severed during c2_lost; routine C2 command cannot be delivered");
                return;
            }
            boolean isInstantConfigCmd = "CONFIGURE".equals(cmdType) || "SET_HOME".equals(cmdType);
            boolean sameOngoingManeuver = cmdType.equals(runtime.activeCommandType)
                    && ("RTL".equals(cmdType) || "LAND".equals(cmdType) || "TAKEOFF".equals(cmdType))
                    && commandParser.extractDouble(params, "latitude", "lat") == null;
            if (!isInstantConfigCmd && !sameOngoingManeuver && !runtime.activeCommandIds.isEmpty()) {
                preemptedCmdIds = runtime.drainActiveCommandIdsExcept(commandEvent.commandId());
                preemptedCmdType = runtime.activeCommandType;
            }

            if (sameOngoingManeuver && "RTL".equals(cmdType) && runtime.rtlActive) {
                runtime.registerActiveCommand(commandEvent.commandId(), cmdType);
                outcome = SimulationManeuverExecutor.ManeuverOutcome.executing(
                        "Joined ongoing 3D return-to-home trajectory to departure hub");
            } else {
                outcome = maneuverExecutor.applyCommand(runtime, commandEvent.commandId(), cmdType, params);
                if (outcome.rejected()) {
                    publishAck(commandEvent.commandId(), runtime.droneId, runtime.flightId,
                            cmdType, "FAILED", outcome.failureReason());
                    return;
                }
                if (outcome.nonManeuver()) {
                    log.debug("Simulation acknowledging non-maneuver C2 command type: {}", cmdType);
                    publishAck(commandEvent.commandId(), runtime.droneId, runtime.flightId,
                            cmdType, "ACKNOWLEDGED", "Configuration command acknowledged by simulator");
                    publishAck(commandEvent.commandId(), runtime.droneId, runtime.flightId,
                            cmdType, "COMPLETED", "Configuration command applied");
                    return;
                }
            }
            snapshot = runtime.snapshot();
        } finally {
            runtime.lock.unlock();
        }

        for (String preemptedId : preemptedCmdIds) {
            publishAck(preemptedId, runtime.droneId, runtime.flightId,
                    preemptedCmdType, "CANCELLED", "Preempted by operator command " + cmdType);
        }
        publishAck(commandEvent.commandId(), runtime.droneId, runtime.flightId,
                cmdType, "ACKNOWLEDGED", "C2 command accepted by onboard flight controller");
        publishAck(commandEvent.commandId(), runtime.droneId, runtime.flightId,
                cmdType, outcome.instantCompleted() ? "COMPLETED" : "EXECUTING", outcome.eventMessage());

        if (snapshot != null) {
            persistenceService.persistRuntimeState(snapshot);
            persistenceService.recordEvent(runtime.sessionId, "COMMAND_EXECUTED", cmdType, outcome.eventMessage(),
                    ("EMERGENCY_STOP".equals(cmdType) || "LAND".equals(cmdType)) ? "HIGH" : "MEDIUM",
                    commandParser.parseCommandParametersAsMap(commandEvent.parameters()));
            log.info("Simulation session '{}' reacted to C2 command {}: {}",
                    runtime.sessionId, cmdType, outcome.eventMessage());
        }
    }

    private void publishAck(
            String commandId, String droneId, String flightId,
            String commandType, String status, String message) {
        if (commandAckPublisher != null && commandId != null && !commandId.isBlank()) {
            commandAckPublisher.publishAck(commandId, droneId, flightId, commandType, status, message);
        }
    }
}
