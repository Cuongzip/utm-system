package com.utm.safety.foresight.infrastructure.redis;

import com.utm.safety.foresight.domain.model.ForesightDomainModels.ActiveManeuverOverride;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.AutoResolutionRecord;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.CachedAiIntent;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.ManeuverOption;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("Unit Tests: RedisForesightStateStore Keying, SWR & Offline Fallback")
class RedisForesightStateStoreTest {

    private static final class MutableClock extends Clock {
        private final AtomicReference<Instant> current;

        MutableClock(Instant initial) {
            this.current = new AtomicReference<>(initial);
        }

        void advanceMillis(long millis) {
            current.updateAndGet(t -> t.plusMillis(millis));
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current.get();
        }
    }

    private record MockRedis(
            ObjectProvider<StringRedisTemplate> provider,
            ValueOperations<String, String> valueOps,
            HashOperations<String, String, String> hashOps) {
    }

    @Test
    @DisplayName("inMemory fallback stores, replaces, and evicts state cleanly without Redis")
    void inMemoryFallback_managesOverridesCooldownsAndIntentsWithoutRedis() {
        RedisForesightStateStore store = RedisForesightStateStore.inMemory();

        ActiveManeuverOverride ov = new ActiveManeuverOverride(
                "altitude", 70.0, null, null, null, null, List.of(), 10_000L, 100.0, 5_000L);
        store.putManeuverOverride("flight:flt-1", ov);
        assertThat(store.getManeuverOverride("flight:flt-1")).isEqualTo(ov);

        store.evictExpiredManeuverOverrides(12_000L);
        assertThat(store.getManeuverOverride("flight:flt-1")).isNull();

        store.markConflictCooldown("pc-1", 50_000L);
        assertThat(store.isConflictInCooldown("pc-1", 60_000L, 30_000L)).isTrue();
        assertThat(store.isConflictInCooldown("pc-1", 90_000L, 30_000L)).isFalse();

        assertThat(store.incrementArmedClearPollCount("flight:flt-1")).isEqualTo(1);
        assertThat(store.incrementArmedClearPollCount("flight:flt-1")).isEqualTo(2);
        store.removeArmedClearPollCount("flight:flt-1");
        assertThat(store.incrementArmedClearPollCount("flight:flt-1")).isEqualTo(1);
    }

    @Test
    @DisplayName("Redis-backed store writes overrides to canonical hash and hydrates across instances")
    void redisBackedStore_writesCanonicalKeysAndHydratesFreshInstance() {
        Map<String, String> values = new ConcurrentHashMap<>();
        Map<String, Set<String>> sets = new ConcurrentHashMap<>();
        Map<String, Map<String, String>> hashes = new ConcurrentHashMap<>();
        MockRedis redis = createInMemoryRedis(values, sets, hashes);
        Clock clock = Clock.fixed(Instant.parse("2026-12-16T08:00:00Z"), ZoneOffset.UTC);

        RedisForesightStateStore writer = new RedisForesightStateStore(redis.provider(), null, clock);
        ActiveManeuverOverride ov = new ActiveManeuverOverride(
                "altitude", 75.0, null, null, null, null, List.of(),
                clock.millis() + 60_000L, 110.0, clock.millis());
        writer.putManeuverOverride("flight:flt-7", ov);
        writer.markConflictCooldown("pc-a::b", 100_000L);
        CachedAiIntent intent = new CachedAiIntent(
                "altitude",
                new ManeuverOption("altitude", "Climb +30m", null, 30.0, null, "flight:flt-7",
                        "Clears CPA", "None", null, null, null, null),
                100_000L, "fp-1");
        writer.putCachedAiIntent("pc-a::b", intent);
        AutoResolutionRecord autoRec = new AutoResolutionRecord(
                "evt-1", "pc-a::b", "2026-12-04T02:00:00Z", "hard_tcpa_floor", "altitude", "Climb +30m", "FL-7");
        writer.setLastAutoResolution(autoRec);

        assertThat(hashes.get(RedisForesightStateStore.overrideHashKey())).containsKey("flight:flt-7");
        assertThat(values).containsKeys(
                "utm:safety:foresight:cooldown:pc-a::b",
                "utm:safety:foresight:ai_intent:pc-a::b",
                "utm:safety:foresight:last_auto_resolution");

        RedisForesightStateStore reader = new RedisForesightStateStore(redis.provider(), null, clock);
        assertThat(reader.getManeuverOverride("flight:flt-7")).isEqualTo(ov);
        assertThat(reader.isConflictInCooldown("pc-a::b", 110_000L, 30_000L)).isTrue();
        assertThat(reader.getCachedAiIntent("pc-a::b")).isEqualTo(intent);
        assertThat(reader.getLastAutoResolution()).isEqualTo(autoRec);
    }

    @Test
    @DisplayName("getAllManeuverOverrides hydrates from Redis hash and clear* wipes all Redis namespaces")
    void coldLocalMap_readsAllOverridesFromRedisAndClearsAllRedisNamespaces() {
        Map<String, String> values = new ConcurrentHashMap<>();
        Map<String, Set<String>> sets = new ConcurrentHashMap<>();
        Map<String, Map<String, String>> hashes = new ConcurrentHashMap<>();
        MockRedis redis = createInMemoryRedis(values, sets, hashes);
        Clock clock = Clock.fixed(Instant.parse("2026-12-16T08:00:00Z"), ZoneOffset.UTC);

        RedisForesightStateStore writer = new RedisForesightStateStore(redis.provider(), null, clock);
        ActiveManeuverOverride ov1 = new ActiveManeuverOverride(
                "altitude", 75.0, null, null, null, null, List.of(),
                clock.millis() + 60_000L, 110.0, clock.millis());
        ActiveManeuverOverride ov2 = new ActiveManeuverOverride(
                "speed", 8.0, null, null, null, null, List.of(),
                clock.millis() + 60_000L, 100.0, clock.millis());
        writer.putManeuverOverride("flight:flt-1", ov1);
        writer.putManeuverOverride("flight:flt-2", ov2);
        writer.incrementArmedClearPollCount("flight:flt-1");
        writer.markConflictCooldown("pc-1", 100_000L);
        CachedAiIntent intent = new CachedAiIntent(
                "altitude",
                new ManeuverOption("altitude", "Climb +20m", null, 20.0, null, "flight:flt-1",
                        "Clears CPA", "None", null, null, null, null),
                100_000L, "fp-clear");
        writer.putCachedAiIntent("pc-1", intent);

        RedisForesightStateStore coldReplica = new RedisForesightStateStore(redis.provider(), null, clock);
        Map<String, ActiveManeuverOverride> all = coldReplica.getAllManeuverOverrides();
        assertThat(all).containsEntry("flight:flt-1", ov1).containsEntry("flight:flt-2", ov2);

        RedisForesightStateStore coldCleaner = new RedisForesightStateStore(redis.provider(), null, clock);
        coldCleaner.clearManeuverOverrides();
        coldCleaner.clearArmedClearPollCounts();
        coldCleaner.clearCooldowns();
        coldCleaner.clearCachedAiIntents();

        assertThat(hashes).doesNotContainKey(RedisForesightStateStore.overrideHashKey());
        assertThat(values).doesNotContainKeys(
                RedisForesightStateStore.armedClearKey("flight:flt-1"),
                RedisForesightStateStore.cooldownKey("pc-1"),
                RedisForesightStateStore.aiIntentKey("pc-1"));
        assertThat(sets).doesNotContainKeys(
                RedisForesightStateStore.armedClearIndexKey(),
                RedisForesightStateStore.cooldownIndexKey(),
                RedisForesightStateStore.aiIntentIndexKey());
        assertThat(coldCleaner.getAllManeuverOverrides()).isEmpty();
    }

    @Test
    @DisplayName("Negative-caches missing maneuver overrides and demo timestamp within 2 s SWR window with zero GET misses")
    void swrCaching_avoidsNegativeCacheGetsAndRefreshesAfterTtl() {
        Map<String, String> values = new ConcurrentHashMap<>();
        Map<String, Set<String>> sets = new ConcurrentHashMap<>();
        Map<String, Map<String, String>> hashes = new ConcurrentHashMap<>();
        MockRedis redis = createInMemoryRedis(values, sets, hashes);
        MutableClock clock = new MutableClock(Instant.parse("2026-12-16T08:00:00Z"));

        RedisForesightStateStore reader = new RedisForesightStateStore(redis.provider(), null, clock);
        for (int i = 0; i < 100; i++) {
            assertThat(reader.getManeuverOverride("flight:clean-" + i)).isNull();
        }
        assertThat(reader.getAllManeuverOverrides()).isEmpty();
        assertThat(reader.getDemoStartedAtMs()).isNull();
        assertThat(reader.getDemoStartedAtMs()).isNull();

        verify(redis.hashOps(), times(1)).entries(RedisForesightStateStore.overrideHashKey());
        verify(redis.valueOps(), never()).get("utm:safety:foresight:override:flight:clean-0");
        verify(redis.valueOps(), times(1)).get(RedisForesightStateStore.demoStartedAtKey());

        RedisForesightStateStore writer = new RedisForesightStateStore(redis.provider(), null, clock);
        ActiveManeuverOverride ov = new ActiveManeuverOverride(
                "speed", 9.0, null, null, 9.0, null, List.of(), clock.millis() + 60_000L, null, clock.millis());
        writer.putManeuverOverride("flight:clean-5", ov);
        writer.setDemoStartedAtMs(123_456L);

        clock.advanceMillis(1_500L);
        assertThat(reader.getManeuverOverride("flight:clean-5")).isNull();
        assertThat(reader.getDemoStartedAtMs()).isNull();

        clock.advanceMillis(600L);
        assertThat(reader.getManeuverOverride("flight:clean-5")).isEqualTo(ov);
        assertThat(reader.getDemoStartedAtMs()).isEqualTo(123_456L);
        verify(redis.hashOps(), times(2)).entries(RedisForesightStateStore.overrideHashKey());
        verify(redis.valueOps(), times(2)).get(RedisForesightStateStore.demoStartedAtKey());
    }

    @Test
    @DisplayName("Prunes expired hash fields on cold sync and hydrates before conditional replace or remove")
    void maneuverOverrides_prunesExpiredHashEntriesAndHydratesColdConditionalMutations() {
        Map<String, String> values = new ConcurrentHashMap<>();
        Map<String, Set<String>> sets = new ConcurrentHashMap<>();
        Map<String, Map<String, String>> hashes = new ConcurrentHashMap<>();
        MockRedis redis = createInMemoryRedis(values, sets, hashes);
        MutableClock clock = new MutableClock(Instant.parse("2026-12-16T08:00:00Z"));

        RedisForesightStateStore writer = new RedisForesightStateStore(redis.provider(), null, clock);
        ActiveManeuverOverride expired = new ActiveManeuverOverride(
                "speed", 6.0, null, null, 6.0, null, List.of(), clock.millis() - 1_000L, null, clock.millis() - 5_000L);
        ActiveManeuverOverride active = new ActiveManeuverOverride(
                "altitude", 80.0, null, null, null, null, List.of(), clock.millis() + 60_000L, 100.0, clock.millis());
        writer.putManeuverOverride("flight:expired", expired);
        writer.putManeuverOverride("flight:active", active);

        RedisForesightStateStore coldEvictor = new RedisForesightStateStore(redis.provider(), null, clock);
        coldEvictor.evictExpiredManeuverOverrides(clock.millis());

        assertThat(coldEvictor.getManeuverOverride("flight:expired")).isNull();
        assertThat(coldEvictor.getManeuverOverride("flight:active")).isEqualTo(active);
        assertThat(hashes.get(RedisForesightStateStore.overrideHashKey()))
                .doesNotContainKey("flight:expired")
                .containsKey("flight:active");

        ActiveManeuverOverride updated = new ActiveManeuverOverride(
                "altitude", 85.0, null, null, null, null, List.of(), clock.millis() + 90_000L, 100.0, clock.millis());
        RedisForesightStateStore coldReplacer = new RedisForesightStateStore(redis.provider(), null, clock);
        assertThat(coldReplacer.replaceManeuverOverride("flight:active", active, updated)).isTrue();

        RedisForesightStateStore coldRemover = new RedisForesightStateStore(redis.provider(), null, clock);
        assertThat(coldRemover.removeManeuverOverride("flight:active", active)).isFalse();
        assertThat(coldRemover.removeManeuverOverride("flight:active", updated)).isTrue();
        assertThat(hashes.get(RedisForesightStateStore.overrideHashKey())).doesNotContainKey("flight:active");
    }

    @Test
    @DisplayName("Concurrent getActiveDemoFlightIds hydration produces no duplicate flight IDs")
    void getActiveDemoFlightIds_concurrentHydration_neverProducesDuplicates() throws Exception {
        Map<String, String> values = new ConcurrentHashMap<>();
        Map<String, Set<String>> sets = new ConcurrentHashMap<>();
        Map<String, Map<String, String>> hashes = new ConcurrentHashMap<>();
        MockRedis redis = createInMemoryRedis(values, sets, hashes);
        Clock clock = Clock.fixed(Instant.parse("2026-12-16T08:00:00Z"), ZoneOffset.UTC);

        RedisForesightStateStore writer = new RedisForesightStateStore(redis.provider(), null, clock);
        writer.addActiveDemoFlightId("fl-demo-1");
        writer.addActiveDemoFlightId("fl-demo-2");
        writer.addActiveDemoFlightId("fl-demo-3");

        RedisForesightStateStore coldReader = new RedisForesightStateStore(redis.provider(), null, clock);
        int threads = 8;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<List<String>>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return coldReader.getActiveDemoFlightIds();
                }));
            }
            ready.await();
            go.countDown();
            for (Future<List<String>> future : futures) {
                assertThat(future.get()).containsExactly("fl-demo-1", "fl-demo-2", "fl-demo-3");
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("compareAndSetLastAutoResolution performs atomic CAS and allows only one concurrent winner")
    void compareAndSetLastAutoResolution_isAtomicUnderConcurrentUpdates() throws Exception {
        Map<String, String> values = new ConcurrentHashMap<>();
        Map<String, Set<String>> sets = new ConcurrentHashMap<>();
        Map<String, Map<String, String>> hashes = new ConcurrentHashMap<>();
        MockRedis redis = createInMemoryRedis(values, sets, hashes);
        Clock clock = Clock.fixed(Instant.parse("2026-12-16T08:00:00Z"), ZoneOffset.UTC);

        RedisForesightStateStore store = new RedisForesightStateStore(redis.provider(), null, clock);
        AutoResolutionRecord initial = new AutoResolutionRecord(
                "evt-0", "pc-0", "2026-12-04T02:00:00Z", "init", "altitude", "Climb +10m", "FL-0");
        AutoResolutionRecord equalCopy = new AutoResolutionRecord(
                "evt-0", "pc-0", "2026-12-04T02:00:00Z", "init", "altitude", "Climb +10m", "FL-0");
        AutoResolutionRecord stale = new AutoResolutionRecord(
                "evt-stale", "pc-0", "2026-12-04T01:00:00Z", "old", "speed", "Slow", "FL-0");
        store.setLastAutoResolution(initial);

        assertThat(store.compareAndSetLastAutoResolution(stale, initial)).isFalse();

        int contenders = 8;
        CountDownLatch ready = new CountDownLatch(contenders);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(contenders);
        try {
            List<Callable<Boolean>> tasks = new ArrayList<>();
            for (int i = 0; i < contenders; i++) {
                int idx = i;
                tasks.add(() -> {
                    AutoResolutionRecord next = new AutoResolutionRecord(
                            "evt-" + idx, "pc-" + idx, "2026-12-04T02:01:00Z", "cas", "altitude", "Climb", "FL-" + idx);
                    ready.countDown();
                    go.await();
                    return store.compareAndSetLastAutoResolution(equalCopy, next);
                });
            }
            List<Future<Boolean>> futures = new ArrayList<>();
            for (Callable<Boolean> task : tasks) {
                futures.add(pool.submit(task));
            }
            ready.await();
            go.countDown();
            int winners = 0;
            for (Future<Boolean> f : futures) {
                if (Boolean.TRUE.equals(f.get())) winners++;
            }
            assertThat(winners).isEqualTo(1);
            assertThat(store.getLastAutoResolution()).isNotEqualTo(initial);
        } finally {
            pool.shutdownNow();
        }
    }

    @SuppressWarnings("unchecked")
    private MockRedis createInMemoryRedis(
            Map<String, String> values, Map<String, Set<String>> sets, Map<String, Map<String, String>> hashes) {
        StringRedisTemplate template = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        SetOperations<String, String> setOps = mock(SetOperations.class);
        HashOperations<String, String, String> hashOps = mock(HashOperations.class);
        when(template.opsForValue()).thenReturn(valueOps);
        when(template.opsForSet()).thenReturn(setOps);
        when(template.<String, String>opsForHash()).thenReturn(hashOps);
        doAnswer(inv -> {
            values.put(inv.getArgument(0), inv.getArgument(1));
            return null;
        }).when(valueOps).set(anyString(), anyString(), any(Duration.class));
        when(valueOps.get(anyString())).thenAnswer(inv -> values.get(inv.getArgument(0)));
        when(template.delete(anyString())).thenAnswer(inv -> {
            String key = inv.getArgument(0);
            boolean removedVal = values.remove(key) != null;
            boolean removedSet = sets.remove(key) != null;
            boolean removedHash = hashes.remove(key) != null;
            return removedVal || removedSet || removedHash;
        });
        doAnswer(inv -> {
            hashes.computeIfAbsent(inv.getArgument(0), k -> new ConcurrentHashMap<>())
                    .put(inv.getArgument(1), inv.getArgument(2));
            return null;
        }).when(hashOps).put(anyString(), anyString(), anyString());
        when(hashOps.entries(anyString())).thenAnswer(inv -> {
            Map<String, String> bucket = hashes.get(inv.getArgument(0));
            return bucket != null ? new HashMap<>(bucket) : Map.of();
        });
        when(hashOps.delete(anyString(), any(Object[].class))).thenAnswer(inv -> {
            Map<String, String> bucket = hashes.get(inv.getArgument(0));
            if (bucket == null) return 0L;
            Object[] args = inv.getArguments();
            long removed = 0L;
            for (int i = 1; i < args.length; i++) {
                if (args[i] instanceof Object[] arr) {
                    for (Object f : arr) if (bucket.remove(String.valueOf(f)) != null) removed++;
                } else if (args[i] != null && bucket.remove(String.valueOf(args[i])) != null) {
                    removed++;
                }
            }
            return removed;
        });
        when(setOps.add(anyString(), any(String[].class))).thenAnswer(inv -> {
            String key = inv.getArgument(0);
            Object[] args = inv.getArguments();
            Set<String> bucket = sets.computeIfAbsent(key, k -> ConcurrentHashMap.newKeySet());
            long added = 0L;
            for (int i = 1; i < args.length; i++) {
                if (args[i] instanceof Object[] arr) {
                    for (Object m : arr) if (bucket.add(String.valueOf(m))) added++;
                } else if (args[i] != null && bucket.add(String.valueOf(args[i]))) {
                    added++;
                }
            }
            return added;
        });
        when(setOps.remove(anyString(), any(Object[].class))).thenAnswer(inv -> {
            String key = inv.getArgument(0);
            Set<String> bucket = sets.get(key);
            if (bucket == null) return 0L;
            Object[] args = inv.getArguments();
            long removed = 0L;
            for (int i = 1; i < args.length; i++) {
                if (args[i] instanceof Object[] arr) {
                    for (Object m : arr) if (bucket.remove(String.valueOf(m))) removed++;
                } else if (args[i] != null && bucket.remove(String.valueOf(args[i]))) {
                    removed++;
                }
            }
            return removed;
        });
        when(setOps.members(anyString())).thenAnswer(inv -> {
            Set<String> bucket = sets.get(inv.getArgument(0));
            return bucket != null ? new LinkedHashSet<>(bucket) : Set.of();
        });
        ObjectProvider<StringRedisTemplate> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(template);
        return new MockRedis(provider, valueOps, hashOps);
    }
}
