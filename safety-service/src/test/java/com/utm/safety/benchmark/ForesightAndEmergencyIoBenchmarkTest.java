package com.utm.safety.benchmark;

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
import com.utm.safety.foresight.infrastructure.redis.RedisForesightStateStore;
import com.utm.starter.benchmark.HttpCallCounter;
import com.utm.starter.benchmark.RedisCommandCounter;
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
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("I/O Benchmark: safety-service Foresight & Emergency Redis/HTTP Wire Calls")
@EnabledIfSystemProperty(named = "benchmark.run", matches = "true")
class ForesightAndEmergencyIoBenchmarkTest {

    private static final Instant NOW = Instant.parse("2026-12-16T08:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private static GenericContainer<?> redis;
    private static LettuceConnectionFactory connectionFactory;
    private static StringRedisTemplate redisTemplate;
    private static RedisCommandCounter redisCounter;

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
    void measureForesightAndEmergencyIo() {
        ObjectProvider<StringRedisTemplate> redisProvider = providerOf(StringRedisTemplate.class, redisTemplate);
        HttpCallCounter httpCounter = new HttpCallCounter();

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

        RedisForesightStateStore foresightStore = new RedisForesightStateStore(redisProvider, null);
        ForesightStateGatherer gatherer = new ForesightStateGatherer(
                interop, foresightStore, new HorizontalCpaEstimator(DynamicUncertaintyModel.defaultModel()), CLOCK);

        redisCounter.reset();
        httpCounter.reset();
        long t0 = System.nanoTime();
        List<AgentState> states = gatherer.gatherNowState();
        double gatherMs = (System.nanoTime() - t0) / 1_000_000.0;
        RedisCommandCounter.Snapshot gatherRedis = redisCounter.snapshot();
        HttpCallCounter.Snapshot gatherHttp = httpCounter.snapshot();

        assertThat(states).hasSize(n);
        System.out.printf(Locale.US,
                "[IO-BENCH] safety-service ForesightStateGatherer(N=100) => %.3f ms, redis=%s, http=%s%n",
                gatherMs, gatherRedis.formatSummary(), gatherHttp.formatSummary());

        LateralBypassPlanner planner = new LateralBypassPlanner(new LocalAStarPathfinder());
        ForesightAirspaceSafetyAdapter safetyAdapter = new ForesightAirspaceSafetyAdapter(interop);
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

        System.out.printf(Locale.US,
                "[IO-BENCH] safety-service LateralBypassPlanner(4 offsets, unsafe probe) => %.3f ms, http=%s (checkPath=%d)%n",
                bypassMs, bypassHttp.formatSummary(), bypassHttp.countByPathPrefix("/api/v1/airspace/check-path"));

        RedisEmergencyDetectorStateStore emergencyStore = new RedisEmergencyDetectorStateStore(redisProvider, null);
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
        double emergencyMs = (System.nanoTime() - t2) / 1_000_000.0;
        RedisCommandCounter.Snapshot emergencyRedis = redisCounter.snapshot();

        System.out.printf(Locale.US,
                "[IO-BENCH] safety-service TelemetryAnomalyDetectionUseCase(100 warm pkts) => %.3f ms, redis=%s%n",
                emergencyMs, emergencyRedis.formatSummary());
        assertThat(emergencyRedis.countOf("SET")).isGreaterThanOrEqualTo(200L);
    }

    private static <T> ObjectProvider<T> providerOf(Class<T> type, T instance) {
        StaticListableBeanFactory bf = new StaticListableBeanFactory();
        bf.addBean(type.getName(), instance);
        return bf.getBeanProvider(type);
    }
}
