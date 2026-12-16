package com.utm.safety.conflict.infrastructure.redis;

import com.utm.safety.conflict.ConflictTestAssembler;
import com.utm.safety.conflict.api.viewmodel.client.TelemetryBriefVm;
import com.utm.safety.conflict.application.port.ConflictStateStore.ActivePairPartners;
import com.utm.safety.conflict.domain.model.ConflictSeverity;
import com.utm.safety.conflict.domain.model.SeparationThresholds;
import com.utm.safety.conflict.domain.policy.PairPersistencePolicy.PersistenceSample;
import com.utm.safety.conflict.domain.policy.PairPersistencePolicy.PersistenceWindowSnapshot;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: RedisConflictStateStore (Redis Key Convention & Offline Fallback)")
class RedisConflictStateStoreTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private SetOperations<String, String> setOperations;

    @Mock
    private HashOperations<String, Object, Object> hashOperations;

    @Test
    @DisplayName("Falls back cleanly to in-memory operational state when StringRedisTemplate is absent")
    void offlineFallback_whenRedisTemplateAbsent_storesCooldownTelemetryAndThrottleState() {
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-14T08:00:00Z"), ZoneOffset.UTC);
        RedisConflictStateStore store = new RedisConflictStateStore(
                ConflictTestAssembler.providerOf(null), ConflictTestAssembler.providerOf(null), fixedClock);

        TelemetryBriefVm tel = new TelemetryBriefVm("fl-1", "dr-1", 10.77, 106.70, 90.0, 12.0, 90.0);
        store.cacheLatestTelemetry("fl-1", tel, SeparationThresholds.defaults());
        store.registerResolutionGraceWindow("fl-1::fl-2", 60);
        store.markOpenAirspaceBreach("fl-1");
        store.markActivePairFlight("fl-1");

        assertThat(store.getCachedTelemetry("fl-1")).isEqualTo(tel);
        assertThat(store.isInResolutionGraceWindow("fl-1::fl-2")).isTrue();
        assertThat(store.hasOpenAirspaceBreach("fl-1")).isTrue();
        assertThat(store.hasActivePairFlight("fl-1")).isTrue();
        assertThat(store.shouldRecordSnapshot("conf-1", ConflictSeverity.HIGH, false)).isTrue();
        assertThat(store.shouldRecordSnapshot("conf-1", ConflictSeverity.HIGH, false)).isFalse();
        assertThat(store.shouldRecordSnapshot("conf-1", ConflictSeverity.CRITICAL, false)).isTrue();
    }

    @Test
    @DisplayName("Writes Redis keys under utm:safety:conflict:* when StringRedisTemplate is available")
    void redisBacking_writesOperationalStateUnderCanonicalSafetyPrefix() {
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-14T08:00:00Z"), ZoneOffset.UTC);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.opsForSet()).thenReturn(setOperations);

        RedisConflictStateStore store = new RedisConflictStateStore(
                ConflictTestAssembler.providerOf(redisTemplate), ConflictTestAssembler.providerOf(null), fixedClock);

        store.registerResolutionGraceWindow("fl-a::fl-b", 45);
        store.markActivePairFlight("fl-a");

        verify(valueOperations).set(
                eq("utm:safety:conflict:pair:fl-a:fl-b:cooldown"),
                eq("2026-12-14T08:00:45Z"),
                eq(Duration.ofSeconds(45)));
        verify(setOperations).add("utm:safety:conflict:pair:active-flights", "fl-a");
        verify(redisTemplate).expire(eq("utm:safety:conflict:pair:active-flights"), eq(Duration.ofHours(1)));
    }

    @Test
    @DisplayName("retainOpenAirspaceBreaches and retainActivePairFlights prune stale members from Redis sets and delete empty keys")
    void retainActiveSets_prunesStaleMembersFromRedisAndDeletesWhenEmpty() {
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-14T08:00:00Z"), ZoneOffset.UTC);
        when(redisTemplate.opsForSet()).thenReturn(setOperations);
        when(setOperations.members("utm:safety:conflict:airspace:open-breaches"))
                .thenReturn(Set.of("fl-active", "fl-stale-1", "fl-stale-2"));
        when(setOperations.members("utm:safety:conflict:pair:active-flights"))
                .thenReturn(Set.of("fl-stale-only"));

        RedisConflictStateStore store = new RedisConflictStateStore(
                ConflictTestAssembler.providerOf(redisTemplate), ConflictTestAssembler.providerOf(null), fixedClock);
        store.markOpenAirspaceBreach("fl-active");
        store.markOpenAirspaceBreach("fl-stale-1");
        store.markActivePairFlight("fl-stale-only");

        store.retainOpenAirspaceBreaches(Set.of("fl-active"));
        store.retainActivePairFlights(Set.of("fl-other"));

        verify(setOperations).remove(eq("utm:safety:conflict:airspace:open-breaches"), org.mockito.ArgumentMatchers.any(Object[].class));
        verify(redisTemplate, org.mockito.Mockito.times(3))
                .expire(eq("utm:safety:conflict:airspace:open-breaches"), eq(Duration.ofHours(1)));
        verify(setOperations).remove(eq("utm:safety:conflict:pair:active-flights"), org.mockito.ArgumentMatchers.any(Object[].class));
        verify(redisTemplate).delete("utm:safety:conflict:pair:active-flights");
    }

    @Test
    @DisplayName("Malformed Redis Instant values do not throw and are evicted safely")
    void malformedRedisInstant_isEvictedSafelyWithoutThrowing() {
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-14T08:00:00Z"), ZoneOffset.UTC);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("utm:safety:conflict:pair:fl-1:fl-2:cooldown")).thenReturn("not-an-instant");
        when(valueOperations.get("utm:safety:conflict:pair:fl-1:fl-2:last-conflict")).thenReturn("bad-timestamp");

        RedisConflictStateStore store = new RedisConflictStateStore(
                ConflictTestAssembler.providerOf(redisTemplate), ConflictTestAssembler.providerOf(null), fixedClock);

        assertThat(store.isInResolutionGraceWindow("fl-1::fl-2")).isFalse();
        assertThat(store.getPairLastConflict("fl-1::fl-2")).isNull();
        verify(redisTemplate).delete("utm:safety:conflict:pair:fl-1:fl-2:cooldown");
        verify(redisTemplate).delete("utm:safety:conflict:pair:fl-1:fl-2:last-conflict");
    }

    @Test
    @DisplayName("shouldRecordSnapshot reads throttle state from Redis on cold local map before recording")
    void shouldRecordSnapshot_coldLocalMap_honorsRedisThrottleState() {
        Instant now = Instant.parse("2026-12-14T08:00:00Z");
        Clock fixedClock = Clock.fixed(now, ZoneOffset.UTC);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        String recentJson = "{\"recordedAtMs\":" + (now.toEpochMilli() - 500L) + ",\"severity\":\"HIGH\"}";
        when(valueOperations.get("utm:safety:conflict:snapshot-throttle:conf-redis-1")).thenReturn(recentJson);

        RedisConflictStateStore store = new RedisConflictStateStore(
                ConflictTestAssembler.providerOf(redisTemplate), ConflictTestAssembler.providerOf(null), fixedClock);

        assertThat(store.shouldRecordSnapshot("conf-redis-1", ConflictSeverity.HIGH, false)).isFalse();
        assertThat(store.shouldRecordSnapshot("conf-redis-1", ConflictSeverity.CRITICAL, false)).isTrue();
    }

    @Test
    @DisplayName("Authoritative set mirrors avoid SISMEMBER calls and sync via SMEMBERS at most once per SWR window")
    void setMirrors_useSmemebersWithoutSismemberAndSkipAbsentRemovals() {
        AtomicReference<Instant> nowRef = new AtomicReference<>(Instant.parse("2026-12-16T08:00:00Z"));
        Clock mutableClock = mutableClock(nowRef);
        when(redisTemplate.opsForSet()).thenReturn(setOperations);
        when(setOperations.members("utm:safety:conflict:airspace:open-breaches")).thenReturn(Set.of());
        when(setOperations.members("utm:safety:conflict:pair:active-flights")).thenReturn(Set.of());

        RedisConflictStateStore store = new RedisConflictStateStore(
                ConflictTestAssembler.providerOf(redisTemplate), ConflictTestAssembler.providerOf(null), mutableClock);

        for (int i = 0; i < 10; i++) {
            assertThat(store.hasOpenAirspaceBreach("fl-" + i)).isFalse();
            assertThat(store.hasActivePairFlight("fl-" + i)).isFalse();
            store.clearOpenAirspaceBreach("fl-" + i);
        }
        verify(setOperations, never()).isMember(anyString(), any());
        verify(setOperations, never()).remove(anyString(), any());
        verify(setOperations, times(1)).members("utm:safety:conflict:airspace:open-breaches");
        verify(setOperations, times(1)).members("utm:safety:conflict:pair:active-flights");

        nowRef.set(nowRef.get().plusMillis(2_500L));
        when(setOperations.members("utm:safety:conflict:airspace:open-breaches")).thenReturn(Set.of("fl-remote"));
        assertThat(store.hasOpenAirspaceBreach("fl-remote")).isTrue();
        verify(setOperations, times(2)).members("utm:safety:conflict:airspace:open-breaches");
    }

    @Test
    @DisplayName("Authoritative persistence cache skips per-pair GETs, writes HSET on hit, deletes HDEL on clear, and evicts boundedly")
    @SuppressWarnings("unchecked")
    void persistenceCache_avoidsGetsWritesHashAndDeletesOnZeroHits() {
        Instant now = Instant.parse("2026-12-16T08:00:00Z");
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.entries("utm:safety:conflict:pair:persistence")).thenReturn(Map.of());

        RedisConflictStateStore store = new RedisConflictStateStore(
                ConflictTestAssembler.providerOf(redisTemplate), ConflictTestAssembler.providerOf(null),
                Clock.fixed(now, ZoneOffset.UTC));

        assertThat(store.getPairPersistence("fl-1::fl-2")).isNull();
        assertThat(store.getPairPersistence("fl-3::fl-4")).isNull();
        verify(redisTemplate, never()).opsForValue();
        verify(hashOperations, times(1)).entries("utm:safety:conflict:pair:persistence");

        PersistenceWindowSnapshot hitSnap = new PersistenceWindowSnapshot(
                List.of(new PersistenceSample(now, now, true)), now, now, "fl-1", now, now);
        store.updatePairPersistence("fl-1::fl-2", prev -> hitSnap);
        verify(hashOperations, times(1)).put(eq("utm:safety:conflict:pair:persistence"), eq("fl-1::fl-2"), anyString());

        PersistenceWindowSnapshot clearSnap = new PersistenceWindowSnapshot(
                List.of(new PersistenceSample(now.plusSeconds(1), now.plusSeconds(1), false)),
                now.plusSeconds(1), now.plusSeconds(1), "fl-1", now.plusSeconds(1), now.plusSeconds(1));
        store.updatePairPersistence("fl-1::fl-2", prev -> clearSnap);
        verify(hashOperations, times(1)).delete("utm:safety:conflict:pair:persistence", "fl-1::fl-2");
        assertThat(store.trackedPairPersistenceKeys()).contains("fl-1::fl-2");
    }

    @Test
    @DisplayName("pruneStaleState preserves active persistence windows via bounded eviction instead of clearing all")
    void pruneStaleState_aboveCapacity_evictsBoundedlyWithoutClearingAll() {
        Instant now = Instant.parse("2026-12-16T08:00:00Z");
        RedisConflictStateStore store = new RedisConflictStateStore(
                ConflictTestAssembler.providerOf(null), ConflictTestAssembler.providerOf(null),
                Clock.fixed(now, ZoneOffset.UTC));
        for (int i = 0; i < 1_050; i++) {
            Instant ts = now.minusMillis(1_050L - i);
            PersistenceWindowSnapshot snap = new PersistenceWindowSnapshot(
                    List.of(new PersistenceSample(ts, ts, true)), ts, ts, "a-" + i, ts, ts);
            store.updatePairPersistence("a-" + i + "::b-" + i, prev -> snap);
        }
        Set<String> keepActive = Set.of("a-1049", "b-1049");
        store.pruneStaleState(keepActive, SeparationThresholds.defaults());
        assertThat(store.trackedPairPersistenceSize()).isEqualTo(1_024);
        assertThat(store.getPairPersistence("a-1049::b-1049")).isNotNull();
    }

    @Test
    @DisplayName("cacheLatestTelemetryBatch executes a single Redis script and active partner cache honors TTL and invalidation")
    @SuppressWarnings("unchecked")
    void telemetryBatchAndActivePartnerCache_workAsExpected() {
        AtomicReference<Instant> nowRef = new AtomicReference<>(Instant.parse("2026-12-16T08:00:00Z"));
        RedisConflictStateStore store = new RedisConflictStateStore(
                ConflictTestAssembler.providerOf(redisTemplate), ConflictTestAssembler.providerOf(null), mutableClock(nowRef));

        TelemetryBriefVm t1 = new TelemetryBriefVm("fl-1", "dr-1", 10.77, 106.70, 90.0, 12.0, 90.0);
        TelemetryBriefVm t2 = new TelemetryBriefVm("fl-2", "dr-2", 10.78, 106.71, 90.0, 12.0, 90.0);
        store.cacheLatestTelemetryBatch(Map.of("fl-1", t1, "fl-2", t2), SeparationThresholds.defaults());

        verify(redisTemplate, times(1)).execute(any(RedisScript.class), anyList(), any(Object[].class));
        assertThat(store.getCachedTelemetry("fl-1")).isEqualTo(t1);
        assertThat(store.getCachedTelemetry("fl-2")).isEqualTo(t2);

        ActivePairPartners partners = new ActivePairPartners(Set.of("fl-2"), Set.of("fl-2"));
        store.cacheActivePairPartners("fl-1", partners);
        assertThat(store.getCachedActivePairPartners("fl-1")).isEqualTo(partners);
        nowRef.set(nowRef.get().plusMillis(1_001L));
        assertThat(store.getCachedActivePairPartners("fl-1")).isNull();
        store.cacheActivePairPartners("fl-1", partners);
        store.invalidateActivePairPartners("fl-1");
        assertThat(store.getCachedActivePairPartners("fl-1")).isNull();
    }

    private static Clock mutableClock(AtomicReference<Instant> nowRef) {
        return new Clock() {
            @Override public ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(ZoneId zone) { return this; }
            @Override public Instant instant() { return nowRef.get(); }
        };
    }
}
