package com.utm.safety.benchmark;

import com.utm.contracts.ais.AdsbLiveSnapshot;
import com.utm.contracts.ais.AdsbLiveSnapshot.AdsbAircraftSnapshot;
import com.utm.contracts.ais.AisRedisKeys;
import com.utm.contracts.ais.AisSnapshotEnvelope;
import com.utm.contracts.ais.MetarFeedSnapshot;
import com.utm.contracts.ais.MetarFeedSnapshot.MetarStationSnapshot;
import com.utm.safety.emergency.api.viewmodel.client.TelemetryStreamVm;
import com.utm.safety.emergency.application.EmergencyIncidentService;
import com.utm.safety.emergency.application.TelemetryAnomalyDetectionUseCase;
import com.utm.safety.emergency.domain.policy.TelemetryAnomalyDetector;
import com.utm.safety.emergency.infrastructure.redis.RedisEmergencyDetectorStateStore;
import com.utm.safety.foresight.api.viewmodel.client.AirspaceCheckPathClientVm;
import com.utm.safety.foresight.api.viewmodel.client.FlightClientVm;
import com.utm.safety.foresight.api.viewmodel.client.GeoJsonRouteVm;
import com.utm.safety.foresight.api.viewmodel.client.TelemetryClientVm;
import com.utm.safety.foresight.application.ForesightAirspaceSafetyAdapter;
import com.utm.safety.foresight.application.ForesightStateGatherer;
import com.utm.safety.foresight.application.port.ForesightInteropPort;
import com.utm.safety.foresight.domain.DynamicUncertaintyModel;
import com.utm.safety.foresight.domain.HorizontalCpaEstimator;
import com.utm.safety.foresight.domain.LateralBypassPlanner;
import com.utm.safety.foresight.domain.LocalAStarPathfinder;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.AgentState;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.GeoPoint;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.RestrictedZone;
import com.utm.safety.foresight.infrastructure.redis.RedisForesightAisReader;
import com.utm.safety.foresight.infrastructure.redis.RedisForesightStateStore;
import com.utm.starter.benchmark.HttpCallCounter;
import com.utm.starter.benchmark.RedisCommandCounter;
import com.utm.starter.config.CommonJacksonConfig;
import io.lettuce.core.AbstractRedisClient;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("I/O Benchmark: safety-service Foresight & Emergency Redis/HTTP Wire Calls")
@EnabledIfSystemProperty(named = "benchmark.run", matches = "true")
class ForesightAndEmergencyIoBenchmarkTest {

    private static final Instant NOW = Instant.parse("2026-12-16T08:00:00Z");

    private static GenericContainer<?> redis;
    private static LettuceConnectionFactory connectionFactory;
    private static StringRedisTemplate redisTemplate;
    private static RedisCommandCounter redisCounter;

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

    @BeforeAll
    static void startRedis() {
        redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);
        redis.start();
        redisCounter = new RedisCommandCounter();
        RedisStandaloneConfiguration cfg = new RedisStandaloneConfiguration(redis.getHost(), redis.getMappedPort(6379));
        connectionFactory = new LettuceConnectionFactory(cfg);
        connectionFactory.afterPropertiesSet();
        redisCounter.attachTo((AbstractRedisClient) connectionFactory.getRequiredNativeClient());
        redisTemplate = new StringRedisTemplate(connectionFactory);
        redisTemplate.afterPropertiesSet();
        redisTemplate.execute(conn -> conn.ping(), true);
        if (redisCounter.totalCommands() == 0) {
            throw new IllegalStateException("RedisCommandCounter failed to observe PING");
        }
    }

    @AfterAll
    static void stopRedis() {
        if (connectionFactory != null) {
            connectionFactory.destroy();
        }
        if (redis != null) {
            redis.stop();
        }
    }

    @Test
    void measureForesightAndEmergencyIo() throws Exception {
        ObjectProvider<StringRedisTemplate> redisProvider = providerOf(StringRedisTemplate.class, redisTemplate);
        HttpCallCounter httpCounter = new HttpCallCounter();
        MutableClock clock = new MutableClock(NOW);

        int n = 100;
        List<FlightClientVm> flights = new ArrayList<>(n);
        List<TelemetryClientVm> telemetries = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            String fid = String.format("flight-%03d", i);
            double lat = 10.72 + (i % 10) * 0.01;
            double lon = 106.65 + (i / 10) * 0.01;
            GeoJsonRouteVm route = new GeoJsonRouteVm("LineString", List.of(
                    List.of(lon, lat, 60.0), List.of(lon + 0.02, lat + 0.02, 60.0)));
            flights.add(new FlightClientVm(fid, "FL-" + i, "drone-" + i, "h1", "h2", "active", 60.0, 120.0, route));
            telemetries.add(new TelemetryClientVm(fid, "drone-" + i, lat, lon, 60.0, 14.0, 45.0, 0.0, "AUTO", 88.0));
        }

        ForesightInteropPort interop = mock(ForesightInteropPort.class);
        when(interop.getFlights(any(), any())).thenAnswer(inv -> {
            httpCounter.record("GET", "/api/v1/flights");
            return flights;
        });
        when(interop.getActiveTelemetry()).thenAnswer(inv -> {
            httpCounter.record("GET", "/api/v1/telemetry/active");
            return telemetries;
        });
        when(interop.getAdsbAircraft()).thenAnswer(inv -> {
            httpCounter.record("GET", "/api/v1/adsb/aircraft");
            return List.of();
        });
        when(interop.checkAirspacePath(anyList())).thenAnswer(inv -> {
            httpCounter.record("POST", "/api/v1/airspace/check-path");
            return Optional.of(new AirspaceCheckPathClientVm(false, List.of()));
        });

        RedisForesightStateStore foresightStore = new RedisForesightStateStore(redisProvider, null, clock);
        ForesightStateGatherer gatherer = new ForesightStateGatherer(
                interop, foresightStore, new HorizontalCpaEstimator(DynamicUncertaintyModel.defaultModel()), clock);

        redisCounter.reset();
        httpCounter.reset();
        long t0 = System.nanoTime();
        List<AgentState> states = gatherer.gatherNowState();
        double gatherColdMs = (System.nanoTime() - t0) / 1_000_000.0;
        RedisCommandCounter.Snapshot gatherColdRedis = redisCounter.snapshot();
        HttpCallCounter.Snapshot gatherColdHttp = httpCounter.snapshot();

        assertThat(states).hasSize(n);
        assertThat(gatherColdRedis.totalCommands()).isLessThanOrEqualTo(5L);
        assertThat(gatherColdRedis.countOf("GET")).isLessThanOrEqualTo(1L);
        System.out.printf(Locale.US,
                "[IO-BENCH] safety-service ForesightStateGatherer(N=100, cold) => %.3f ms, redis=%s, http=%s%n",
                gatherColdMs, gatherColdRedis.formatSummary(), gatherColdHttp.formatSummary());

        clock.advanceMillis(500L);
        redisCounter.reset();
        long t0Warm = System.nanoTime();
        gatherer.gatherNowState();
        double gatherWarmMs = (System.nanoTime() - t0Warm) / 1_000_000.0;
        RedisCommandCounter.Snapshot gatherWarmRedis = redisCounter.snapshot();
        assertThat(gatherWarmRedis.countOf("GET")).isZero();
        assertThat(gatherWarmRedis.totalCommands()).isLessThanOrEqualTo(2L);
        System.out.printf(Locale.US,
                "[IO-BENCH] safety-service ForesightStateGatherer(N=100, warm) => %.3f ms, redis=%s%n",
                gatherWarmMs, gatherWarmRedis.formatSummary());

        AisSnapshotEnvelope<AdsbLiveSnapshot> adsbEnv = AisSnapshotEnvelope.fresh(
                new AdsbLiveSnapshot(1, NOW, List.of(
                        new AdsbAircraftSnapshot("ABC123", "VN100", 10.78, 106.71, 300.0, null, false))),
                NOW, Duration.ofSeconds(60), "adsb-test");
        AisSnapshotEnvelope<MetarFeedSnapshot> metarEnv = AisSnapshotEnvelope.fresh(
                new MetarFeedSnapshot(1, NOW, List.of(
                        new MetarStationSnapshot("VVTS", "Tan Son Nhat", 10.818, 106.652, 4.5, 6.0, 120, "VFR"))),
                NOW, Duration.ofSeconds(60), "metar-test");
        redisTemplate.opsForValue().set(AisRedisKeys.ADSB_LIVE, CommonJacksonConfig.SHARED_MAPPER.writeValueAsString(adsbEnv));
        redisTemplate.opsForValue().set(AisRedisKeys.WEATHER_METAR, CommonJacksonConfig.SHARED_MAPPER.writeValueAsString(metarEnv));
        RedisForesightAisReader aisReader = new RedisForesightAisReader(redisProvider, null, null, clock);

        redisCounter.reset();
        aisReader.fetchAdsbAircraft();
        aisReader.fetchMetarReports();
        RedisCommandCounter.Snapshot aisCold = redisCounter.snapshot();
        clock.advanceMillis(500L);
        redisCounter.reset();
        aisReader.fetchAdsbAircraft();
        aisReader.fetchMetarReports();
        RedisCommandCounter.Snapshot aisWarm = redisCounter.snapshot();
        assertThat(aisCold.countOf("GET")).isEqualTo(2L);
        assertThat(aisWarm.totalCommands()).isZero();
        System.out.printf(Locale.US,
                "[IO-BENCH] safety-service RedisForesightAisReader(ADSB+METAR) => cold=%s, warm=%s%n",
                aisCold.formatSummary(), aisWarm.formatSummary());

        LateralBypassPlanner planner = new LateralBypassPlanner(new LocalAStarPathfinder());
        ForesightAirspaceSafetyAdapter safetyAdapter = new ForesightAirspaceSafetyAdapter(interop, clock);
        List<RestrictedZone> zones = List.of(new RestrictedZone("nfz-1", "NO_FLY_ZONE", 0.0, 200.0, "ACTIVE", List.of(List.of(
                List.of(106.700, 10.773), List.of(106.706, 10.773),
                List.of(106.706, 10.779), List.of(106.700, 10.779),
                List.of(106.700, 10.773)))));
        List<GeoPoint> remaining = List.of(new GeoPoint(10.785, 106.710), new GeoPoint(10.795, 106.715));
        GeoPoint cpa = new GeoPoint(10.776, 106.703);

        httpCounter.reset();
        long t1 = System.nanoTime();
        for (double offset : new double[]{300.0, 450.0, 600.0, 750.0}) {
            planner.chooseSafeLateralBypass(
                    "flight-000", 10.770, 106.700, 60.0, 30.0, 1200.0, offset,
                    cpa, states, remaining, true, zones, null, null, safetyAdapter);
        }
        double bypassMs = (System.nanoTime() - t1) / 1_000_000.0;
        HttpCallCounter.Snapshot bypassHttp = httpCounter.snapshot();
        assertThat(bypassHttp.countByPathPrefix("/api/v1/airspace/check-path")).isZero();
        System.out.printf(Locale.US,
                "[IO-BENCH] safety-service LateralBypassPlanner(4 offsets, local ED-269) => %.3f ms, http=%s (checkPath=%d)%n",
                bypassMs, bypassHttp.formatSummary(), bypassHttp.countByPathPrefix("/api/v1/airspace/check-path"));

        MutableClock emergencyClock = new MutableClock(NOW);
        RedisEmergencyDetectorStateStore emergencyStore = new RedisEmergencyDetectorStateStore(
                redisProvider, null, emergencyClock,
                RedisEmergencyDetectorStateStore.DEFAULT_BATTERY_CHECKPOINT_INTERVAL_MS);
        TelemetryAnomalyDetectionUseCase anomalyUseCase = new TelemetryAnomalyDetectionUseCase(
                mock(EmergencyIncidentService.class), null, emergencyStore, new TelemetryAnomalyDetector());
        ZonedDateTime base = NOW.atZone(ZoneOffset.UTC);
        anomalyUseCase.processTelemetry(new TelemetryStreamVm(
                "drone-warm", "flight-warm", 10.77, 106.70, 60.0, 14.0, 90.0, 90.0,
                base, 85.0, 1.0, 14, 0.0, "AUTONOMOUS", 60.0, "airborne"));

        redisCounter.reset();
        long t2 = System.nanoTime();
        for (int i = 1; i <= 100; i++) {
            anomalyUseCase.processTelemetry(new TelemetryStreamVm(
                    "drone-warm", "flight-warm", 10.77 + i * 0.0001, 106.70, 60.0, 14.0, 90.0,
                    90.0 - i * 0.01, base.plusSeconds(i), 85.0, 1.0, 14, 0.0, "AUTONOMOUS", 60.0, "airborne"));
        }
        double burstMs = (System.nanoTime() - t2) / 1_000_000.0;
        RedisCommandCounter.Snapshot burstRedis = redisCounter.snapshot();
        assertThat(burstRedis.countOf("SET")).isLessThanOrEqualTo(5L);
        System.out.printf(Locale.US,
                "[IO-BENCH] safety-service TelemetryAnomalyDetectionUseCase(100 warm pkts, sub-second burst) => %.3f ms, redis=%s%n",
                burstMs, burstRedis.formatSummary());

        redisCounter.reset();
        long t3 = System.nanoTime();
        for (int i = 101; i <= 200; i++) {
            emergencyClock.advanceMillis(100L);
            anomalyUseCase.processTelemetry(new TelemetryStreamVm(
                    "drone-warm", "flight-warm", 10.77 + i * 0.0001, 106.70, 60.0, 14.0, 90.0,
                    89.0 - (i - 100) * 0.005, base.plusSeconds(i), 85.0, 1.0, 14, 0.0, "AUTONOMOUS", 60.0, "airborne"));
        }
        double tenHzMs = (System.nanoTime() - t3) / 1_000_000.0;
        RedisCommandCounter.Snapshot tenHzRedis = redisCounter.snapshot();
        assertThat(tenHzRedis.countOf("SET")).isLessThanOrEqualTo(5L);
        System.out.printf(Locale.US,
                "[IO-BENCH] safety-service TelemetryAnomalyDetectionUseCase(100 warm pkts, 10 Hz / 10 s) => %.3f ms, redis=%s%n",
                tenHzMs, tenHzRedis.formatSummary());
    }

    private static <T> ObjectProvider<T> providerOf(Class<T> type, T instance) {
        StaticListableBeanFactory bf = new StaticListableBeanFactory();
        bf.addBean(type.getName(), instance);
        return bf.getBeanProvider(type);
    }
}
