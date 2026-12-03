package com.utm.emergency.service.client;

import java.util.Map;

public interface DroneClientService {
    boolean sendEmergencyCommand(String droneId, String command, String flightId, String incidentId);

    default boolean sendEmergencyCommand(String droneId, String command, String flightId, String incidentId,
            Map<String, Object> extraParams) {
        return sendEmergencyCommand(droneId, command, flightId, incidentId);
    }
}