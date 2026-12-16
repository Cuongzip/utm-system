package com.utm.telemetrygw.telemetry.infrastructure.cache;

import com.utm.starter.config.CommonJacksonConfig;
import com.utm.telemetrygw.telemetry.api.viewmodel.TelemetryRecordVm;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("Unit Tests: RedisTelemetryLatestStore")
class RedisTelemetryLatestStoreTest {

    @Test
    @DisplayName("Writes latest drone and flight telemetry to Redis in one atomic Lua batch with 30-minute TTL and reads on local cache miss")
    @SuppressWarnings("unchecked")
    void cacheAndRead_withRedis_writesKeysAndReadsOnLocalMiss() throws Exception {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        ObjectProvider<StringRedisTemplate> redisProvider = mock(ObjectProvider.class);
        when(redisProvider.getIfAvailable()).thenReturn(redisTemplate);

        TelemetryRecordVm vm = new TelemetryRecordVm(
                "rec-1", "drn-1", "flt-1", 10.7769, 106.7009, 85.0, 12.0, 90.0,
                0.0, 0.0, 90.0, 88.5, ZonedDateTime.of(2026, 12, 16, 1, 0, 0, 0, ZoneOffset.UTC));

        RedisTelemetryLatestStore writer = new RedisTelemetryLatestStore(redisProvider, null);
        writer.cacheLatestIfNewer(vm);

        ArgumentCaptor<List<String>> keysCaptor = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);
        String expectedEpochSec = Long.toString(vm.timestamp().toInstant().getEpochSecond());
        verify(redisTemplate).execute(
                any(RedisScript.class),
                keysCaptor.capture(),
                eq("1800"),
                eq("1"),
                payloadCaptor.capture(),
                eq("1"),
                eq(expectedEpochSec),
                eq("0"),
                eq("1"),
                eq(expectedEpochSec),
                eq("0"));
        assertThat(keysCaptor.getValue())
                .containsExactly("utm:telemetry:latest:drone:drn-1", "utm:telemetry:latest:flight:flt-1");
        String serialized = payloadCaptor.getValue();
        assertThat(CommonJacksonConfig.SHARED_MAPPER.readTree(serialized))
                .isEqualTo(CommonJacksonConfig.SHARED_MAPPER.valueToTree(vm));

        when(valueOps.get("utm:telemetry:latest:drone:drn-1")).thenReturn(serialized);
        when(valueOps.get("utm:telemetry:latest:flight:flt-1")).thenReturn(serialized);

        RedisTelemetryLatestStore coldReader = new RedisTelemetryLatestStore(redisProvider, null);
        Optional<TelemetryRecordVm> droneHit = coldReader.getLatestByDroneId("drn-1");
        Optional<TelemetryRecordVm> flightHit = coldReader.getLatestByFlightId("flt-1");

        assertThat(droneHit).isPresent();
        assertThat(droneHit.get().id()).isEqualTo("rec-1");
        assertThat(droneHit.get().droneId()).isEqualTo("drn-1");
        assertThat(droneHit.get().batteryPercentage()).isEqualTo(88.5);
        assertThat(flightHit).isPresent();
        assertThat(flightHit.get().flightId()).isEqualTo("flt-1");
    }

    @Test
    @DisplayName("Falls back cleanly to in-memory cache when StringRedisTemplate is unavailable or throws")
    @SuppressWarnings("unchecked")
    void cacheAndRead_withoutRedisOrOnRedisError_usesInMemoryFallback() {
        StringRedisTemplate brokenRedis = mock(StringRedisTemplate.class);
        when(brokenRedis.execute(any(RedisScript.class), anyList(), any(Object[].class)))
                .thenThrow(new RuntimeException("Redis down"));
        when(brokenRedis.opsForValue()).thenThrow(new RuntimeException("Redis down"));
        ObjectProvider<StringRedisTemplate> redisProvider = mock(ObjectProvider.class);
        when(redisProvider.getIfAvailable()).thenReturn(brokenRedis);

        TelemetryRecordVm vm = new TelemetryRecordVm(
                "rec-2", "drn-2", "flt-2", 10.78, 106.71, 60.0, 10.0, 180.0,
                0.0, 0.0, 180.0, 75.0, ZonedDateTime.now(ZoneOffset.UTC));

        RedisTelemetryLatestStore store = new RedisTelemetryLatestStore(redisProvider, null);
        store.cacheLatestIfNewer(vm);

        assertThat(store.getLatestByDroneId("drn-2")).containsSame(vm);
        assertThat(store.getLatestByFlightId("flt-2")).containsSame(vm);
        assertThat(store.getLatestByDroneId("missing-drone")).isEmpty();

        RedisTelemetryLatestStore memoryOnly = new RedisTelemetryLatestStore(null, null);
        memoryOnly.cacheLatestIfNewer(vm);
        assertThat(memoryOnly.getLatestByDroneId("drn-2")).containsSame(vm);
    }
}
