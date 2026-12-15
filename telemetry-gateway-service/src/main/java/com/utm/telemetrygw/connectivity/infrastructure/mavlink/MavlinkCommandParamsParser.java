package com.utm.telemetrygw.connectivity.infrastructure.mavlink;

import com.fasterxml.jackson.databind.JsonNode;
import com.utm.commonlibrary.config.CommonJacksonConfig;

import java.util.ArrayList;
import java.util.List;

final class MavlinkCommandParamsParser {

    private MavlinkCommandParamsParser() {
    }

    static JsonNode parseParams(String parametersJson) {
        if (parametersJson == null || parametersJson.isBlank()) {
            return null;
        }
        try {
            return CommonJacksonConfig.SHARED_MAPPER.readTree(parametersJson);
        } catch (Exception ex) {
            return null;
        }
    }

    static List<double[]> extractCommandWaypoints(JsonNode params, double fallbackAlt) {
        if (params == null || !params.has("waypoints") || !params.get("waypoints").isArray()) {
            return List.of();
        }
        List<double[]> result = new ArrayList<>();
        for (JsonNode wp : params.get("waypoints")) {
            if (wp == null) {
                continue;
            }
            if (wp.isArray() && wp.size() >= 2 && wp.get(0).isNumber() && wp.get(1).isNumber()) {
                double lon = wp.get(0).asDouble();
                double lat = wp.get(1).asDouble();
                double alt = wp.size() >= 3 && wp.get(2).isNumber() ? Math.max(0.0, wp.get(2).asDouble()) : fallbackAlt;
                result.add(new double[]{lat, lon, alt});
            } else if (wp.isObject()) {
                Double lat = extractDouble(wp, "latitude", "lat");
                Double lon = extractDouble(wp, "longitude", "lon", "lng");
                Double alt = extractDouble(wp, "altitude", "alt");
                if (lat != null && lon != null) {
                    result.add(new double[]{lat, lon, alt != null ? Math.max(0.0, alt) : fallbackAlt});
                }
            }
        }
        return result;
    }

    static String extractString(JsonNode node, String... keys) {
        if (node == null || keys == null) {
            return null;
        }
        for (String key : keys) {
            JsonNode val = node.get(key);
            if (val != null && !val.isNull()) {
                String text = val.asText();
                if (text != null && !text.isBlank()) {
                    return text.trim();
                }
            }
        }
        return null;
    }

    static Double extractDouble(JsonNode node, String... keys) {
        if (node == null || keys == null) {
            return null;
        }
        for (String key : keys) {
            JsonNode val = node.get(key);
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
}
