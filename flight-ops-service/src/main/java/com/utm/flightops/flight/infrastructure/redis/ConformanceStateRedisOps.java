package com.utm.flightops.flight.infrastructure.redis;

import com.utm.flightops.flight.domain.model.ConformanceStateModels.AltitudeOverrideState;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.ConformanceFlightState;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.ExcursionWindowState;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.UnaryOperator;

@Slf4j
final class ConformanceStateRedisOps {

    private static final Duration STATE_TTL = Duration.ofHours(24);
    private static final Duration LANDING_LOCK_TTL = Duration.ofSeconds(30);

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ConformanceStateCodec codec;
    private final Map<String, ConformanceFlightState> localFallback = new ConcurrentHashMap<>();
    private final Set<String> localLandingLocks = ConcurrentHashMap.newKeySet();
    private final Set<String> trackedFlightIds = ConcurrentHashMap.newKeySet();

    ConformanceStateRedisOps(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ConformanceStateCodec codec) {
        this.redisTemplateProvider = redisTemplateProvider;
        this.codec = codec;
    }

    ConformanceFlightState getFullState(String key) {
        StringRedisTemplate redis = resolveRedis();
        if (redis != null) {
            try {
                Map<Object, Object> entries = redis.opsForHash().entries(stateKey(key));
                Set<String> emergencies = redis.opsForSet().members(emergencyKey(key));
                boolean emptyHash = entries == null || entries.isEmpty();
                boolean emptyEmergencies = emergencies == null || emergencies.isEmpty();
                if (emptyHash && emptyEmergencies) {
                    evictLocalCache(key);
                    return ConformanceFlightState.empty();
                }
                ConformanceFlightState decoded = codec.decodeState(entries, emergencies);
                if (decoded.hasNoState()) {
                    evictLocalCache(key);
                    return ConformanceFlightState.empty();
                }
                localFallback.put(key, decoded);
                trackedFlightIds.add(key);
                return decoded;
            } catch (Exception ex) {
                log.debug("Redis read failed for conformance state {}; falling back to local cache: {}",
                        key, ex.getMessage());
            }
        }
        return localFallback.getOrDefault(key, ConformanceFlightState.empty());
    }

    boolean markEmergencyReported(String key, String emergencyType) {
        StringRedisTemplate redis = resolveRedis();
        if (redis != null) {
            try {
                String redisKey = emergencyKey(key);
                Long added = redis.opsForSet().add(redisKey, emergencyType);
                if (added != null) {
                    redis.expire(redisKey, STATE_TTL);
                    computeLocal(key, s -> s.withReportedEmergency(emergencyType));
                    return added > 0L;
                }
            } catch (Exception ex) {
                log.debug("Redis SADD emergency failed for {} ({}); falling back to local cache: {}",
                        key, emergencyType, ex.getMessage());
            }
        }
        boolean[] newlyReported = { false };
        computeLocal(key, s -> {
            if (s.reportedEmergencyTypes().contains(emergencyType)) {
                newlyReported[0] = false;
                return s;
            }
            newlyReported[0] = true;
            return s.withReportedEmergency(emergencyType);
        });
        return newlyReported[0];
    }

    void clearReportedEmergencies(String key) {
        computeLocalIfPresent(key, ConformanceFlightState::withoutReportedEmergencies);
        deleteRedisKeyQuietly(resolveRedis(), emergencyKey(key));
    }

    void releaseAltitudeOverrideWithGrace(String key, Instant expiresAt) {
        StringRedisTemplate redis = resolveRedis();
        if (redis != null) {
            try {
                String redisKey = stateKey(key);
                Object raw = redis.opsForHash().get(redisKey, ConformanceStateCodec.FIELD_ALTITUDE_OVERRIDE);
                AltitudeOverrideState current = codec.decodeAltitudeOverride(raw);
                if (current == null) {
                    computeLocalIfPresent(key, s -> s.withAltitudeOverride(null));
                    return;
                }
                AltitudeOverrideState updated = new AltitudeOverrideState(current.targetAltitudeM(), expiresAt);
                redis.opsForHash().put(redisKey, ConformanceStateCodec.FIELD_ALTITUDE_OVERRIDE,
                        codec.encodeAltitudeOverride(updated));
                redis.expire(redisKey, STATE_TTL);
                computeLocal(key, s -> s.withAltitudeOverride(updated));
                return;
            } catch (Exception ex) {
                log.debug("Redis altitude override grace update failed for {}; falling back to local cache: {}",
                        key, ex.getMessage());
            }
        }
        computeLocal(key, s -> s.altitudeOverride() == null ? s
                : s.withAltitudeOverride(new AltitudeOverrideState(s.altitudeOverride().targetAltitudeM(), expiresAt)));
    }

    void recordExcursion(String key, Instant now) {
        StringRedisTemplate redis = resolveRedis();
        if (redis != null) {
            try {
                String redisKey = stateKey(key);
                Object raw = redis.opsForHash().get(redisKey, ConformanceStateCodec.FIELD_EXCURSION_WINDOW);
                ExcursionWindowState current = codec.decodeExcursionWindow(raw);
                ExcursionWindowState updated = (current != null ? current : ExcursionWindowState.empty()).record(now);
                redis.opsForHash().put(redisKey, ConformanceStateCodec.FIELD_EXCURSION_WINDOW,
                        codec.encodeExcursionWindow(updated));
                redis.expire(redisKey, STATE_TTL);
                computeLocal(key, s -> s.withExcursionWindow(updated));
                return;
            } catch (Exception ex) {
                log.debug("Redis excursion write failed for {}; falling back to local cache: {}",
                        key, ex.getMessage());
            }
        }
        computeLocal(key, s -> s.withExcursionWindow(
                (s.excursionWindow() != null ? s.excursionWindow() : ExcursionWindowState.empty()).record(now)));
    }

    Instant recordOrGetExternalTouchdownSince(String key, Instant now) {
        StringRedisTemplate redis = resolveRedis();
        if (redis != null) {
            try {
                Instant redisResult = recordOrGetTouchdownInRedis(redis, key, now);
                if (redisResult != null) {
                    computeLocal(key, s -> s.withTouchdownState(s.airborneObserved(), redisResult));
                    return redisResult;
                }
            } catch (Exception ex) {
                log.debug("Redis HSETNX touchdown failed for {}; falling back to local cache: {}",
                        key, ex.getMessage());
            }
        }
        Instant[] resolved = { now };
        computeLocal(key, s -> {
            if (s.externalTouchdownSince() != null) {
                resolved[0] = s.externalTouchdownSince();
                return s;
            }
            resolved[0] = now;
            return s.withTouchdownState(s.airborneObserved(), now);
        });
        return resolved[0];
    }

    boolean tryAcquireLandingLock(String key) {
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

    void releaseLandingLock(String key) {
        deleteRedisKeyQuietly(resolveRedis(), landingLockKey(key));
        localLandingLocks.remove(key);
    }

    <T> T readHashField(
            String key, String field, Function<Object, T> decoder,
            Function<ConformanceFlightState, T> localExtractor,
            BiFunction<ConformanceFlightState, T, ConformanceFlightState> localUpdater, T emptyValue) {
        StringRedisTemplate redis = resolveRedis();
        if (redis != null) {
            try {
                Object raw = redis.opsForHash().get(stateKey(key), field);
                T decoded = raw != null ? decoder.apply(raw) : null;
                if (decoded == null) {
                    computeLocalIfPresent(key, s -> localUpdater.apply(s, emptyValue));
                    return emptyValue;
                }
                computeLocal(key, s -> localUpdater.apply(s, decoded));
                return decoded;
            } catch (Exception ex) {
                log.debug("Redis hash read failed for {} field {}; falling back to local cache: {}",
                        key, field, ex.getMessage());
            }
        }
        ConformanceFlightState cached = localFallback.get(key);
        if (cached == null) {
            return emptyValue;
        }
        T val = localExtractor.apply(cached);
        return val != null ? val : emptyValue;
    }

    void writeHashField(
            String key, String field, String encodedValue, UnaryOperator<ConformanceFlightState> localMutator) {
        if (encodedValue == null) {
            computeLocalIfPresent(key, localMutator);
            deleteHashFields(key, field);
            return;
        }
        computeLocal(key, localMutator);
        StringRedisTemplate redis = resolveRedis();
        if (redis != null) {
            try {
                String redisKey = stateKey(key);
                redis.opsForHash().put(redisKey, field, encodedValue);
                redis.expire(redisKey, STATE_TTL);
            } catch (Exception ex) {
                log.debug("Redis hash write failed for {} field {}: {}", key, field, ex.getMessage());
            }
        }
    }

    void putAndDeleteHashFields(
            String key, Map<String, String> puts, List<Object> deletes,
            UnaryOperator<ConformanceFlightState> localMutator) {
        computeLocal(key, localMutator);
        StringRedisTemplate redis = resolveRedis();
        if (redis != null) {
            try {
                String redisKey = stateKey(key);
                if (puts != null && !puts.isEmpty()) {
                    redis.opsForHash().putAll(redisKey, puts);
                    redis.expire(redisKey, STATE_TTL);
                }
                if (deletes != null && !deletes.isEmpty()) {
                    redis.opsForHash().delete(redisKey, deletes.toArray());
                }
            } catch (Exception ex) {
                log.debug("Redis hash batch update failed for {}: {}", key, ex.getMessage());
            }
        }
    }

    void deleteHashFields(String key, UnaryOperator<ConformanceFlightState> localMutator, Object... fields) {
        computeLocalIfPresent(key, localMutator);
        deleteHashFields(key, fields);
    }

    void clearFlightKeys(String key) {
        evictLocalCache(key);
        localLandingLocks.remove(key);
        StringRedisTemplate redis = resolveRedis();
        deleteRedisKeyQuietly(redis, stateKey(key));
        deleteRedisKeyQuietly(redis, emergencyKey(key));
        deleteRedisKeyQuietly(redis, landingLockKey(key));
    }

    Set<String> collectStaleFlightIds(Set<String> keep) {
        Set<String> toEvict = new HashSet<>();
        trackedFlightIds.stream().filter(id -> !keep.contains(id)).forEach(toEvict::add);
        localFallback.keySet().stream().filter(id -> !keep.contains(id)).forEach(toEvict::add);
        return toEvict;
    }

    void clearLocalCaches() {
        localFallback.clear();
        trackedFlightIds.clear();
        localLandingLocks.clear();
    }

    private Instant recordOrGetTouchdownInRedis(StringRedisTemplate redis, String key, Instant now) {
        String redisKey = stateKey(key);
        String encodedNow = now.toString();
        Boolean inserted = redis.opsForHash().putIfAbsent(
                redisKey, ConformanceStateCodec.FIELD_EXTERNAL_TOUCHDOWN_SINCE, encodedNow);
        if (inserted == null) {
            return null;
        }
        if (inserted) {
            redis.expire(redisKey, STATE_TTL);
            return now;
        }
        Instant existing = codec.decodeInstant(
                redis.opsForHash().get(redisKey, ConformanceStateCodec.FIELD_EXTERNAL_TOUCHDOWN_SINCE));
        if (existing != null) {
            return existing;
        }
        Boolean retried = redis.opsForHash().putIfAbsent(
                redisKey, ConformanceStateCodec.FIELD_EXTERNAL_TOUCHDOWN_SINCE, encodedNow);
        if (Boolean.TRUE.equals(retried)) {
            redis.expire(redisKey, STATE_TTL);
            return now;
        }
        Instant afterRetry = codec.decodeInstant(
                redis.opsForHash().get(redisKey, ConformanceStateCodec.FIELD_EXTERNAL_TOUCHDOWN_SINCE));
        return afterRetry != null ? afterRetry : now;
    }

    private void deleteHashFields(String key, Object... fields) {
        StringRedisTemplate redis = resolveRedis();
        if (redis != null && fields.length > 0) {
            try {
                redis.opsForHash().delete(stateKey(key), fields);
            } catch (Exception ex) {
                log.debug("Redis hash field delete failed for {}: {}", key, ex.getMessage());
            }
        }
    }

    private void computeLocal(String key, UnaryOperator<ConformanceFlightState> mutator) {
        ConformanceFlightState updated = localFallback.compute(key, (k, existing) -> {
            ConformanceFlightState base = existing != null ? existing : ConformanceFlightState.empty();
            ConformanceFlightState next = mutator.apply(base);
            return (next == null || next.hasNoState()) ? null : next;
        });
        if (updated == null) {
            if (!localFallback.containsKey(key)) {
                trackedFlightIds.remove(key);
            }
        } else {
            trackedFlightIds.add(key);
        }
    }

    private void computeLocalIfPresent(String key, UnaryOperator<ConformanceFlightState> mutator) {
        ConformanceFlightState updated = localFallback.computeIfPresent(key, (k, existing) -> {
            ConformanceFlightState next = mutator.apply(existing);
            return (next == null || next.hasNoState()) ? null : next;
        });
        if (updated == null && !localFallback.containsKey(key)) {
            trackedFlightIds.remove(key);
        }
    }

    private void evictLocalCache(String key) {
        localFallback.remove(key);
        trackedFlightIds.remove(key);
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

    static String stateKey(String flightId) {
        return RedisConformanceStateStore.STATE_KEY_PREFIX + flightId;
    }

    static String emergencyKey(String flightId) {
        return RedisConformanceStateStore.EMERGENCY_KEY_PREFIX + flightId;
    }

    static String landingLockKey(String flightId) {
        return RedisConformanceStateStore.LANDING_LOCK_KEY_PREFIX + flightId;
    }
}
