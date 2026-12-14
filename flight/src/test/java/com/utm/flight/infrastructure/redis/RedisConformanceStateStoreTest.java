package com.utm.flight.infrastructure.redis;

import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.flight.domain.model.ConformanceStateModels.BreachHysteresisState;
import com.utm.flight.domain.model.ConformanceStateModels.ConformanceFlightState;
import com.utm.flight.infrastructure.config.OptionalBeanProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: RedisConformanceStateStore")
class RedisConformanceStateStoreTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOps;

    @Test
    @DisplayName("Persists conformance state JSON to Redis with 24h TTL and acquires SETNX landing locks")
    void redisBackedMode_persistsJsonStateAndUsesSetnxLocks() throws Exception {
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(RedisConformanceStateStore.STATE_KEY_PREFIX + "flt-1")).thenReturn(null);
        when(valueOps.setIfAbsent(eq(RedisConformanceStateStore.LANDING_LOCK_KEY_PREFIX + "flt-1"), eq("1"), any(Duration.class)))
                .thenReturn(true);

        RedisConformanceStateStore store = RedisConformanceStateStore.createForTest(
                OptionalBeanProvider.of(redisTemplate), CommonJacksonConfig.SHARED_MAPPER);

        assertThat(store.markEmergencyReported("flt-1", "geofence_breach")).isTrue();
        ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);
        verify(valueOps).set(eq(RedisConformanceStateStore.STATE_KEY_PREFIX + "flt-1"), payloadCaptor.capture(), eq(Duration.ofHours(24)));

        ConformanceFlightState decoded = CommonJacksonConfig.SHARED_MAPPER.readValue(
                payloadCaptor.getValue(), ConformanceFlightState.class);
        assertThat(decoded.reportedEmergencyTypes()).contains("geofence_breach");

        when(valueOps.get(RedisConformanceStateStore.STATE_KEY_PREFIX + "flt-1")).thenReturn(payloadCaptor.getValue());
        assertThat(store.markEmergencyReported("flt-1", "geofence_breach")).isFalse();

        assertThat(store.tryAcquireLandingLock("flt-1")).isTrue();
        store.releaseLandingLock("flt-1");
        verify(redisTemplate).delete(RedisConformanceStateStore.LANDING_LOCK_KEY_PREFIX + "flt-1");
    }

    @Test
    @DisplayName("Operates seamlessly in offline in-memory fallback mode when StringRedisTemplate is absent")
    void inMemoryFallbackMode_tracksAllConformanceStateAndEvictsInactiveFlights() {
        RedisConformanceStateStore store = RedisConformanceStateStore.inMemory();
        Instant graceUntil = Instant.now().plusSeconds(15);
        List<List<Double>> corridor = List.of(
                List.of(106.70, 10.77, 100.0),
                List.of(106.71, 10.78, 0.0));

        store.recordCommandedAltitudeOverride("flt-2", 130.0);
        store.recordContingencyCorridor("flt-2", corridor, graceUntil);
        store.putBreachHysteresis("flt-2", new BreachHysteresisState(true, false));
        store.putLastKnownBatteryPct("flt-2", 77.5);
        store.markAirborne("flt-2");

        assertThat(store.getAltitudeOverride("flt-2").targetAltitudeM()).isEqualTo(130.0);
        assertThat(store.getContingencyCorridor("flt-2")).hasSize(2);
        assertThat(store.getContingencyTransitionGraceUntil("flt-2")).isEqualTo(graceUntil);
        assertThat(store.getBreachHysteresis("flt-2").lateralBreached()).isTrue();
        assertThat(store.getLastKnownBatteryPct("flt-2")).isEqualTo(77.5);
        assertThat(store.isAirborneObserved("flt-2")).isTrue();
        assertThat(store.tryAcquireLandingLock("flt-2")).isTrue();
        assertThat(store.tryAcquireLandingLock("flt-2")).isFalse();
        store.releaseLandingLock("flt-2");

        store.retainOnlyActiveFlights(Set.of("flt-other"));
        assertThat(store.getState("flt-2").isEmpty()).isTrue();
    }
}
