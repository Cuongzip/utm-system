package com.utm.simulation.simulation.application;

import com.utm.contracts.kafka.event.DroneCommandEvent;
import com.utm.contracts.kafka.event.FlightLifecycleEvent;
import com.utm.simulation.simulation.api.viewmodel.scenario.InjectScenarioResultVm;
import com.utm.simulation.simulation.api.viewmodel.scenario.InjectScenarioVm;
import com.utm.simulation.simulation.api.viewmodel.scenario.ScenarioCatalogVm;
import com.utm.simulation.simulation.api.viewmodel.session.SimulationEventVm;
import com.utm.simulation.simulation.api.viewmodel.session.SimulationSessionCreateVm;
import com.utm.simulation.simulation.api.viewmodel.session.SimulationSessionListVm;
import com.utm.simulation.simulation.api.viewmodel.session.SimulationSessionVm;
import com.utm.simulation.simulation.domain.model.SimulationStatus;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class SimulationServiceImpl implements SimulationService {

    private final SimulationLifecycleUseCase lifecycleUseCase;
    private final SimulationScenarioUseCase scenarioUseCase;
    private final SimulationQueryUseCase queryUseCase;
    private final SimulationTickCoordinator tickCoordinator;
    private final SimulationCommandHandler commandHandler;

    public SimulationServiceImpl(
            SimulationLifecycleUseCase lifecycleUseCase,
            SimulationScenarioUseCase scenarioUseCase,
            SimulationQueryUseCase queryUseCase,
            SimulationTickCoordinator tickCoordinator,
            SimulationCommandHandler commandHandler) {
        this.lifecycleUseCase = lifecycleUseCase;
        this.scenarioUseCase = scenarioUseCase;
        this.queryUseCase = queryUseCase;
        this.tickCoordinator = tickCoordinator;
        this.commandHandler = commandHandler;
    }

    @Override
    public SimulationSessionVm createSession(SimulationSessionCreateVm createVm) {
        return lifecycleUseCase.createSession(createVm);
    }

    @Override
    public SimulationSessionListVm getSessions(
            SimulationStatus status, String droneId, String flightId, String search, int limit, int offset) {
        return queryUseCase.getSessions(status, droneId, flightId, search, limit, offset);
    }

    @Override
    public List<SimulationSessionVm> getAllSessions() {
        return queryUseCase.getAllSessions();
    }

    @Override
    public List<SimulationSessionVm> getActiveSessions() {
        return queryUseCase.getActiveSessions();
    }

    @Override
    public SimulationSessionVm getSessionById(String id) {
        return queryUseCase.getSessionById(id);
    }

    @Override
    public void deleteSession(String id) {
        lifecycleUseCase.deleteSession(id);
    }

    @Override
    public SimulationSessionVm pauseSession(String id) {
        return lifecycleUseCase.pauseSession(id);
    }

    @Override
    public SimulationSessionVm resumeSession(String id) {
        return lifecycleUseCase.resumeSession(id);
    }

    @Override
    public SimulationSessionVm updateTimeScale(String id, Double timeScale) {
        return lifecycleUseCase.updateTimeScale(id, timeScale);
    }

    @Override
    public InjectScenarioResultVm injectScenario(String id, InjectScenarioVm injectVm) {
        return scenarioUseCase.injectScenario(id, injectVm);
    }

    @Override
    public SimulationSessionVm clearScenario(String id) {
        return scenarioUseCase.clearScenario(id);
    }

    @Override
    public SimulationSessionVm stopSession(String id) {
        return lifecycleUseCase.stopSession(id);
    }

    @Override
    public List<ScenarioCatalogVm> getScenarioCatalog() {
        return queryUseCase.getScenarioCatalog();
    }

    @Override
    public List<SimulationEventVm> getSessionEvents(String id) {
        return queryUseCase.getSessionEvents(id);
    }

    @Override
    public void handleDroneCommand(DroneCommandEvent commandEvent) {
        commandHandler.handleDroneCommand(commandEvent);
    }

    @Override
    public void handleFlightStarted(FlightLifecycleEvent event) {
        lifecycleUseCase.handleFlightStarted(event);
    }

    @Override
    public void handleFlightTerminated(String flightId, String eventType) {
        lifecycleUseCase.handleFlightTerminated(flightId, eventType);
    }

    public void recoverOrphanedSessions() {
        lifecycleUseCase.recoverOrphanedSessions();
    }

    public void stepSessionOnce(String sessionId) {
        tickCoordinator.stepSessionOnce(sessionId);
    }

    public void suspendScheduledTicker(String sessionId) {
        tickCoordinator.suspendScheduledTicker(sessionId);
    }

    public void cleanup() {
        lifecycleUseCase.cleanup();
    }
}
