package com.utm.flightops.flight.infrastructure.redis;

import com.utm.flightops.flight.domain.model.ConformanceStateModels.AltitudeOverrideState;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.ConformanceFlightState;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.ExcursionWindowState;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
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
    private final ThreadLocal<ConformanceStateBatchBuffer> activeBatch = new ThreadLocal<>();

    ConformanceStateRedisOps(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ConformanceStateCodec codec) {
        this.redisTemplateProvider = redisTemplateProvider;
        this.codec = codec;
    }

    ConformanceStateSession openBatch(Collection<String> flightIds) {
        return ConformanceStateBatchBuffer.open(
                activeBatch, flightIds, resolveRedis(), codec, STATE_TTL,
                k -> localFallback.getOrDefault(k, ConformanceFlightState.empty()),
                (k, s) -> { localFallback.put(k, s); trackedFlightIds.add(k); },
                this::evictLocalCache);
    }

    ConformanceFlightState getFullState(String key) {
        ConformanceStateBatchBuffer batch = activeBatch.get();
        if (batch != null && batch.containsFlight(key)) return batch.decodeFullState(key);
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
        ConformanceStateBatchBuffer batch = activeBatch.get();
        if (batch != null && batch.containsFlight(key)) {
            if (batch.isEmergencyReported(key, emergencyType)) return false;
            if (batch.isSpeculative(key)) { batch.recordSpeculativeEmergency(key, emergencyType); return true; }
            boolean added = markEmergencyReportedDirect(key, emergencyType);
            batch.recordConfirmedEmergency(key, emergencyType);
            return added;
        }
        return markEmergencyReportedDirect(key, emergencyType);
    }

    private boolean markEmergencyReportedDirect(String key, String emergencyType) {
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
                log.debug("Redis SADD emergency failed for {} ({}); falling back to local cache: {}", key, emergencyType, ex.getMessage());
            }
        }
        boolean[] newlyReported = { false };
        computeLocal(key, s -> {
            if (s.reportedEmergencyTypes().contains(emergencyType)) { return s; }
            newlyReported[0] = true;
            return s.withReportedEmergency(emergencyType);
        });
        return newlyReported[0];
    }

    void clearReportedEmergencies(String key) {
        ConformanceStateBatchBuffer batch = activeBatch.get();
        if (batch != null && batch.containsFlight(key)) { batch.clearEmergencies(key); return; }
        computeLocalIfPresent(key, ConformanceFlightState::withoutReportedEmergencies);
        deleteRedisKeyQuietly(resolveRedis(), emergencyKey(key));
    }

    void releaseAltitudeOverrideWithGrace(String key, Instant expiresAt) {
        AltitudeOverrideState current = readHashField(key, ConformanceStateCodec.FIELD_ALTITUDE_OVERRIDE,
                codec::decodeAltitudeOverride, ConformanceFlightState::altitudeOverride,
                ConformanceFlightState::withAltitudeOverride, null);
        if (current != null) {
            AltitudeOverrideState updated = new AltitudeOverrideState(current.targetAltitudeM(), expiresAt);
            writeHashField(key, ConformanceStateCodec.FIELD_ALTITUDE_OVERRIDE,
                    codec.encodeAltitudeOverride(updated), s -> s.withAltitudeOverride(updated));
        }
    }

    void recordExcursion(String key, Instant now) {
        ConformanceStateBatchBuffer batch = activeBatch.get();
        if (batch != null && batch.containsFlight(key)) {
            ExcursionWindowState cur = codec.decodeExcursionWindow(batch.getField(key, ConformanceStateCodec.FIELD_EXCURSION_WINDOW));
            batch.putField(key, ConformanceStateCodec.FIELD_EXCURSION_WINDOW,
                    codec.encodeExcursionWindow((cur != null ? cur : ExcursionWindowState.empty()).record(now)));
            return;
        }
        ExcursionWindowState cur = readHashField(key, ConformanceStateCodec.FIELD_EXCURSION_WINDOW,
                codec::decodeExcursionWindow, ConformanceFlightState::excursionWindow,
                ConformanceFlightState::withExcursionWindow, null);
        ExcursionWindowState updated = (cur != null ? cur : ExcursionWindowState.empty()).record(now);
        writeHashField(key, ConformanceStateCodec.FIELD_EXCURSION_WINDOW,
                codec.encodeExcursionWindow(updated), s -> s.withExcursionWindow(updated));
    }

    Instant recordOrGetExternalTouchdownSince(String key, Instant now) {
        ConformanceStateBatchBuffer batch = activeBatch.get();
        if (batch != null && batch.containsFlight(key)) {
            Instant existing = codec.decodeInstant(batch.getField(key, ConformanceStateCodec.FIELD_EXTERNAL_TOUCHDOWN_SINCE));
            if (existing != null) return existing;
            batch.putFieldIfAbsent(key, ConformanceStateCodec.FIELD_EXTERNAL_TOUCHDOWN_SINCE, now.toString());
            return now;
        }
        StringRedisTemplate redis = resolveRedis();
        if (redis != null) {
            try {
                Instant redisResult = ConformanceStateBatchScripts.recordOrGetTouchdown(redis, codec, key, now, STATE_TTL);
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
        ConformanceStateBatchBuffer batch = activeBatch.get();
        if (batch != null && batch.containsFlight(key)) {
            String raw = batch.getField(key, field);
            T decoded = raw != null ? decoder.apply(raw) : null;
            return decoded != null ? decoded : emptyValue;
        }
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
        ConformanceStateBatchBuffer batch = activeBatch.get();
        if (batch != null && batch.containsFlight(key)) { batch.putField(key, field, encodedValue); return; }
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
        ConformanceStateBatchBuffer batch = activeBatch.get();
        if (batch != null && batch.containsFlight(key)) {
            if (puts != null) puts.forEach((f, v) -> batch.putField(key, f, v));
            if (deletes != null) deletes.forEach(f -> batch.putField(key, String.valueOf(f), null));
            return;
        }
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
        ConformanceStateBatchBuffer batch = activeBatch.get();
        if (batch != null && batch.containsFlight(key)) {
            for (Object f : fields) batch.putField(key, String.valueOf(f), null);
            return;
        }
        computeLocalIfPresent(key, localMutator);
        deleteHashFields(key, fields);
    }

    void clearFlightKeysBatch(Collection<String> keys) {
        for (String key : keys) { evictLocalCache(key); localLandingLocks.remove(key); }
        ConformanceStateBatchScripts.deleteKeysBatch(resolveRedis(), keys);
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
