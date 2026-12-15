package com.utm.flightops.flight.infrastructure.redis;

import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.AltitudeOverrideState;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.BreachHysteresisState;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.ConformanceFlightState;
import com.utm.flightops.flight.infrastructure.config.OptionalBeanProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: RedisConformanceStateStore")
class RedisConformanceStateStoreTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private HashOperations<String, Object, Object> hashOps;

    @Mock
    private SetOperations<String, String> setOps;

    @Mock
    private ValueOperations<String, String> valueOps;

    @Test
    @DisplayName("Authoritative Redis miss evicts stale local fallback and trackedFlightIds and returns empty state")
    void getState_authoritativeRedisMiss_evictsStaleLocalFallbackAndTrackedFlightIds() {
        String stateKey = RedisConformanceStateStore.STATE_KEY_PREFIX + "flt-stale";
        String emergencyKey = RedisConformanceStateStore.EMERGENCY_KEY_PREFIX + "flt-stale";
        when(redisTemplate.opsForHash()).thenReturn(hashOps);
        when(redisTemplate.opsForSet()).thenReturn(setOps);

        RedisConformanceStateStore store = RedisConformanceStateStore.createForTest(
                OptionalBeanProvider.of(redisTemplate), CommonJacksonConfig.SHARED_MAPPER);

        store.recordCommandedAltitudeOverride("flt-stale", 140.0);
        store.putLastKnownBatteryPct("flt-stale", 64.0);

        when(hashOps.entries(stateKey)).thenReturn(Map.of());
        when(setOps.members(emergencyKey)).thenReturn(Set.of());

        ConformanceFlightState state = store.getState("flt-stale");

        assertThat(state.hasNoState()).isTrue();
        assertThat(state.altitudeOverride()).isNull();
        assertThat(state.lastKnownBatteryPct()).isNull();

        when(hashOps.entries(stateKey)).thenThrow(new RuntimeException("Redis temporarily unavailable"));
        ConformanceFlightState afterOutage = store.getState("flt-stale");
        assertThat(afterOutage.hasNoState()).isTrue();

        store.retainOnlyActiveFlights(Set.of());
        verify(redisTemplate, never()).delete(stateKey);
        verify(redisTemplate, never()).delete(emergencyKey);
    }

    @Test
    @DisplayName("Falls back to local cache when Redis throws an exception")
    void getState_redisThrowsException_fallsBackToLocalCache() {
        String stateKey = RedisConformanceStateStore.STATE_KEY_PREFIX + "flt-err";
        when(redisTemplate.opsForHash()).thenReturn(hashOps);

        RedisConformanceStateStore store = RedisConformanceStateStore.createForTest(
                OptionalBeanProvider.of(redisTemplate), CommonJacksonConfig.SHARED_MAPPER);

        store.recordCommandedAltitudeOverride("flt-err", 125.0);
        store.putLastKnownBatteryPct("flt-err", 55.5);

        when(hashOps.entries(stateKey)).thenThrow(new RuntimeException("Connection refused"));
        when(hashOps.get(stateKey, ConformanceStateCodec.FIELD_ALTITUDE_OVERRIDE))
                .thenThrow(new RuntimeException("Connection refused"));

        ConformanceFlightState state = store.getState("flt-err");
        assertThat(state.altitudeOverride()).isEqualTo(new AltitudeOverrideState(125.0, null));
        assertThat(state.lastKnownBatteryPct()).isEqualTo(55.5);
        assertThat(store.getAltitudeOverride("flt-err")).isEqualTo(new AltitudeOverrideState(125.0, null));
    }

    @Test
    @DisplayName("Independent per-field Hash updates never read or overwrite unrelated conformance fields")
    void perFieldHashUpdates_preserveUnrelatedFieldsAcrossWriters() {
        String stateKey = RedisConformanceStateStore.STATE_KEY_PREFIX + "flt-hash";
        String emergencyKey = RedisConformanceStateStore.EMERGENCY_KEY_PREFIX + "flt-hash";
        Map<Object, Object> backingHash = new ConcurrentHashMap<>();
        Set<String> backingSet = ConcurrentHashMap.newKeySet();

        when(redisTemplate.opsForHash()).thenReturn(hashOps);
        when(redisTemplate.opsForSet()).thenReturn(setOps);
        doAnswer(inv -> {
            backingHash.put(inv.getArgument(1), inv.getArgument(2));
            return null;
        }).when(hashOps).put(eq(stateKey), any(), any());
        doAnswer(inv -> {
            Map<Object, Object> map = inv.getArgument(1);
            backingHash.putAll(map);
            return null;
        }).when(hashOps).putAll(eq(stateKey), any(Map.class));
        when(hashOps.delete(eq(stateKey), any(Object[].class))).thenAnswer(inv -> {
            long removed = 0L;
            Object[] args = inv.getArguments();
            for (int i = 1; i < args.length; i++) {
                if (backingHash.remove(args[i]) != null) {
                    removed++;
                }
            }
            return removed;
        });
        when(hashOps.get(eq(stateKey), any())).thenAnswer(inv -> backingHash.get(inv.getArgument(1)));
        when(hashOps.entries(stateKey)).thenAnswer(inv -> Map.copyOf(backingHash));
        when(setOps.members(emergencyKey)).thenAnswer(inv -> Set.copyOf(backingSet));

        RedisConformanceStateStore storeA = RedisConformanceStateStore.createForTest(
                OptionalBeanProvider.of(redisTemplate), CommonJacksonConfig.SHARED_MAPPER);
        RedisConformanceStateStore storeB = RedisConformanceStateStore.createForTest(
                OptionalBeanProvider.of(redisTemplate), CommonJacksonConfig.SHARED_MAPPER);

        List<List<Double>> corridor = List.of(
                List.of(106.70, 10.77, 100.0),
                List.of(106.71, 10.78, 0.0));
        Instant graceUntil = Instant.parse("2026-12-14T10:00:00Z");

        storeA.recordContingencyCorridor("flt-hash", corridor, graceUntil);
        storeA.recordCommandedAltitudeOverride("flt-hash", 115.0);

        storeB.putLastKnownBatteryPct("flt-hash", 68.5);
        storeB.putBreachHysteresis("flt-hash", new BreachHysteresisState(true, false));

        verify(hashOps, never()).entries(stateKey);
        assertThat(storeB.getAltitudeOverride("flt-hash")).isEqualTo(new AltitudeOverrideState(115.0, null));
        assertThat(storeA.getLastKnownBatteryPct("flt-hash")).isEqualTo(68.5);

        ConformanceFlightState combined = storeB.getState("flt-hash");
        assertThat(combined.contingencyCorridor()).isEqualTo(corridor);
        assertThat(combined.contingencyTransitionGraceUntil()).isEqualTo(graceUntil);
        assertThat(combined.altitudeOverride()).isEqualTo(new AltitudeOverrideState(115.0, null));
        assertThat(combined.lastKnownBatteryPct()).isEqualTo(68.5);
        assertThat(combined.breachHysteresis()).isEqualTo(new BreachHysteresisState(true, false));
        verify(redisTemplate, times(4)).expire(stateKey, Duration.ofHours(24));
    }

    @Test
    @DisplayName("markEmergencyReported uses atomic Redis SADD with TTL and cleans up keys on clearFlightState")
    void markEmergencyReported_usesAtomicRedisSetAddAndCleansUpKeys() {
        String stateKey = RedisConformanceStateStore.STATE_KEY_PREFIX + "flt-emg";
        String emergencyKey = RedisConformanceStateStore.EMERGENCY_KEY_PREFIX + "flt-emg";
        String lockKey = RedisConformanceStateStore.LANDING_LOCK_KEY_PREFIX + "flt-emg";
        when(redisTemplate.opsForSet()).thenReturn(setOps);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(setOps.add(emergencyKey, "geofence_breach")).thenReturn(1L, 0L);
        when(valueOps.setIfAbsent(eq(lockKey), eq("1"), eq(Duration.ofSeconds(30)))).thenReturn(true);

        RedisConformanceStateStore store = RedisConformanceStateStore.createForTest(
                OptionalBeanProvider.of(redisTemplate), CommonJacksonConfig.SHARED_MAPPER);

        assertThat(store.markEmergencyReported("flt-emg", "geofence_breach")).isTrue();
        assertThat(store.markEmergencyReported("flt-emg", "geofence_breach")).isFalse();
        verify(redisTemplate, times(2)).expire(emergencyKey, Duration.ofHours(24));

        assertThat(store.tryAcquireLandingLock("flt-emg")).isTrue();
        store.clearFlightState("flt-emg");

        verify(redisTemplate).delete(stateKey);
        verify(redisTemplate).delete(emergencyKey);
        verify(redisTemplate).delete(lockKey);
    }

    @Test
    @DisplayName("recordOrGetExternalTouchdownSince uses HSETNX and handles expiry between putIfAbsent and get")
    void recordOrGetExternalTouchdownSince_usesAtomicPutIfAbsentAndHandlesMidflightExpiry() {
        String stateKey = RedisConformanceStateStore.STATE_KEY_PREFIX + "flt-td";
        when(redisTemplate.opsForHash()).thenReturn(hashOps);

        Instant t1 = Instant.parse("2026-12-14T10:00:00Z");
        Instant t2 = Instant.parse("2026-12-14T10:00:02Z");
        Instant t3 = Instant.parse("2026-12-14T10:00:05Z");

        when(hashOps.putIfAbsent(stateKey, ConformanceStateCodec.FIELD_EXTERNAL_TOUCHDOWN_SINCE, t1.toString()))
                .thenReturn(true);
        when(hashOps.putIfAbsent(stateKey, ConformanceStateCodec.FIELD_EXTERNAL_TOUCHDOWN_SINCE, t2.toString()))
                .thenReturn(false);
        when(hashOps.get(stateKey, ConformanceStateCodec.FIELD_EXTERNAL_TOUCHDOWN_SINCE))
                .thenReturn(t1.toString());

        RedisConformanceStateStore store = RedisConformanceStateStore.createForTest(
                OptionalBeanProvider.of(redisTemplate), CommonJacksonConfig.SHARED_MAPPER);

        assertThat(store.recordOrGetExternalTouchdownSince("flt-td", t1)).isEqualTo(t1);
        assertThat(store.recordOrGetExternalTouchdownSince("flt-td", t2)).isEqualTo(t1);

        when(hashOps.putIfAbsent(stateKey, ConformanceStateCodec.FIELD_EXTERNAL_TOUCHDOWN_SINCE, t3.toString()))
                .thenReturn(false, true);
        when(hashOps.get(stateKey, ConformanceStateCodec.FIELD_EXTERNAL_TOUCHDOWN_SINCE))
                .thenReturn(null);

        assertThat(store.recordOrGetExternalTouchdownSince("flt-td", t3)).isEqualTo(t3);
        verify(redisTemplate, times(2)).expire(stateKey, Duration.ofHours(24));
    }

    @Test
    @DisplayName("Serialized ConformanceFlightState JSON does not emit an empty property")
    void serializedConformanceFlightState_doesNotEmitEmptyProperty() throws Exception {
        ConformanceFlightState state = ConformanceFlightState.empty()
                .withLastKnownBatteryPct(80.0)
                .withReportedEmergency("battery_low");

        String json = CommonJacksonConfig.SHARED_MAPPER.writeValueAsString(state);

        assertThat(json).doesNotContain("\"empty\"");
        assertThat(json).contains("\"lastKnownBatteryPct\":80.0");
        assertThat(json).contains("\"reportedEmergencyTypes\"");
    }

    @Test
    @DisplayName("Offline in-memory fallback handles concurrent updates atomically and evicts inactive flights")
    void inMemoryFallbackMode_handlesConcurrentUpdatesAtomicallyAndEvictsInactiveFlights() throws Exception {
        RedisConformanceStateStore store = RedisConformanceStateStore.inMemory();
        Instant graceUntil = Instant.now().plusSeconds(15);
        List<List<Double>> corridor = List.of(
                List.of(106.70, 10.77, 100.0),
                List.of(106.71, 10.78, 0.0));

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<Boolean> emergency1 = pool.submit(() -> {
                ready.countDown();
                start.await();
                store.recordCommandedAltitudeOverride("flt-2", 130.0);
                return store.markEmergencyReported("flt-2", "battery_low");
            });
            Future<Boolean> emergency2 = pool.submit(() -> {
                ready.countDown();
                start.await();
                store.recordContingencyCorridor("flt-2", corridor, graceUntil);
                return store.markEmergencyReported("flt-2", "battery_low");
            });
            ready.await();
            start.countDown();
            assertThat(List.of(emergency1.get(), emergency2.get())).containsExactlyInAnyOrder(true, false);
        } finally {
            pool.shutdownNow();
        }

        store.putBreachHysteresis("flt-2", new BreachHysteresisState(true, false));
        store.putLastKnownBatteryPct("flt-2", 77.5);
        store.markAirborne("flt-2");
        Instant td1 = Instant.parse("2026-12-14T10:01:00Z");
        Instant td2 = Instant.parse("2026-12-14T10:01:03Z");
        assertThat(store.recordOrGetExternalTouchdownSince("flt-2", td1)).isEqualTo(td1);
        assertThat(store.recordOrGetExternalTouchdownSince("flt-2", td2)).isEqualTo(td1);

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
        assertThat(store.getState("flt-2").hasNoState()).isTrue();
    }
}
