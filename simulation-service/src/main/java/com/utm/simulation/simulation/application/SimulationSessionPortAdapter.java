package com.utm.simulation.simulation.application;

import com.utm.simulation.simulation.api.SimulationSessionPort;
import com.utm.simulation.simulation.api.viewmodel.session.SimulationSessionCreateVm;
import com.utm.simulation.simulation.api.viewmodel.session.SimulationSessionListVm;
import com.utm.simulation.simulation.api.viewmodel.session.SimulationSessionVm;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Service
public class SimulationSessionPortAdapter implements SimulationSessionPort {

    private final SimulationService simulationService;

    public SimulationSessionPortAdapter(SimulationService simulationService) {
        this.simulationService = simulationService;
    }

    @Override
    public Optional<SimulationSessionSummary> createFlightSimulation(
            String flightId,
            double speedMps,
            double timeScale,
            double startBattery,
            double tickRate) {
        SimulationSessionCreateVm createVm = new SimulationSessionCreateVm(
                flightId, speedMps, timeScale, startBattery, null, null, null, tickRate);
        SimulationSessionVm created = simulationService.createSession(createVm);
        return Optional.ofNullable(created).map(SimulationSessionPortAdapter::toSummary);
    }

    @Override
    public List<SimulationSessionSummary> getActiveSessions() {
        List<SimulationSessionVm> active = simulationService.getActiveSessions();
        if (active == null) {
            return List.of();
        }
        return active.stream()
                .filter(Objects::nonNull)
                .map(SimulationSessionPortAdapter::toSummary)
                .toList();
    }

    @Override
    public List<SimulationSessionSummary> findSessionsByFlightId(String flightId, int limit) {
        SimulationSessionListVm list = simulationService.getSessions(null, null, flightId, null, limit, 0);
        if (list == null || list.items() == null) {
            return List.of();
        }
        return list.items().stream()
                .filter(Objects::nonNull)
                .map(SimulationSessionPortAdapter::toSummary)
                .toList();
    }

    @Override
    public void stopSession(String sessionId) {
        simulationService.stopSession(sessionId);
    }

    private static SimulationSessionSummary toSummary(SimulationSessionVm vm) {
        return new SimulationSessionSummary(
                vm.id(),
                vm.flightId(),
                vm.droneId(),
                vm.status() != null ? vm.status().getValue() : null);
    }
}
