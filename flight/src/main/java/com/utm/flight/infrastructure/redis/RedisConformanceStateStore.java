package com.utm.flight.infrastructure.redis;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.flight.domain.model.ConformanceStateModels.AltitudeOverrideState;
import com.utm.flight.domain.model.ConformanceStateModels.BreachHysteresisState;
import com.utm.flight.domain.model.ConformanceStateModels.CompiledRoute;
import com.utm.flight.domain.model.ConformanceStateModels.ConformanceFlightState;
import com.utm.flight.domain.model.ConformanceStateModels.ExcursionWindowState;
import com.utm.flight.domain.model.ConformanceStateModels.RouteFingerprint;
import com.utm.flight.infrastructure.config.OptionalBeanProvider;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;

@Component
@Slf4j
public class RedisConformanceStateStore implements ConformanceStateStore {

    public static final String STATE_KEY_PREFIX = "utm:flight:conformance:state:";
    public static final String LANDING_LOCK_KEY_PREFIX = "utm:flight:conformance:landing-lock:";
    private static final Duration STATE_TTL = Duration.ofHours(24);
    private static final Duration LANDING_LOCK_TTL = Duration.ofSeconds(30);
    private static final int MAX_COMPILED_ROUTE_CACHE = 2048;

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ObjectMapper objectMapper;
    private final Map<String, ConformanceFlightState> localFallback = new ConcurrentHashMap<>();
    private final Set<String> localLandingLocks = ConcurrentHashMap.newKeySet();
    private final Map<String, CompiledRoute> compiledRouteCache = new ConcurrentHashMap<>();
    private final Set<String> trackedFlightIds = ConcurrentHashMap.newKeySet();

    public RedisConformanceStateStore(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider) {
        this.redisTemplateProvider = redisTemplateProvider;
        ObjectMapper resolved = objectMapperProvider != null ? objectMapperProvider.getIfAvailable() : null;
        this.objectMapper = resolved != null ? resolved : CommonJacksonConfig.SHARED_MAPPER;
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
        if (key == null) {
            return ConformanceFlightState.empty();
        }
        StringRedisTemplate redis = resolveRedis();
        if (redis != null) {
            try {
                String raw = redis.opsForValue().get(stateKey(key));
                if (raw != null && !raw.isBlank()) {
                    ConformanceFlightState decoded = objectMapper.readValue(raw, ConformanceFlightState.class);
                    if (decoded != null) {
                        localFallback.put(key, decoded);
                        trackedFlightIds.add(key);
                        return decoded;
                    }
                }
            } catch (Exception ex) {
                log.debug("Redis read failed for conformance state {}; falling back to local cache: {}",
                        key, ex.getMessage());
            }
        }
        return localFallback.getOrDefault(key, ConformanceFlightState.empty());
    }

    @Override
    public boolean markEmergencyReported(String flightId, String emergencyType) {
        String key = normalizeId(flightId);
        if (key == null || emergencyType == null) {
            return true;
        }
        ConformanceFlightState current = getState(key);
        if (current.reportedEmergencyTypes().contains(emergencyType)) {
            return false;
        }
        saveState(key, current.withReportedEmergency(emergencyType));
        return true;
    }

    @Override
    public void clearReportedEmergencies(String flightId) {
        updateState(flightId, ConformanceFlightState::withoutReportedEmergencies);
    }

    @Override
    public int getLastReachedWaypointIndex(String flightId) {
        Integer idx = getState(flightId).lastReachedWaypointIndex();
        return idx != null ? idx : -1;
    }

    @Override
    public void putLastReachedWaypointIndex(String flightId, int index) {
        updateState(flightId, s -> s.withLastReachedWaypointIndex(index));
    }

    @Override
    public Double getLastKnownBatteryPct(String flightId) { return getState(flightId).lastKnownBatteryPct(); }

    @Override
    public void putLastKnownBatteryPct(String flightId, double batteryPct) {
        updateState(flightId, s -> s.withLastKnownBatteryPct(batteryPct));
    }

    @Override
    public AltitudeOverrideState getAltitudeOverride(String flightId) { return getState(flightId).altitudeOverride(); }

    @Override
    public void recordCommandedAltitudeOverride(String flightId, double clampedAltitudeM) {
        updateState(flightId, s -> s.withAltitudeOverride(new AltitudeOverrideState(clampedAltitudeM, null)));
    }

    @Override
    public void clearCommandedAltitudeOverride(String flightId) {
        updateState(flightId, s -> s.withAltitudeOverride(null));
    }

    @Override
    public void releaseCommandedAltitudeOverrideWithGrace(String flightId, Instant expiresAt) {
        updateState(flightId, s -> s.altitudeOverride() == null ? s
                : s.withAltitudeOverride(new AltitudeOverrideState(s.altitudeOverride().targetAltitudeM(), expiresAt)));
    }

    @Override
    public List<List<Double>> getContingencyCorridor(String flightId) { return getState(flightId).contingencyCorridor(); }

    @Override
    public void cacheContingencyCorridor(String flightId, List<List<Double>> corridor) {
        updateState(flightId, s -> s.withContingencyCorridor(corridor, s.contingencyTransitionGraceUntil(), false));
    }

    @Override
    public void recordContingencyCorridor(String flightId, List<List<Double>> corridor, Instant graceUntil) {
        String key = normalizeId(flightId);
        if (key != null) {
            updateState(key, s -> s.withContingencyCorridor(corridor, graceUntil, true));
            compiledRouteCache.remove(key);
        }
    }

    @Override
    public void clearContingencyCorridor(String flightId) {
        String key = normalizeId(flightId);
        if (key != null) {
            updateState(key, s -> s.withContingencyCorridor(null, null, true));
            compiledRouteCache.remove(key);
        }
    }

    @Override
    public Instant getContingencyTransitionGraceUntil(String flightId) { return getState(flightId).contingencyTransitionGraceUntil(); }

    @Override
    public void clearContingencyTransitionGrace(String flightId) {
        updateState(flightId, s -> s.withContingencyTransitionGraceUntil(null));
    }

    @Override
    public Integer getLastMatchedSegmentIndex(String flightId) { return getState(flightId).lastMatchedSegmentIndex(); }

    @Override
    public void putLastMatchedSegmentIndex(String flightId, Integer segmentIndex) {
        updateState(flightId, s -> s.withLastMatchedSegmentIndex(segmentIndex));
    }

    @Override
    public BreachHysteresisState getBreachHysteresis(String flightId) { return getState(flightId).breachHysteresis(); }

    @Override
    public void putBreachHysteresis(String flightId, BreachHysteresisState state) {
        updateState(flightId, s -> s.withBreachHysteresis(state));
    }

    @Override
    public ExcursionWindowState getExcursionWindow(String flightId) { return getState(flightId).excursionWindow(); }

    @Override
    public void recordExcursion(String flightId, Instant now) {
        updateState(flightId, s -> s.withExcursionWindow(
                (s.excursionWindow() != null ? s.excursionWindow() : ExcursionWindowState.empty()).record(now)));
    }

    @Override
    public void putExcursionWindow(String flightId, ExcursionWindowState window) {
        updateState(flightId, s -> s.withExcursionWindow(window));
    }

    @Override
    public boolean isAirborneObserved(String flightId) { return getState(flightId).airborneObserved(); }

    @Override
    public void markAirborne(String flightId) { updateState(flightId, s -> s.withTouchdownState(true, null)); }

    @Override
    public Instant recordOrGetExternalTouchdownSince(String flightId, Instant now) {
        String key = normalizeId(flightId);
        if (key == null) {
            return now;
        }
        ConformanceFlightState current = getState(key);
        if (current.externalTouchdownSince() != null) {
            return current.externalTouchdownSince();
        }
        saveState(key, current.withTouchdownState(current.airborneObserved(), now));
        return now;
    }

    @Override
    public void clearExternalTouchdownSince(String flightId) {
        updateState(flightId, s -> s.withTouchdownState(s.airborneObserved(), null));
    }

    @Override
    public void clearTouchdownState(String flightId) { updateState(flightId, s -> s.withTouchdownState(false, null)); }

    @Override
    public boolean tryAcquireLandingLock(String flightId) {
        String key = normalizeId(flightId);
        if (key == null) {
            return false;
        }
        StringRedisTemplate redis = resolveRedis();
        if (redis != null) {
            try {
                Boolean acquired = redis.opsForValue().setIfAbsent(landingLockKey(key), "1", LANDING_LOCK_TTL);
                if (acquired != null) {
                    return acquired;
                }
            } catch (Exception ex) {
                log.debug("Redis SETNX landing lock failed for {}; falling back to local lock: {}",
                        key, ex.getMessage());
            }
        }
        return localLandingLocks.add(key);
    }

    @Override
    public void releaseLandingLock(String flightId) {
        String key = normalizeId(flightId);
        if (key == null) {
            return;
        }
        StringRedisTemplate redis = resolveRedis();
        if (redis != null) {
            try {
                redis.delete(landingLockKey(key));
            } catch (Exception ex) {
                log.debug("Redis delete landing lock failed for {}: {}", key, ex.getMessage());
            }
        }
        localLandingLocks.remove(key);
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

    @Override
    public void retainOnlyActiveFlights(Set<String> activeFlightIds) {
        Set<String> keep = activeFlightIds != null ? activeFlightIds : Set.of();
        Set<String> toEvict = new HashSet<>();
        trackedFlightIds.stream().filter(id -> !keep.contains(id)).forEach(toEvict::add);
        localFallback.keySet().stream().filter(id -> !keep.contains(id)).forEach(toEvict::add);
        StringRedisTemplate redis = resolveRedis();
        for (String staleId : toEvict) {
            localFallback.remove(staleId);
            compiledRouteCache.remove(staleId);
            trackedFlightIds.remove(staleId);
            deleteRedisKeyQuietly(redis, stateKey(staleId));
        }
        compiledRouteCache.keySet().retainAll(keep);
    }

    @Override
    public void clearAll() {
        retainOnlyActiveFlights(Set.of());
        localFallback.clear();
        compiledRouteCache.clear();
        trackedFlightIds.clear();
    }

    private void updateState(String flightId, UnaryOperator<ConformanceFlightState> mutator) {
        String key = normalizeId(flightId);
        if (key != null) {
            saveState(key, mutator.apply(getState(key)));
        }
    }

    private void saveState(String key, ConformanceFlightState state) {
        StringRedisTemplate redis = resolveRedis();
        if (state == null || state.isEmpty()) {
            localFallback.remove(key);
            trackedFlightIds.remove(key);
            deleteRedisKeyQuietly(redis, stateKey(key));
            return;
        }
        localFallback.put(key, state);
        trackedFlightIds.add(key);
        if (redis != null) {
            try {
                redis.opsForValue().set(stateKey(key), objectMapper.writeValueAsString(state), STATE_TTL);
            } catch (Exception ex) {
                log.debug("Redis write failed for conformance state {}; kept in local cache: {}",
                        key, ex.getMessage());
            }
        }
    }

    private void deleteRedisKeyQuietly(StringRedisTemplate redis, String redisKey) {
        if (redis != null) {
            try {
                redis.delete(redisKey);
            } catch (Exception ex) {
                log.debug("Redis delete failed for key {}: {}", redisKey, ex.getMessage());
            }
        }
    }

    private StringRedisTemplate resolveRedis() {
        return redisTemplateProvider != null ? redisTemplateProvider.getIfAvailable() : null;
    }

    private static String normalizeId(String flightId) {
        return (flightId != null && !flightId.isBlank()) ? flightId.trim() : null;
    }

    private static String stateKey(String flightId) {
        return STATE_KEY_PREFIX + flightId;
    }

    private static String landingLockKey(String flightId) {
        return LANDING_LOCK_KEY_PREFIX + flightId;
    }
}
