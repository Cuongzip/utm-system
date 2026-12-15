package com.utm.simulation.simulation.application;

import com.utm.contracts.constants.MessageCode;
import com.utm.contracts.exception.BadRequestException;
import com.utm.contracts.exception.NotFoundException;
import com.utm.simulation.simulation.api.viewmodel.scenario.InjectScenarioResultVm;
import com.utm.simulation.simulation.api.viewmodel.scenario.InjectScenarioVm;
import com.utm.simulation.simulation.api.viewmodel.session.SimulationSessionVm;
import com.utm.simulation.simulation.domain.engine.EmergencyScenarioInjector;
import com.utm.simulation.simulation.domain.engine.SimulationStateMachine;
import com.utm.simulation.simulation.domain.model.EmergencyScenarioType;
import com.utm.simulation.simulation.domain.model.SimulationSessionRuntime;
import com.utm.simulation.simulation.infrastructure.mapper.SimulationMapper;
import com.utm.simulation.simulation.infrastructure.persistence.entity.SimulationEvent;
import com.utm.simulation.simulation.infrastructure.persistence.entity.SimulationSession;
import com.utm.simulation.simulation.infrastructure.persistence.repository.SimulationSessionRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

@Service
@Slf4j
public class SimulationScenarioUseCase {

    private final SimulationSessionRepository sessionRepository;
    private final SimulationMapper simulationMapper;
    private final SimulationRuntimeRegistry runtimeRegistry;
    private final SimulationStatePersistenceService persistenceService;
    private final SimulationStateMachine stateMachine;
    private final EmergencyScenarioInjector scenarioInjector;

    public SimulationScenarioUseCase(
            SimulationSessionRepository sessionRepository,
            SimulationMapper simulationMapper,
            SimulationRuntimeRegistry runtimeRegistry,
            SimulationStatePersistenceService persistenceService,
            SimulationStateMachine stateMachine,
            EmergencyScenarioInjector scenarioInjector) {
        this.sessionRepository = sessionRepository;
        this.simulationMapper = simulationMapper;
        this.runtimeRegistry = runtimeRegistry;
        this.persistenceService = persistenceService;
        this.stateMachine = stateMachine;
        this.scenarioInjector = scenarioInjector;
    }

    @Transactional
    public InjectScenarioResultVm injectScenario(String id, InjectScenarioVm injectVm) {
        SimulationSession session = sessionRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.SIMULATION_NOT_FOUND, "id", id));
        var decision = stateMachine.canInjectScenario(session.getStatus());
        if (!decision.allowed()) {
            throw new BadRequestException(MessageCode.INVALID_SIMULATION_STATE, "reason", decision.reason());
        }

        EmergencyScenarioType scenario = injectVm.scenario();
        String scenarioCode = scenario.getValue();
        Map<String, Object> configMap = (injectVm.config() != null && !injectVm.config().isEmpty())
                ? Map.copyOf(injectVm.config())
                : null;
        Long durationSeconds = scenarioInjector.extractDurationForScenario(scenarioCode, configMap);
        Map<String, Object> triggerMap = scenarioInjector.extractTriggerMap(configMap);
        boolean armedForTrigger = triggerMap != null && !triggerMap.isEmpty();

        SimulationSessionRuntime runtime = runtimeRegistry.getById(id);
        if (runtime != null) {
            runtime.lock.lock();
            try {
                if (armedForTrigger) {
                    runtime.pendingScenario = scenarioCode;
                    runtime.pendingScenarioConfig = configMap;
                    runtime.pendingTrigger = triggerMap;
                } else {
                    scenarioInjector.activateScenarioFlags(runtime, scenarioCode, configMap, durationSeconds);
                }
            } finally {
                runtime.lock.unlock();
            }
        }

        if (!armedForTrigger) {
            session.setActiveScenario(scenarioCode);
            session.setFlightPhase("EMERGENCY");
            if ("c2_lost".equalsIgnoreCase(scenarioCode)) {
                session.setSpeed(0.0);
            }
        }
        session.setScenarioConfig(configMap);
        sessionRepository.save(session);

        String message = armedForTrigger
                ? String.format("Armed conditional emergency scenario '%s' (%s)", scenario.getDisplayName(), triggerMap)
                : String.format("Injected emergency scenario '%s' (%s)", scenario.getDisplayName(), scenario.getDescription());
        SimulationEvent event = persistenceService.recordEvent(
                id, armedForTrigger ? "SCENARIO_ARMED" : "SCENARIO_INJECTED",
                scenarioCode, message, scenario.getDefaultSeverity(), configMap);
        log.warn("{} emergency scenario '{}' into session '{}' for drone '{}'",
                armedForTrigger ? "Armed" : "Injected", scenarioCode, id, session.getDroneId());
        return new InjectScenarioResultVm(true, simulationMapper.toVm(event));
    }

    @Transactional
    public SimulationSessionVm clearScenario(String id) {
        SimulationSession session = sessionRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.SIMULATION_NOT_FOUND, "id", id));
        String previousScenario = session.getActiveScenario();
        double restoredSpeed = session.getSpeed() != null && session.getSpeed() > 0.0 ? session.getSpeed() : 15.0;
        Double restoredBattery = session.getCurrentBattery();

        SimulationSessionRuntime runtime = runtimeRegistry.getById(id);
        if (runtime != null) {
            runtime.lock.lock();
            try {
                scenarioInjector.clearScenarioFlags(runtime);
                restoredSpeed = runtime.cruiseSpeed;
                restoredBattery = runtime.currentBattery;
            } finally {
                runtime.lock.unlock();
            }
        }
        session.setActiveScenario(null);
        session.setSpeed(restoredSpeed);
        if (restoredBattery != null) {
            session.setCurrentBattery(restoredBattery);
        }
        SimulationSession saved = sessionRepository.save(session);
        persistenceService.recordEvent(id, "SCENARIO_CLEARED", previousScenario,
                "Emergency scenario cleared. Restored normal flight parameters.", "LOW", null);
        log.info("Cleared scenario for simulation session '{}', restored speed to {} m/s", id, saved.getSpeed());
        return simulationMapper.toVm(saved);
    }
}
