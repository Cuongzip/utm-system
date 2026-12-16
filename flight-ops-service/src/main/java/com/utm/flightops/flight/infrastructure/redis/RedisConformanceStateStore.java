package com.utm.flightops.flight.infrastructure.redis;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.starter.config.CommonJacksonConfig;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.AltitudeOverrideState;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.BreachHysteresisState;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.CompiledRoute;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.ConformanceFlightState;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.ExcursionWindowState;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.RouteFingerprint;
import com.utm.flightops.flight.infrastructure.config.OptionalBeanProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class RedisConformanceStateStore implements ConformanceStateStore {

    public static final String STATE_KEY_PREFIX = "utm:flight:conformance:state:";
    public static final String EMERGENCY_KEY_PREFIX = "utm:flight:conformance:emergencies:";
    public static final String LANDING_LOCK_KEY_PREFIX = "utm:flight:conformance:landing-lock:";
    private static final int MAX_COMPILED_ROUTE_CACHE = 2048;

    private final ConformanceStateCodec codec;
    private final ConformanceStateRedisOps ops;
    private final Map<String, CompiledRoute> compiledRouteCache = new ConcurrentHashMap<>();

    public RedisConformanceStateStore(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider) {
        ObjectMapper resolved = objectMapperProvider != null ? objectMapperProvider.getIfAvailable() : null;
        this.codec = new ConformanceStateCodec(resolved != null ? resolved : CommonJacksonConfig.SHARED_MAPPER);
        this.ops = new ConformanceStateRedisOps(redisTemplateProvider, this.codec);
    }

    public static RedisConformanceStateStore inMemory() {
        return new RedisConformanceStateStore(null, null);
    }

    public static RedisConformanceStateStore createForTest(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectMapper objectMapper) {
        return new RedisConformanceStateStore(redisTemplateProvider, OptionalBeanProvider.of(objectMapper));
    }

    @Override
    public ConformanceFlightState getState(String flightId) {
        String key = normalizeId(flightId);
        return key != null ? ops.getFullState(key) : ConformanceFlightState.empty();
    }

    @Override
    public boolean markEmergencyReported(String flightId, String emergencyType) {
        String key = normalizeId(flightId);
        if (key == null || emergencyType == null) {
            return true;
        }
        return ops.markEmergencyReported(key, emergencyType);
    }

    @Override
    public void clearReportedEmergencies(String flightId) {
        String key = normalizeId(flightId);
        if (key != null) {
            ops.clearReportedEmergencies(key);
        }
    }

    @Override
    public int getLastReachedWaypointIndex(String flightId) {
        String key = normalizeId(flightId);
        if (key == null) {
            return -1;
        }
        Integer idx = ops.readHashField(key, ConformanceStateCodec.FIELD_LAST_REACHED_WAYPOINT_INDEX,
                codec::decodeInteger, ConformanceFlightState::lastReachedWaypointIndex,
                ConformanceFlightState::withLastReachedWaypointIndex, null);
        return idx != null ? idx : -1;
    }

    @Override
    public void putLastReachedWaypointIndex(String flightId, int index) {
        String key = normalizeId(flightId);
        if (key != null) {
            ops.writeHashField(key, ConformanceStateCodec.FIELD_LAST_REACHED_WAYPOINT_INDEX,
                    Integer.toString(index), s -> s.withLastReachedWaypointIndex(index));
        }
    }

    @Override
    public Double getLastKnownBatteryPct(String flightId) {
        String key = normalizeId(flightId);
        return key == null ? null : ops.readHashField(key, ConformanceStateCodec.FIELD_LAST_KNOWN_BATTERY_PCT,
                codec::decodeDouble, ConformanceFlightState::lastKnownBatteryPct,
                ConformanceFlightState::withLastKnownBatteryPct, null);
    }

    @Override
    public void putLastKnownBatteryPct(String flightId, double batteryPct) {
        String key = normalizeId(flightId);
        if (key != null) {
            ops.writeHashField(key, ConformanceStateCodec.FIELD_LAST_KNOWN_BATTERY_PCT,
                    Double.toString(batteryPct), s -> s.withLastKnownBatteryPct(batteryPct));
        }
    }

    @Override
    public AltitudeOverrideState getAltitudeOverride(String flightId) {
        String key = normalizeId(flightId);
        return key == null ? null : ops.readHashField(key, ConformanceStateCodec.FIELD_ALTITUDE_OVERRIDE,
                codec::decodeAltitudeOverride, ConformanceFlightState::altitudeOverride,
                ConformanceFlightState::withAltitudeOverride, null);
    }

    @Override
    public void recordCommandedAltitudeOverride(String flightId, double clampedAltitudeM) {
        String key = normalizeId(flightId);
        if (key != null) {
            AltitudeOverrideState override = new AltitudeOverrideState(clampedAltitudeM, null);
            ops.writeHashField(key, ConformanceStateCodec.FIELD_ALTITUDE_OVERRIDE,
                    codec.encodeAltitudeOverride(override), s -> s.withAltitudeOverride(override));
        }
    }

    @Override
    public void clearCommandedAltitudeOverride(String flightId) {
        String key = normalizeId(flightId);
        if (key != null) {
            ops.writeHashField(key, ConformanceStateCodec.FIELD_ALTITUDE_OVERRIDE,
                    null, s -> s.withAltitudeOverride(null));
        }
    }

    @Override
    public void releaseCommandedAltitudeOverrideWithGrace(String flightId, Instant expiresAt) {
        String key = normalizeId(flightId);
        if (key != null) {
            ops.releaseAltitudeOverrideWithGrace(key, expiresAt);
        }
    }

    @Override
    public List<List<Double>> getContingencyCorridor(String flightId) {
        String key = normalizeId(flightId);
        return key == null ? null : ops.readHashField(key, ConformanceStateCodec.FIELD_CONTINGENCY_CORRIDOR,
                codec::decodeCorridor, ConformanceFlightState::contingencyCorridor,
                (s, corridor) -> s.withContingencyCorridor(corridor, s.contingencyTransitionGraceUntil(), false), null);
    }

    @Override
    public void cacheContingencyCorridor(String flightId, List<List<Double>> corridor) {
        String key = normalizeId(flightId);
        if (key != null) {
            ops.writeHashField(key, ConformanceStateCodec.FIELD_CONTINGENCY_CORRIDOR,
                    codec.encodeCorridor(corridor),
                    s -> s.withContingencyCorridor(corridor, s.contingencyTransitionGraceUntil(), false));
        }
    }

    @Override
    public void recordContingencyCorridor(String flightId, List<List<Double>> corridor, Instant graceUntil) {
        String key = normalizeId(flightId);
        if (key == null) {
            return;
        }
        compiledRouteCache.remove(key);
        Map<String, String> puts = new LinkedHashMap<>();
        List<Object> deletes = new ArrayList<>(4);
        String encodedCorridor = codec.encodeCorridor(corridor);
        if (encodedCorridor != null) {
            puts.put(ConformanceStateCodec.FIELD_CONTINGENCY_CORRIDOR, encodedCorridor);
        } else {
            deletes.add(ConformanceStateCodec.FIELD_CONTINGENCY_CORRIDOR);
        }
        if (graceUntil != null) {
            puts.put(ConformanceStateCodec.FIELD_CONTINGENCY_GRACE_UNTIL, graceUntil.toString());
        } else {
            deletes.add(ConformanceStateCodec.FIELD_CONTINGENCY_GRACE_UNTIL);
        }
        deletes.add(ConformanceStateCodec.FIELD_LAST_MATCHED_SEGMENT_INDEX);
        deletes.add(ConformanceStateCodec.FIELD_BREACH_HYSTERESIS);
        ops.putAndDeleteHashFields(key, puts, deletes, s -> s.withContingencyCorridor(corridor, graceUntil, true));
    }

    @Override
    public void clearContingencyCorridor(String flightId) {
        String key = normalizeId(flightId);
        if (key != null) {
            compiledRouteCache.remove(key);
            ops.deleteHashFields(key, s -> s.withContingencyCorridor(null, null, true),
                    ConformanceStateCodec.FIELD_CONTINGENCY_CORRIDOR,
                    ConformanceStateCodec.FIELD_CONTINGENCY_GRACE_UNTIL,
                    ConformanceStateCodec.FIELD_LAST_MATCHED_SEGMENT_INDEX,
                    ConformanceStateCodec.FIELD_BREACH_HYSTERESIS);
        }
    }

    @Override
    public Instant getContingencyTransitionGraceUntil(String flightId) {
        String key = normalizeId(flightId);
        return key == null ? null : ops.readHashField(key, ConformanceStateCodec.FIELD_CONTINGENCY_GRACE_UNTIL,
                codec::decodeInstant, ConformanceFlightState::contingencyTransitionGraceUntil,
                ConformanceFlightState::withContingencyTransitionGraceUntil, null);
    }

    @Override
    public void clearContingencyTransitionGrace(String flightId) {
        String key = normalizeId(flightId);
        if (key != null) {
            ops.writeHashField(key, ConformanceStateCodec.FIELD_CONTINGENCY_GRACE_UNTIL,
                    null, s -> s.withContingencyTransitionGraceUntil(null));
        }
    }

    @Override
    public Integer getLastMatchedSegmentIndex(String flightId) {
        String key = normalizeId(flightId);
        return key == null ? null : ops.readHashField(key, ConformanceStateCodec.FIELD_LAST_MATCHED_SEGMENT_INDEX,
                codec::decodeInteger, ConformanceFlightState::lastMatchedSegmentIndex,
                ConformanceFlightState::withLastMatchedSegmentIndex, null);
    }

    @Override
    public void putLastMatchedSegmentIndex(String flightId, Integer segmentIndex) {
        String key = normalizeId(flightId);
        if (key != null) {
            ops.writeHashField(key, ConformanceStateCodec.FIELD_LAST_MATCHED_SEGMENT_INDEX,
                    segmentIndex != null ? Integer.toString(segmentIndex) : null,
                    s -> s.withLastMatchedSegmentIndex(segmentIndex));
        }
    }

    @Override
    public BreachHysteresisState getBreachHysteresis(String flightId) {
        String key = normalizeId(flightId);
        return key == null ? null : ops.readHashField(key, ConformanceStateCodec.FIELD_BREACH_HYSTERESIS,
                codec::decodeBreachHysteresis, ConformanceFlightState::breachHysteresis,
                ConformanceFlightState::withBreachHysteresis, null);
    }

    @Override
    public void putBreachHysteresis(String flightId, BreachHysteresisState state) {
        String key = normalizeId(flightId);
        if (key != null) {
            ops.writeHashField(key, ConformanceStateCodec.FIELD_BREACH_HYSTERESIS,
                    codec.encodeBreachHysteresis(state), s -> s.withBreachHysteresis(state));
        }
    }

    @Override
    public ExcursionWindowState getExcursionWindow(String flightId) {
        String key = normalizeId(flightId);
        return key == null ? null : ops.readHashField(key, ConformanceStateCodec.FIELD_EXCURSION_WINDOW,
                codec::decodeExcursionWindow, ConformanceFlightState::excursionWindow,
                ConformanceFlightState::withExcursionWindow, null);
    }

    @Override
    public void recordExcursion(String flightId, Instant now) {
        String key = normalizeId(flightId);
        if (key != null) {
            ops.recordExcursion(key, now);
        }
    }

    @Override
    public void putExcursionWindow(String flightId, ExcursionWindowState window) {
        String key = normalizeId(flightId);
        if (key != null) {
            ops.writeHashField(key, ConformanceStateCodec.FIELD_EXCURSION_WINDOW,
                    codec.encodeExcursionWindow(window), s -> s.withExcursionWindow(window));
        }
    }

    @Override
    public boolean isAirborneObserved(String flightId) {
        String key = normalizeId(flightId);
        return key != null && Boolean.TRUE.equals(ops.readHashField(key, ConformanceStateCodec.FIELD_AIRBORNE_OBSERVED,
                codec::decodeBoolean, ConformanceFlightState::airborneObserved,
                (s, airborne) -> s.withTouchdownState(Boolean.TRUE.equals(airborne), s.externalTouchdownSince()),
                Boolean.FALSE));
    }

    @Override
    public void markAirborne(String flightId) {
        String key = normalizeId(flightId);
        if (key != null) {
            ops.putAndDeleteHashFields(
                    key,
                    Map.of(ConformanceStateCodec.FIELD_AIRBORNE_OBSERVED, Boolean.TRUE.toString()),
                    List.of(ConformanceStateCodec.FIELD_EXTERNAL_TOUCHDOWN_SINCE),
                    s -> s.withTouchdownState(true, null));
        }
    }

    @Override
    public Instant recordOrGetExternalTouchdownSince(String flightId, Instant now) {
        String key = normalizeId(flightId);
        return (key == null || now == null) ? now : ops.recordOrGetExternalTouchdownSince(key, now);
    }

    @Override
    public void clearExternalTouchdownSince(String flightId) {
        String key = normalizeId(flightId);
        if (key != null) {
            ops.writeHashField(key, ConformanceStateCodec.FIELD_EXTERNAL_TOUCHDOWN_SINCE,
                    null, s -> s.withTouchdownState(s.airborneObserved(), null));
        }
    }

    @Override
    public void clearTouchdownState(String flightId) {
        String key = normalizeId(flightId);
        if (key != null) {
            ops.deleteHashFields(key, s -> s.withTouchdownState(false, null),
                    ConformanceStateCodec.FIELD_AIRBORNE_OBSERVED,
                    ConformanceStateCodec.FIELD_EXTERNAL_TOUCHDOWN_SINCE);
        }
    }

    @Override
    public boolean tryAcquireLandingLock(String flightId) {
        String key = normalizeId(flightId);
        return key != null && ops.tryAcquireLandingLock(key);
    }

    @Override
    public void releaseLandingLock(String flightId) {
        String key = normalizeId(flightId);
        if (key != null) {
            ops.releaseLandingLock(key);
        }
    }

    @Override
    public CompiledRoute getCompiledRoute(String flightId, RouteFingerprint fingerprint) {
        String key = normalizeId(flightId);
        if (key == null || fingerprint == null) {
            return null;
        }
        CompiledRoute cached = compiledRouteCache.get(key);
        return (cached != null && fingerprint.equals(cached.fingerprint())) ? cached : null;
    }

    @Override
    public void putCompiledRoute(String flightId, CompiledRoute compiledRoute) {
        String key = normalizeId(flightId);
        if (key == null || compiledRoute == null) {
            return;
        }
        if (compiledRouteCache.size() >= MAX_COMPILED_ROUTE_CACHE) {
            compiledRouteCache.clear();
        }
        compiledRouteCache.put(key, compiledRoute);
        putLastMatchedSegmentIndex(key, null);
    }

    public void clearFlightState(String flightId) {
        String key = normalizeId(flightId);
        if (key != null) {
            compiledRouteCache.remove(key);
            ops.clearFlightKeys(key);
        }
    }

    @Override
    public ConformanceStateSession openBatch(Collection<String> flightIds) { return ops.openBatch(flightIds); }

    @Override
    public void retainOnlyActiveFlights(Set<String> activeFlightIds) {
        Set<String> keep = activeFlightIds != null ? activeFlightIds : Set.of();
        Set<String> stale = ops.collectStaleFlightIds(keep);
        if (!stale.isEmpty()) { stale.forEach(compiledRouteCache::remove); ops.clearFlightKeysBatch(stale); }
        compiledRouteCache.keySet().retainAll(keep);
    }

    @Override
    public void clearAll() {
        retainOnlyActiveFlights(Set.of());
        ops.clearLocalCaches();
        compiledRouteCache.clear();
    }

    private static String normalizeId(String flightId) {
        return (flightId != null && !flightId.isBlank()) ? flightId.trim() : null;
    }
}
