package com.utm.conflict.infrastructure.redis;

import com.utm.conflict.ConflictTestAssembler;
import com.utm.conflict.api.viewmodel.client.TelemetryBriefVm;
import com.utm.conflict.domain.model.ConflictSeverity;
import com.utm.conflict.domain.model.SeparationThresholds;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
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
    }
}
