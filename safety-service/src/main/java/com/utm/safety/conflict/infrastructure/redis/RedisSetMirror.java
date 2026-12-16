package com.utm.safety.conflict.infrastructure.redis;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

final class RedisSetMirror {

    private final String key;
    private final Duration ttl;
    private final long syncTtlMs;
    private final RedisKeyValueCodec redis;
    private final Clock clock;
    private final Set<String> local = ConcurrentHashMap.newKeySet();
    private volatile long syncedAtMs = Long.MIN_VALUE;

    RedisSetMirror(String key, Duration ttl, long syncTtlMs, RedisKeyValueCodec redis, Clock clock) {
        this.key = key;
        this.ttl = ttl;
        this.syncTtlMs = syncTtlMs;
        this.redis = redis;
        this.clock = clock;
    }

    void add(String member) {
        if (member == null || member.isBlank()) {
            return;
        }
        synchronized (this) {
            boolean added = local.add(member);
            if (added || !isFresh(clock.millis())) {
                redis.addSetMember(key, member, ttl);
            }
        }
    }

    void remove(String member) {
        if (member == null) {
            return;
        }
        synchronized (this) {
            boolean removed = local.remove(member);
            if (removed || !isFresh(clock.millis())) {
                redis.removeSetMember(key, member);
            }
        }
    }

    boolean contains(String member) {
        if (member == null) {
            return false;
        }
        long nowMs = clock.millis();
        if (isFresh(nowMs)) {
            return local.contains(member);
        }
        if (syncedAtMs == Long.MIN_VALUE && local.contains(member)) {
            return true;
        }
        syncIfStale();
        return local.contains(member);
    }

    void retainAll(Set<String> activeMembers) {
        Set<String> safeActive = activeMembers != null ? activeMembers : Set.of();
        synchronized (this) {
            long nowMs = clock.millis();
            if (safeActive.isEmpty()) {
                local.clear();
                redis.deleteKey(key);
                syncedAtMs = nowMs;
                return;
            }
            if (!redis.isAvailable()) {
                local.retainAll(safeActive);
                return;
            }
            if (isFresh(nowMs)) {
                List<String> stale = local.stream().filter(m -> !safeActive.contains(m)).toList();
                if (!stale.isEmpty()) {
                    local.retainAll(safeActive);
                    redis.removeSetMembers(key, stale, local.isEmpty(), ttl);
                }
                return;
            }
            Set<String> retained = redis.retainSetMembersAndReturn(key, safeActive, ttl);
            if (retained != null) {
                local.retainAll(retained);
                local.addAll(retained);
                syncedAtMs = nowMs;
            } else {
                local.retainAll(safeActive);
            }
        }
    }

    private void syncIfStale() {
        if (!redis.isAvailable()) {
            return;
        }
        synchronized (this) {
            long nowMs = clock.millis();
            if (isFresh(nowMs)) {
                return;
            }
            Set<String> remote = redis.readSetMembers(key);
            if (remote != null) {
                local.retainAll(remote);
                local.addAll(remote);
                syncedAtMs = nowMs;
            }
        }
    }

    private boolean isFresh(long nowMs) {
        long synced = syncedAtMs;
        return synced != Long.MIN_VALUE && (nowMs - synced) < syncTtlMs;
    }
}
