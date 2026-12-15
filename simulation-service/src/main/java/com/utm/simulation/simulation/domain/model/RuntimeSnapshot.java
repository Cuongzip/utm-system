package com.utm.simulation.simulation.domain.model;

public record RuntimeSnapshot(
        String sessionId,
        String droneId,
        SimulationStatus status,
        double speed,
        double timeScale,
        double currentLat,
        double currentLon,
        double currentAlt,
        double currentHeading,
        double currentBattery,
        double lastReportedBattery,
        double progress,
        double cumulativeTraveled,
        int currentSegment,
        String activeScenario,
        boolean failsafeRerouteActive,
        boolean takeoffClimbActive,
        boolean forcedDescentActive,
        boolean holdingByCommand,
        boolean terminalDescentActive,
        double verticalSpeed
) {
}
