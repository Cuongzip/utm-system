package com.utm.safety.conflict.infrastructure.redis;

import com.utm.safety.conflict.ConflictTestAssembler;
import com.utm.safety.conflict.api.viewmodel.client.TelemetryBriefVm;
import com.utm.safety.conflict.domain.model.ConflictSeverity;
import com.utm.safety.conflict.domain.model.SeparationThresholds;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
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
}
