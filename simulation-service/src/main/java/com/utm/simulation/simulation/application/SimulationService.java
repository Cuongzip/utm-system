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

import java.util.List;

public interface SimulationService {

    SimulationSessionVm createSession(SimulationSessionCreateVm createVm);

    SimulationSessionListVm getSessions(
            SimulationStatus status, String droneId, String flightId, String search, int limit, int offset);

    List<SimulationSessionVm> getAllSessions();

    List<SimulationSessionVm> getActiveSessions();

    SimulationSessionVm getSessionById(String id);

    void deleteSession(String id);

    SimulationSessionVm pauseSession(String id);

    SimulationSessionVm resumeSession(String id);

    SimulationSessionVm updateTimeScale(String id, Double timeScale);

    InjectScenarioResultVm injectScenario(String id, InjectScenarioVm injectVm);

    SimulationSessionVm clearScenario(String id);

    SimulationSessionVm stopSession(String id);

    List<ScenarioCatalogVm> getScenarioCatalog();

    List<SimulationEventVm> getSessionEvents(String id);

    default void handleDroneCommand(DroneCommandEvent commandEvent) {
    }

    default void handleFlightStarted(FlightLifecycleEvent event) {
    }

    default void handleFlightTerminated(String flightId, String eventType) {
    }
}
