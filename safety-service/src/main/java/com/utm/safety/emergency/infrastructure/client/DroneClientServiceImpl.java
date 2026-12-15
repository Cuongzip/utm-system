package com.utm.safety.emergency.infrastructure.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.contracts.common.DegradedData;
import com.utm.safety.emergency.infrastructure.config.EmergencyServiceUrlConfig;
import com.utm.safety.emergency.api.viewmodel.client.DroneBriefVm;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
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
    private final EmergencyServiceUrlConfig serviceUrlConfig;
    private final ObjectMapper objectMapper;
    private final EmergencyUpstreamDegradationTracker degradationTracker;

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
            if (degradationTracker != null) {
                degradationTracker.recordFailure("drone", "sendEmergencyCommand", e);
            } else {
                log.error("Failed to dispatch emergency command to drone {}: {}", droneId, e.getMessage());
            }
            return false;
        }
    }

    @Override
    public DegradedData<Optional<DroneBriefVm>> fetchDroneById(String droneId) {
        if (droneId == null || droneId.isBlank()) {
            return DegradedData.live(Optional.empty());
        }
        try {
            var url = serviceUrlConfig.getDroneUrl() + "/api/v1/drones/" + droneId + "?enrich=false";
            DroneBriefVm vm = restClient.get()
                    .uri(url)
                    .retrieve()
                    .body(DroneBriefVm.class);
            return DegradedData.live(Optional.ofNullable(vm));
        } catch (HttpClientErrorException.NotFound ex) {
            return DegradedData.live(Optional.empty());
        } catch (Exception ex) {
            if (EmergencyUpstreamDegradationTracker.isNotFound(ex)) {
                return DegradedData.live(Optional.empty());
            }
            if (degradationTracker != null) {
                degradationTracker.recordFailure("drone", "getDroneById", ex);
            }
            return DegradedData.unavailable("drone");
        }
    }

    @Override
    public Optional<DroneBriefVm> getDroneById(String droneId) {
        DegradedData<Optional<DroneBriefVm>> res = fetchDroneById(droneId);
        return res.isAvailable() ? res.data() : Optional.empty();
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
