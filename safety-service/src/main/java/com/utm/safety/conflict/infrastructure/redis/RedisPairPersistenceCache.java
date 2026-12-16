package com.utm.safety.conflict.infrastructure.redis;

import com.utm.safety.conflict.domain.policy.PairPersistencePolicy.PersistenceSample;
import com.utm.safety.conflict.domain.policy.PairPersistencePolicy.PersistenceWindowSnapshot;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;

final class RedisPairPersistenceCache {

    static final String HASH_KEY = RedisConflictStateStore.KEY_PREFIX + "pair:persistence";
    private static final Duration HASH_TTL = Duration.ofSeconds(120);
    private static final long SYNC_TTL_MS = 2_000L;
    private static final int MAX_ENTRIES = 1_024;

    private final RedisKeyValueCodec redis;
    private final Clock clock;
    private final ConcurrentHashMap<String, PersistenceWindowSnapshot> local = new ConcurrentHashMap<>();
    private volatile long syncedAtMs = Long.MIN_VALUE;

    RedisPairPersistenceCache(RedisKeyValueCodec redis, Clock clock) {
        this.redis = redis;
        this.clock = clock;
    }

    PersistenceWindowSnapshot get(String pairKey) {
        if (pairKey == null) {
            return null;
        }
        syncIfStale();
        return local.get(pairKey);
    }

    PersistenceWindowSnapshot update(
            String pairKey, Function<PersistenceWindowSnapshot, PersistenceWindowSnapshot> updater) {
        if (pairKey == null) {
            return null;
        }
        syncIfStale();
        synchronized (this) {
            PersistenceWindowSnapshot existing = local.get(pairKey);
            boolean prevHadHits = hasAnyHit(existing);
            PersistenceWindowSnapshot next = updater.apply(existing);
            if (next == null) {
                local.remove(pairKey);
            } else {
                local.put(pairKey, next);
            }
            if (hasAnyHit(next)) {
                if (!Objects.equals(existing, next)) {
                    redis.writeHashJson(HASH_KEY, pairKey, next, HASH_TTL);
                }
            } else if (prevHadHits) {
                redis.deleteHashField(HASH_KEY, pairKey);
            }
            return next;
        }
    }

    Set<String> trackedKeys() {
        syncIfStale();
        return local.isEmpty() ? Set.of() : Set.copyOf(local.keySet());
    }

    Set<String> trackedPartnersFor(String flightId) {
        if (flightId == null) {
            return Set.of();
        }
        syncIfStale();
        if (local.isEmpty()) {
            return Set.of();
        }
        String trimmed = flightId.trim();
        Set<String> partners = null;
        for (String pairKey : local.keySet()) {
            int sep = pairKey.indexOf("::");
            if (sep <= 0 || sep + 2 >= pairKey.length()) {
                continue;
            }
            String a = pairKey.substring(0, sep);
            String b = pairKey.substring(sep + 2);
            String partner = trimmed.equals(a) ? b : (trimmed.equals(b) ? a : null);
            if (partner != null) {
                if (partners == null) {
                    partners = new LinkedHashSet<>();
                }
                partners.add(partner);
            }
        }
        return partners != null ? partners : Set.of();
    }

    void prune(Instant sampleCutoff, Predicate<String> isPairActive) {
        synchronized (this) {
            local.entrySet().removeIf(entry -> {
                PersistenceWindowSnapshot snap = entry.getValue();
                if (snap == null || snap.samples().isEmpty()) {
                    return true;
                }
                boolean expired = snap.lastWallUpdatedAt() == null || snap.lastWallUpdatedAt().isBefore(sampleCutoff);
                boolean active = isPairActive.test(entry.getKey());
                if (!hasAnyHit(snap)) {
                    return expired || !active;
                }
                if (!active && expired) {
                    redis.deleteHashField(HASH_KEY, entry.getKey());
                    return true;
                }
                return false;
            });
            if (local.size() <= MAX_ENTRIES) {
                return;
            }
            evictMatchingOldest(entry -> !hasAnyHit(entry.getValue()), local.size() - MAX_ENTRIES);
            if (local.size() <= MAX_ENTRIES) {
                return;
            }
            evictMatchingOldest(entry -> !isPairActive.test(entry.getKey()), local.size() - MAX_ENTRIES);
            if (local.size() > MAX_ENTRIES) {
                evictMatchingOldest(entry -> true, Math.max(local.size() - MAX_ENTRIES, MAX_ENTRIES / 5));
            }
        }
    }

    int size() {
        return local.size();
    }

    void syncIfStale() {
        long nowMs = clock.millis();
        if (isFresh(nowMs) || !redis.isAvailable()) {
            return;
        }
        synchronized (this) {
            nowMs = clock.millis();
            if (isFresh(nowMs)) {
                return;
            }
            Map<String, String> remote = redis.readAllHashEntries(HASH_KEY);
            if (remote == null) {
                return;
            }
            Set<String> remoteKeys = new HashSet<>(remote.size() * 2);
            for (Map.Entry<String, String> entry : remote.entrySet()) {
                PersistenceWindowSnapshot decoded = redis.decodeJson(
                        entry.getValue(), PersistenceWindowSnapshot.class, HASH_KEY);
                if (hasAnyHit(decoded)) {
                    local.put(entry.getKey(), decoded);
                    remoteKeys.add(entry.getKey());
                }
            }
            local.entrySet().removeIf(e -> hasAnyHit(e.getValue()) && !remoteKeys.contains(e.getKey()));
            syncedAtMs = nowMs;
        }
    }

    private void evictMatchingOldest(Predicate<Map.Entry<String, PersistenceWindowSnapshot>> predicate, int maxToEvict) {
        if (maxToEvict <= 0) {
            return;
        }
        List<Map.Entry<String, PersistenceWindowSnapshot>> candidates = local.entrySet().stream()
                .filter(predicate)
                .sorted(Comparator.comparing(e -> e.getValue() != null && e.getValue().lastWallUpdatedAt() != null
                        ? e.getValue().lastWallUpdatedAt() : Instant.EPOCH))
                .limit(maxToEvict)
                .toList();
        for (Map.Entry<String, PersistenceWindowSnapshot> candidate : candidates) {
            local.remove(candidate.getKey());
            if (hasAnyHit(candidate.getValue())) {
                redis.deleteHashField(HASH_KEY, candidate.getKey());
            }
        }
    }

    private boolean isFresh(long nowMs) {
        long synced = syncedAtMs;
        return synced != Long.MIN_VALUE && (nowMs - synced) < SYNC_TTL_MS;
    }

    private static boolean hasAnyHit(PersistenceWindowSnapshot snapshot) {
        if (snapshot == null || snapshot.samples().isEmpty()) {
            return false;
        }
        for (PersistenceSample sample : snapshot.samples()) {
            if (sample.hit()) {
                return true;
            }
        }
        return false;
    }
}
