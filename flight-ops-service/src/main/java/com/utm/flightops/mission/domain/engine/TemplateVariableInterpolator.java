package com.utm.flightops.mission.domain.engine;

import com.utm.flightops.mission.domain.model.MissionHubNode;
import com.utm.starter.math.GeoMath;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class TemplateVariableInterpolator {

    private static final Pattern PLACEHOLDER_PATTERN = Pattern.compile("\\{\\{([^}]+)\\}\\}|\\$\\{([^}]+)\\}");

    @SuppressWarnings("unchecked")
    public double[] resolveLatLon(Object rawLat, Object rawLon, Map<String, Object> values) {
        Object latResolved = resolvePlaceholderValue(rawLat, values);
        Object lonResolved = resolvePlaceholderValue(rawLon, values);

        if (latResolved instanceof Map<?, ?> coordMap) {
            Double lat = toDouble(((Map<String, Object>) coordMap).get("latitude"));
            Double lon = toDouble(((Map<String, Object>) coordMap).get("longitude"));
            if (lat != null && lon != null) {
                return new double[] { lat, lon };
            }
        }
        Double lat = toDouble(latResolved);
        Double lon = toDouble(lonResolved);
        if (lat == null || lon == null) {
            return null;
        }
        return new double[] { lat, lon };
    }

    public Double resolveDouble(Object raw, Map<String, Object> values, Double fallback) {
        if (raw == null) {
            return fallback;
        }
        Object resolved = resolvePlaceholderValue(raw, values);
        Double parsed = toDouble(resolved);
        return parsed != null ? parsed : fallback;
    }

    public Object resolvePlaceholderValue(Object raw, Map<String, Object> values) {
        if (raw instanceof String text) {
            String trimmed = text.trim();
            String varKey = extractSingleVarKey(trimmed);
            if (varKey != null && values != null && values.containsKey(varKey)) {
                return values.get(varKey);
            }
            return interpolateText(trimmed, values);
        }
        return raw;
    }

    public String interpolateText(String input, Map<String, Object> values) {
        if (input == null || values == null || values.isEmpty()) {
            return input;
        }
        Matcher matcher = PLACEHOLDER_PATTERN.matcher(input);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            String key = matcher.group(1) != null ? matcher.group(1).trim() : matcher.group(2).trim();
            Object val = values.get(key);
            matcher.appendReplacement(sb, Matcher.quoteReplacement(val != null ? String.valueOf(val) : matcher.group(0)));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    public String findNearestHubId(double lat, double lon, List<MissionHubNode> activeHubs) {
        if (activeHubs == null || activeHubs.isEmpty()) {
            return null;
        }
        MissionHubNode nearest = null;
        double bestDist = Double.MAX_VALUE;
        for (MissionHubNode hub : activeHubs) {
            if (hub == null || hub.latitude() == null || hub.longitude() == null) {
                continue;
            }
            double dist = GeoMath.haversineMeters(lat, lon, hub.latitude(), hub.longitude());
            if (dist < bestDist) {
                bestDist = dist;
                nearest = hub;
            }
        }
        return nearest != null ? nearest.id() : null;
    }

    public Double toDouble(Object value) {
        if (value instanceof Number n) {
            return n.doubleValue();
        }
        if (value instanceof String s && !s.isBlank()) {
            try {
                return Double.parseDouble(s.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    public String asString(Object value) {
        return value != null ? String.valueOf(value) : null;
    }

    private String extractSingleVarKey(String text) {
        if (text.startsWith("${") && text.endsWith("}") && text.length() > 3) {
            return text.substring(2, text.length() - 1).trim();
        }
        if (text.startsWith("{{") && text.endsWith("}}") && text.length() > 4) {
            return text.substring(2, text.length() - 2).trim();
        }
        return null;
    }
}
