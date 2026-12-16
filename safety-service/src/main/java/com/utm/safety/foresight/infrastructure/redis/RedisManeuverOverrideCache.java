package com.utm.safety.foresight.infrastructure.redis;

import com.utm.safety.foresight.domain.model.ForesightDomainModels.ActiveManeuverOverride;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

final class RedisManeuverOverrideCache {

    static final long SYNC_TTL_MS = 2_000L;

    private final String hashKey;
    private final Duration hashTtl;
    private final RedisKeyValueCodec codec;
    private final Clock clock;
    private final ReentrantLock syncLock = new ReentrantLock();
    private final ConcurrentHashMap<String, ActiveManeuverOverride> local = new ConcurrentHashMap<>();
    private volatile long syncedAtMs = Long.MIN_VALUE;

    RedisManeuverOverrideCache(String hashKey, Duration hashTtl, RedisKeyValueCodec codec, Clock clock) {
        this.hashKey = hashKey;
        this.hashTtl = hashTtl;
        this.codec = codec;
        this.clock = clock;
    }

    ActiveManeuverOverride get(String objectId) {
        if (objectId == null) return null;
        syncIfStale();
        return local.get(objectId);
    }

    Map<String, ActiveManeuverOverride> getAll() {
        syncIfStale();
        return local.isEmpty() ? Map.of() : Map.copyOf(local);
    }

    void put(String objectId, ActiveManeuverOverride override) {
        if (objectId == null || override == null) return;
        local.put(objectId, override);
        codec.writeHashJson(hashKey, objectId, override, hashTtl);
    }

    void remove(String objectId) {
        if (objectId == null) return;
        ActiveManeuverOverride prev = local.remove(objectId);
        if (prev != null || !isFresh(clock.millis())) {
            codec.deleteHashField(hashKey, objectId);
        }
    }

    boolean remove(String objectId, ActiveManeuverOverride expected) {
        if (objectId == null || expected == null) return false;
        boolean removed = local.remove(objectId, expected);
        if (removed) {
            codec.deleteHashField(hashKey, objectId);
        }
        return removed;
    }

    boolean replace(String objectId, ActiveManeuverOverride expected, ActiveManeuverOverride replacement) {
        if (objectId == null || expected == null || replacement == null) return false;
        boolean replaced = local.replace(objectId, expected, replacement);
        if (replaced) {
            codec.writeHashJson(hashKey, objectId, replacement, hashTtl);
        }
        return replaced;
    }

    void evictExpired(long nowMs) {
        if (local.isEmpty()) return;
        List<String> expired = null;
        for (Map.Entry<String, ActiveManeuverOverride> entry : local.entrySet()) {
            ActiveManeuverOverride val = entry.getValue();
            if (val == null || val.expiresAtMs() < nowMs) {
                if (local.remove(entry.getKey(), val)) {
                    if (expired == null) expired = new ArrayList<>();
                    expired.add(entry.getKey());
                }
            }
        }
        if (expired != null && !expired.isEmpty()) {
            codec.deleteHashFields(hashKey, expired);
        }
    }

    void clear() {
        syncLock.lock();
        try {
            local.clear();
            codec.deleteKey(hashKey);
            if (codec.isAvailable()) {
                syncedAtMs = clock.millis();
            }
        } finally {
            syncLock.unlock();
        }
    }

    private void syncIfStale() {
        long nowMs = clock.millis();
        if (isFresh(nowMs) || !codec.isAvailable()) {
            return;
        }
        syncLock.lock();
        try {
            nowMs = clock.millis();
            if (isFresh(nowMs)) {
                return;
            }
            Map<String, String> remote = codec.readAllHashEntries(hashKey);
            if (remote == null) {
                return;
            }
            if (remote.isEmpty()) {
                local.clear();
            } else {
                Set<String> remoteKeys = new HashSet<>(remote.size() * 2);
                for (Map.Entry<String, String> entry : remote.entrySet()) {
                    ActiveManeuverOverride decoded = codec.decodeJson(
                            entry.getValue(), ActiveManeuverOverride.class, hashKey);
                    if (decoded != null) {
                        local.put(entry.getKey(), decoded);
                        remoteKeys.add(entry.getKey());
                    }
                }
                local.keySet().retainAll(remoteKeys);
            }
            syncedAtMs = nowMs;
        } finally {
            syncLock.unlock();
        }
    }

    private boolean isFresh(long nowMs) {
        long synced = syncedAtMs;
        return synced != Long.MIN_VALUE && nowMs >= synced && (nowMs - synced) < SYNC_TTL_MS;
    }
}
