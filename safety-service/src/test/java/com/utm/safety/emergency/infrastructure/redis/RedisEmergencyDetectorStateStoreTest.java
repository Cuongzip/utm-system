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

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: RedisEmergencyDetectorStateStore")
@SuppressWarnings("unchecked")
class RedisEmergencyDetectorStateStoreTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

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

    @Test
    @DisplayName("Falls back cleanly to in-memory detector state when StringRedisTemplate is unavailable")
    void offlineFallback_tracksSensorPersistenceBatteryAndCooldown() {
        RedisEmergencyDetectorStateStore store = new RedisEmergencyDetectorStateStore(
                EmergencyTestAssembler.providerOf(null), EmergencyTestAssembler.providerOf(null),
                Clock.systemUTC(), RedisEmergencyDetectorStateStore.DEFAULT_BATTERY_CHECKPOINT_INTERVAL_MS);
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
                EmergencyTestAssembler.providerOf(redisTemplate), EmergencyTestAssembler.providerOf(null),
                Clock.systemUTC(), RedisEmergencyDetectorStateStore.DEFAULT_BATTERY_CHECKPOINT_INTERVAL_MS);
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

    @Test
    @DisplayName("Skips Redis persistence writes on steady clean state and flushes immediately on change or clear")
    void sensorPersistence_dirtyFlagsSteadyCleanAndFlushesTransitions() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        Instant base = Instant.parse("2026-12-16T08:00:00Z");
        RedisEmergencyDetectorStateStore store = new RedisEmergencyDetectorStateStore(
                EmergencyTestAssembler.providerOf(redisTemplate), EmergencyTestAssembler.providerOf(null),
                Clock.fixed(base, ZoneOffset.UTC), 2_000L);

        for (int i = 0; i < 20; i++) {
            long sec = base.plusSeconds(i).getEpochSecond();
            store.updateSensorPersistence("dr-clean", prev -> new SensorPersistenceSnapshot(sec, 0, false, 0, false));
        }
        verify(valueOperations, never()).set(
                eq(RedisEmergencyDetectorStateStore.persistenceKey("dr-clean")), anyString(), any(Duration.class));

        store.updateSensorPersistence("dr-clean",
                prev -> new SensorPersistenceSnapshot(base.plusSeconds(21).getEpochSecond(), 1, false, 0, false));
        store.updateSensorPersistence("dr-clean",
                prev -> new SensorPersistenceSnapshot(base.plusSeconds(22).getEpochSecond(), 1, false, 0, false));
        store.updateSensorPersistence("dr-clean",
                prev -> new SensorPersistenceSnapshot(base.plusSeconds(23).getEpochSecond(), 0, false, 0, false));

        verify(valueOperations, times(2)).set(
                eq(RedisEmergencyDetectorStateStore.persistenceKey("dr-clean")), anyString(), any(Duration.class));
    }

    @Test
    @DisplayName("Debounces battery ring checkpoints within interval and flushes on first sample, interval, anomaly, and cooldown")
    void batteryRing_debouncesAndFlushesOnTransitions() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        Instant base = Instant.parse("2026-12-16T08:00:00Z");
        MutableClock clock = new MutableClock(base);
        RedisEmergencyDetectorStateStore store = new RedisEmergencyDetectorStateStore(
                EmergencyTestAssembler.providerOf(redisTemplate), EmergencyTestAssembler.providerOf(null),
                clock, 2_000L);
        String key = RedisEmergencyDetectorStateStore.batteryKey("dr-bat");

        store.updateBatteryRing("dr-bat", ring -> {
            ring.recordSample(base.getEpochSecond(), 90.0, 60L);
            return false;
        }, Boolean::booleanValue);
        verify(valueOperations, times(1)).set(eq(key), anyString(), any(Duration.class));

        for (int i = 1; i <= 5; i++) {
            clock.advanceMillis(300L);
            long sec = base.plusSeconds(i).getEpochSecond();
            double soc = 90.0 - i * 0.1;
            store.updateBatteryRing("dr-bat", ring -> {
                ring.recordSample(sec, soc, 60L);
                return false;
            }, Boolean::booleanValue);
        }
        verify(valueOperations, times(1)).set(eq(key), anyString(), any(Duration.class));

        clock.advanceMillis(500L);
        store.updateBatteryRing("dr-bat", ring -> {
            ring.recordSample(base.plusSeconds(6).getEpochSecond(), 89.0, 60L);
            return false;
        }, Boolean::booleanValue);
        verify(valueOperations, times(2)).set(eq(key), anyString(), any(Duration.class));

        clock.advanceMillis(100L);
        store.updateBatteryRing("dr-bat", ring -> {
            ring.recordSample(base.plusSeconds(7).getEpochSecond(), 85.0, 60L);
            return true;
        }, Boolean::booleanValue);
        verify(valueOperations, times(3)).set(eq(key), anyString(), any(Duration.class));

        clearInvocations(valueOperations);
        clock.advanceMillis(100L);
        store.updateBatteryRing("dr-bat", ring -> {
            ring.recordSample(base.plusSeconds(8).getEpochSecond(), 84.5, 60L);
            return false;
        }, Boolean::booleanValue);
        verify(valueOperations, never()).set(eq(key), anyString(), any(Duration.class));

        store.stampCooldown("dr-bat", "dr-bat:BATTERY_LOW", base.plusSeconds(8), 120L);
        verify(valueOperations, times(1)).set(eq(key), anyString(), any(Duration.class));
    }

    @Test
    @DisplayName("Does not hold ConcurrentHashMap compute lock across blocking Redis preload I/O")
    void updateBatteryRing_doesNotHoldMapLockDuringRedisPreload() throws Exception {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        CountDownLatch enteredRedisGet = new CountDownLatch(1);
        CountDownLatch releaseRedisGet = new CountDownLatch(1);
        when(valueOperations.get(RedisEmergencyDetectorStateStore.batteryKey("dr-slow"))).thenAnswer(inv -> {
            enteredRedisGet.countDown();
            releaseRedisGet.await(5, TimeUnit.SECONDS);
            return null;
        });

        RedisEmergencyDetectorStateStore store = new RedisEmergencyDetectorStateStore(
                EmergencyTestAssembler.providerOf(redisTemplate), EmergencyTestAssembler.providerOf(null),
                Clock.systemUTC(), 2_000L);
        long sec = Instant.parse("2026-12-16T08:00:00Z").getEpochSecond();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> slow = pool.submit(() -> store.updateBatteryRing("dr-slow", ring -> {
                ring.recordSample(sec, 88.0, 60L);
                return true;
            }, ignored -> false));
            assertThat(enteredRedisGet.await(3, TimeUnit.SECONDS)).isTrue();

            Future<Boolean> fast = pool.submit(() -> store.updateBatteryRing("dr-fast", ring -> {
                ring.recordSample(sec, 91.0, 60L);
                return true;
            }, ignored -> false));
            assertThat(fast.get(2, TimeUnit.SECONDS)).isTrue();

            releaseRedisGet.countDown();
            assertThat(slow.get(2, TimeUnit.SECONDS)).isTrue();
        } finally {
            releaseRedisGet.countDown();
            pool.shutdownNow();
        }
    }
}
