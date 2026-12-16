package com.utm.flightops.flight.infrastructure.redis;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.AltitudeOverrideState;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.BreachHysteresisState;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.ConformanceFlightState;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.ExcursionWindowState;
import lombok.extern.slf4j.Slf4j;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
final class ConformanceStateCodec {

    static final String FIELD_LAST_REACHED_WAYPOINT_INDEX = "lastReachedWaypointIndex";
    static final String FIELD_LAST_KNOWN_BATTERY_PCT = "lastKnownBatteryPct";
    static final String FIELD_ALTITUDE_OVERRIDE = "altitudeOverride";
    static final String FIELD_CONTINGENCY_CORRIDOR = "contingencyCorridor";
    static final String FIELD_CONTINGENCY_GRACE_UNTIL = "contingencyTransitionGraceUntil";
    static final String FIELD_LAST_MATCHED_SEGMENT_INDEX = "lastMatchedSegmentIndex";
    static final String FIELD_BREACH_HYSTERESIS = "breachHysteresis";
    static final String FIELD_EXCURSION_WINDOW = "excursionWindow";
    static final String FIELD_AIRBORNE_OBSERVED = "airborneObserved";
    static final String FIELD_EXTERNAL_TOUCHDOWN_SINCE = "externalTouchdownSince";

    private static final TypeReference<List<List<Double>>> CORRIDOR_TYPE = new TypeReference<>() {};

    private final ObjectMapper objectMapper;

    ConformanceStateCodec(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    ObjectMapper objectMapper() {
        return objectMapper;
    }

    Map<String, String> encodeStateFields(ConformanceFlightState state) {
        Map<String, String> fields = new LinkedHashMap<>();
        if (state == null || state.hasNoState()) {
            return fields;
        }
        if (state.lastReachedWaypointIndex() != null) {
            fields.put(FIELD_LAST_REACHED_WAYPOINT_INDEX, Integer.toString(state.lastReachedWaypointIndex()));
        }
        if (state.lastKnownBatteryPct() != null) {
            fields.put(FIELD_LAST_KNOWN_BATTERY_PCT, Double.toString(state.lastKnownBatteryPct()));
        }
        putIfNonNull(fields, FIELD_ALTITUDE_OVERRIDE, encodeAltitudeOverride(state.altitudeOverride()));
        putIfNonNull(fields, FIELD_CONTINGENCY_CORRIDOR, encodeCorridor(state.contingencyCorridor()));
        if (state.contingencyTransitionGraceUntil() != null) {
            fields.put(FIELD_CONTINGENCY_GRACE_UNTIL, state.contingencyTransitionGraceUntil().toString());
        }
        if (state.lastMatchedSegmentIndex() != null) {
            fields.put(FIELD_LAST_MATCHED_SEGMENT_INDEX, Integer.toString(state.lastMatchedSegmentIndex()));
        }
        putIfNonNull(fields, FIELD_BREACH_HYSTERESIS, encodeBreachHysteresis(state.breachHysteresis()));
        putIfNonNull(fields, FIELD_EXCURSION_WINDOW, encodeExcursionWindow(state.excursionWindow()));
        if (state.airborneObserved()) {
            fields.put(FIELD_AIRBORNE_OBSERVED, Boolean.TRUE.toString());
        }
        if (state.externalTouchdownSince() != null) {
            fields.put(FIELD_EXTERNAL_TOUCHDOWN_SINCE, state.externalTouchdownSince().toString());
        }
        return fields;
    }

    private static void putIfNonNull(Map<String, String> fields, String key, String value) {
        if (value != null) {
            fields.put(key, value);
        }
    }

    ConformanceFlightState decodeState(Map<Object, Object> entries, Set<String> reportedEmergencies) {
        Map<Object, Object> safeEntries = entries != null ? entries : Map.of();
        Set<String> safeEmergencies = reportedEmergencies != null ? reportedEmergencies : Set.of();
        return new ConformanceFlightState(
                safeEmergencies,
                decodeInteger(safeEntries.get(FIELD_LAST_REACHED_WAYPOINT_INDEX)),
                decodeDouble(safeEntries.get(FIELD_LAST_KNOWN_BATTERY_PCT)),
                decodeAltitudeOverride(safeEntries.get(FIELD_ALTITUDE_OVERRIDE)),
                decodeCorridor(safeEntries.get(FIELD_CONTINGENCY_CORRIDOR)),
                decodeInstant(safeEntries.get(FIELD_CONTINGENCY_GRACE_UNTIL)),
                decodeInteger(safeEntries.get(FIELD_LAST_MATCHED_SEGMENT_INDEX)),
                decodeBreachHysteresis(safeEntries.get(FIELD_BREACH_HYSTERESIS)),
                decodeExcursionWindow(safeEntries.get(FIELD_EXCURSION_WINDOW)),
                decodeBoolean(safeEntries.get(FIELD_AIRBORNE_OBSERVED)),
                decodeInstant(safeEntries.get(FIELD_EXTERNAL_TOUCHDOWN_SINCE)));
    }

    String encodeAltitudeOverride(AltitudeOverrideState override) {
        return encodeJson(override);
    }

    AltitudeOverrideState decodeAltitudeOverride(Object raw) {
        return decodeJson(raw, AltitudeOverrideState.class);
    }

    String encodeCorridor(List<List<Double>> corridor) {
        return encodeJson(corridor);
    }

    List<List<Double>> decodeCorridor(Object raw) {
        String text = asNonBlankString(raw);
        if (text == null) {
            return null;
        }
        try {
            return objectMapper.readValue(text, CORRIDOR_TYPE);
        } catch (Exception ex) {
            log.warn("Failed to decode contingency corridor from Redis hash: {}", ex.getMessage());
            return null;
        }
    }

    String encodeBreachHysteresis(BreachHysteresisState state) {
        return encodeJson(state);
    }

    BreachHysteresisState decodeBreachHysteresis(Object raw) {
        return decodeJson(raw, BreachHysteresisState.class);
    }

    String encodeExcursionWindow(ExcursionWindowState window) {
        return encodeJson(window);
    }

    ExcursionWindowState decodeExcursionWindow(Object raw) {
        return decodeJson(raw, ExcursionWindowState.class);
    }

    Integer decodeInteger(Object raw) {
        String text = asNonBlankString(raw);
        if (text == null) {
            return null;
        }
        try {
            return Integer.valueOf(text);
        } catch (NumberFormatException ex) {
            log.warn("Failed to decode integer conformance state field '{}': {}", text, ex.getMessage());
            return null;
        }
    }

    Double decodeDouble(Object raw) {
        String text = asNonBlankString(raw);
        if (text == null) {
            return null;
        }
        try {
            return Double.valueOf(text);
        } catch (NumberFormatException ex) {
            log.warn("Failed to decode double conformance state field '{}': {}", text, ex.getMessage());
            return null;
        }
    }

    Instant decodeInstant(Object raw) {
        String text = asNonBlankString(raw);
        if (text == null) {
            return null;
        }
        try {
            return Instant.parse(text);
        } catch (Exception ex) {
            log.warn("Failed to decode instant conformance state field '{}': {}", text, ex.getMessage());
            return null;
        }
    }

    boolean decodeBoolean(Object raw) {
        String text = asNonBlankString(raw);
        return text != null && Boolean.parseBoolean(text);
    }

    private String encodeJson(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize conformance state field", ex);
        }
    }

    private <T> T decodeJson(Object raw, Class<T> type) {
        String text = asNonBlankString(raw);
        if (text == null) {
            return null;
        }
        try {
            return objectMapper.readValue(text, type);
        } catch (Exception ex) {
            log.warn("Failed to decode {} from Redis hash: {}", type.getSimpleName(), ex.getMessage());
            return null;
        }
    }

    private static String asNonBlankString(Object raw) {
        if (raw == null) {
            return null;
        }
        String text = raw.toString();
        return text.isBlank() ? null : text;
    }
}
