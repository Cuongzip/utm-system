package com.utm.simulation.simulation.api;

import java.util.List;
import java.util.Optional;

public interface SimulationSessionPort {

    Optional<SimulationSessionSummary> createFlightSimulation(
            String flightId,
            double speedMps,
            double timeScale,
            double startBattery,
            double tickRate);

    List<SimulationSessionSummary> getActiveSessions();

    List<SimulationSessionSummary> findSessionsByFlightId(String flightId, int limit);

    void stopSession(String sessionId);

    record SimulationSessionSummary(
            String id,
            String flightId,
            String droneId,
            String status) {
    }
}
