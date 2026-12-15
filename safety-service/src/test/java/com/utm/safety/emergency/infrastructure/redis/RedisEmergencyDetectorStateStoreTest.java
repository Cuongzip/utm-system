package com.utm.safety.emergency.infrastructure.redis;

import com.utm.safety.emergency.EmergencyTestAssembler;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.BatteryWindowSnapshot;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.SensorPersistenceSnapshot;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: RedisEmergencyDetectorStateStore")
class RedisEmergencyDetectorStateStoreTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Test
    @DisplayName("Falls back cleanly to in-memory detector state when StringRedisTemplate is unavailable")
    void offlineFallback_tracksSensorPersistenceBatteryAndCooldown() {
        RedisEmergencyDetectorStateStore store = new RedisEmergencyDetectorStateStore(
                EmergencyTestAssembler.providerOf(null), EmergencyTestAssembler.providerOf(null));
        Instant now = Instant.parse("2026-12-14T10:00:00Z");

        SensorPersistenceSnapshot updated = store.updateSensorPersistence("drone-offline",
                prev -> new SensorPersistenceSnapshot(now.getEpochSecond(), 0b11, true, 0, false));
        assertThat(updated.signalWeakLatched()).isTrue();

        BatteryWindowSnapshot window = store.updateBatteryWindow("drone-offline", prev -> {
            BatteryWindowSnapshot base = prev != null ? prev : BatteryWindowSnapshot.empty();
            return new BatteryWindowSnapshot(base.epochSec(), base.soc(), now.getEpochSecond());
        });
        assertThat(window.latestEpochSec()).isEqualTo(now.getEpochSecond());

        assertThat(store.isCooldownActive("drone-offline", "drone-offline:SIGNAL_WEAK", now, 120L)).isFalse();
        store.stampCooldown("drone-offline", "drone-offline:SIGNAL_WEAK", now, 120L);
        assertThat(store.isCooldownActive("drone-offline", "drone-offline:SIGNAL_WEAK", now.plusSeconds(30), 120L)).isTrue();
        assertThat(store.isCooldownActive("drone-offline", "drone-offline:SIGNAL_WEAK", now.plusSeconds(121), 120L)).isFalse();
    }

    @Test
    @DisplayName("Writes detector keys under utm:safety:emergency:detector:{droneId} prefix when Redis is present")
    void redisEnabled_writesUnderExpectedKeyConvention() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        RedisEmergencyDetectorStateStore store = new RedisEmergencyDetectorStateStore(
                EmergencyTestAssembler.providerOf(redisTemplate), EmergencyTestAssembler.providerOf(null));
        Instant now = Instant.parse("2026-12-14T10:00:00Z");

        store.updateSensorPersistence("dr-redis-1",
                prev -> new SensorPersistenceSnapshot(now.getEpochSecond(), 1, false, 0, false));
        store.stampCooldown("dr-redis-1", "dr-redis-1:BATTERY_LOW", now, 120L);

        verify(valueOperations).set(
                eq("utm:safety:emergency:detector:dr-redis-1:persistence"), anyString(), any(Duration.class));
        verify(valueOperations).set(
                eq("utm:safety:emergency:detector:dr-redis-1:cooldown:dr-redis-1:BATTERY_LOW"),
                eq(now.toString()), eq(Duration.ofSeconds(120L)));
    }
}
