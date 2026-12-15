package com.utm.intelligence.foresight.infrastructure.redis;

import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.ActiveManeuverOverride;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.AutoResolutionRecord;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.CachedAiIntent;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.ManeuverOption;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("Unit Tests: RedisForesightStateStore Keying & Offline Fallback")
class RedisForesightStateStoreTest {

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
    @DisplayName("Redis-backed store writes under utm:safety:foresight:* keys and hydrates across instances")
    @SuppressWarnings("unchecked")
    void redisBackedStore_writesCanonicalKeysAndHydratesFreshInstance() {
        Map<String, String> backing = new HashMap<>();
        StringRedisTemplate template = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(template.opsForValue()).thenReturn(ops);
        doAnswer(inv -> {
            backing.put(inv.getArgument(0), inv.getArgument(1));
            return null;
        }).when(ops).set(anyString(), anyString(), any(Duration.class));
        when(ops.get(anyString())).thenAnswer(inv -> backing.get(inv.getArgument(0)));
        when(template.delete(anyString())).thenAnswer(inv -> backing.remove(inv.getArgument(0)) != null);

        ObjectProvider<StringRedisTemplate> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(template);

        RedisForesightStateStore writer = new RedisForesightStateStore(provider, null);
        ActiveManeuverOverride ov = new ActiveManeuverOverride(
                "altitude", 75.0, null, null, null, null, List.of(),
                System.currentTimeMillis() + 60_000L, 110.0, System.currentTimeMillis());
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

        assertThat(backing).containsKeys(
                "utm:safety:foresight:override:flight:flt-7",
                "utm:safety:foresight:cooldown:pc-a::b",
                "utm:safety:foresight:ai_intent:pc-a::b",
                "utm:safety:foresight:last_auto_resolution");

        RedisForesightStateStore reader = new RedisForesightStateStore(provider, null);
        assertThat(reader.getManeuverOverride("flight:flt-7")).isEqualTo(ov);
        assertThat(reader.isConflictInCooldown("pc-a::b", 110_000L, 30_000L)).isTrue();
        assertThat(reader.getCachedAiIntent("pc-a::b")).isEqualTo(intent);
        assertThat(reader.getLastAutoResolution()).isEqualTo(autoRec);
    }
}
