package com.utm.simulation.simulation.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.starter.config.CommonJacksonConfig;
import com.utm.simulation.simulation.domain.model.SimulationWaypoint;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Component
@Slf4j
public class SimulationCommandParser {

    private final ObjectMapper objectMapper;

    public SimulationCommandParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper != null ? objectMapper : CommonJacksonConfig.SHARED_MAPPER;
    }

    public JsonNode parseCommandParameters(String parametersJson) {
        if (parametersJson == null || parametersJson.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(parametersJson);
        } catch (Exception ex) {
            log.debug("Failed to parse command parameters JSON: {}", ex.getMessage());
            return null;
        }
    }

    public Double extractDouble(JsonNode node, String... fieldNames) {
        if (node == null || !node.isObject()) {
            return null;
        }
        for (String field : fieldNames) {
            JsonNode val = node.get(field);
            if (val != null && val.isNumber()) {
                return val.asDouble();
            }
            if (val != null && val.isTextual()) {
                try {
                    return Double.parseDouble(val.asText().trim());
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return null;
    }

    public String extractString(JsonNode node, String... fieldNames) {
        if (node == null || !node.isObject()) {
            return null;
        }
        for (String field : fieldNames) {
            JsonNode val = node.get(field);
            if (val != null && !val.isNull()) {
                String text = val.asText().trim();
                if (!text.isEmpty()) {
                    return text;
                }
            }
        }
        return null;
    }

    public List<SimulationWaypoint> extractCommandWaypoints(JsonNode params, double fallbackAlt, double cruiseSpeed) {
        if (params == null || !params.has("waypoints") || !params.get("waypoints").isArray()) {
            return List.of();
        }
        List<SimulationWaypoint> result = new ArrayList<>();
        for (JsonNode item : params.get("waypoints")) {
            if (item == null) {
                continue;
            }
            if (item.isArray() && item.size() >= 2 && item.get(0).isNumber() && item.get(1).isNumber()) {
                double lon = item.get(0).asDouble();
                double lat = item.get(1).asDouble();
                double alt = (item.size() >= 3 && item.get(2).isNumber()) ? item.get(2).asDouble() : fallbackAlt;
                result.add(new SimulationWaypoint(lat, lon, alt, cruiseSpeed, 0, null));
            } else if (item.isObject()) {
                Double lat = extractDouble(item, "latitude", "lat");
                Double lon = extractDouble(item, "longitude", "lon", "lng");
                Double alt = extractDouble(item, "altitude", "alt");
                if (lat != null && lon != null) {
                    result.add(new SimulationWaypoint(lat, lon, alt != null ? alt : fallbackAlt, cruiseSpeed, 0, null));
                }
            }
        }
        return result;
    }

    public Map<String, Object> parseCommandParametersAsMap(String parametersJson) {
        if (parametersJson == null || parametersJson.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(parametersJson, new TypeReference<Map<String, Object>>() {
            });
        } catch (Exception ex) {
            return Map.of("raw", parametersJson);
        }
    }
}
