package com.utm.emergency.infrastructure.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.emergency.infrastructure.config.ServiceUrlConfig;
import com.utm.emergency.api.viewmodel.client.DroneBriefVm;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class DroneClientServiceImpl implements DroneClientService {

    private final RestClient restClient;
    private final ServiceUrlConfig serviceUrlConfig;
    private final ObjectMapper objectMapper;

    @Override
    public boolean sendEmergencyCommand(String droneId, String command, String flightId, String incidentId) {
        return sendEmergencyCommand(droneId, command, flightId, incidentId, Map.of());
    }

    @Override
    public boolean sendEmergencyCommand(String droneId, String command, String flightId, String incidentId,
            Map<String, Object> extraParams) {
        String mappedCommand = mapToDroneCommandType(command);
        if (mappedCommand == null) {
            log.info("Skipping drone command dispatch for no-op action '{}' (drone: {}, incident: {})", command,
                    droneId, incidentId);
            return true;
        }

        log.warn("EMERGENCY COMMAND DISPATCH: Sending {} (mapped: {}) to drone {} (flight: {}, incident: {})",
                command, mappedCommand, droneId, flightId, incidentId);
        try {
            var url = serviceUrlConfig.getDroneUrl() + "/api/v1/drones/" + droneId + "/commands";
            Map<String, Object> paramsMap = new LinkedHashMap<>();
            paramsMap.put("incidentId", incidentId != null ? incidentId : "");
            if (extraParams != null && !extraParams.isEmpty()) {
                paramsMap.putAll(extraParams);
            }
            String parametersJson = objectMapper.writeValueAsString(paramsMap);
            restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "commandType", mappedCommand,
                            "flightId", flightId != null ? flightId : "",
                            "priority", 0,
                            "parameters", parametersJson))
                    .retrieve()
                    .toBodilessEntity();
            return true;
        } catch (Exception e) {
            log.error("Failed to dispatch emergency command to drone {}: {}", droneId, e.getMessage());
            return false;
        }
    }

    @Override
    public Optional<DroneBriefVm> getDroneById(String droneId) {
        if (droneId == null || droneId.isBlank()) {
            return Optional.empty();
        }
        try {
            var url = serviceUrlConfig.getDroneUrl() + "/api/v1/drones/" + droneId + "?enrich=false";
            DroneBriefVm vm = restClient.get()
                    .uri(url)
                    .retrieve()
                    .body(DroneBriefVm.class);
            return Optional.ofNullable(vm);
        } catch (Exception ex) {
            log.warn("Failed to fetch drone details from Drone Service for id {}: {}", droneId, ex.getMessage());
            return Optional.empty();
        }
    }

    public static String mapToDroneCommandType(String command) {
        if (command == null || command.isBlank()) {
            return null;
        }
        return switch (command.trim().toUpperCase(Locale.ROOT)) {
            case "RTH" -> "RTL";
            case "ESTOP" -> "EMERGENCY_STOP";
            case "DIVERT" -> "GOTO";
            case "DESCEND", "CLIMB" -> "SET_ALTITUDE";
            case "LAND" -> "LAND";
            case "HOVER" -> "HOVER";
            case "NONE" -> null;
            default -> command.trim().toUpperCase(Locale.ROOT);
        };
    }
}
