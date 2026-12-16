package com.utm.safety.benchmark;

import com.utm.contracts.common.DegradedData;
import com.utm.contracts.trajectory.Trajectory4DEngine;
import com.utm.safety.alert.api.AlertCommandPort;
import com.utm.safety.conflict.api.viewmodel.client.AirspaceCheckResponseVm;
import com.utm.safety.conflict.api.viewmodel.client.FlightBriefVm;
import com.utm.safety.conflict.api.viewmodel.client.TelemetryBriefVm;
import com.utm.safety.conflict.api.viewmodel.conflict.ConflictScanResultVm;
import com.utm.safety.conflict.application.ActiveFlightSnapshotProvider;
import com.utm.safety.conflict.application.ActiveFlightSnapshotProvider.CachedActiveFlights;
import com.utm.safety.conflict.application.AirspaceBreachUseCase;
import com.utm.safety.conflict.application.AirspaceBreachUseCase.ScanAirspaceOutcome;
import com.utm.safety.conflict.application.ConflictDomainAdapter;
import com.utm.safety.conflict.application.ConflictScanUseCase;
import com.utm.safety.conflict.application.ConflictSnapshotService;
import com.utm.safety.conflict.application.LiveConflictEvaluationUseCase;
import com.utm.safety.conflict.application.PairConflictPersistenceHandler;
import com.utm.safety.conflict.application.PairConflictResolutionHandler;
import com.utm.safety.conflict.application.PairConflictSideEffectDispatcher;
import com.utm.safety.conflict.domain.policy.AirspaceBreachClassifier;
import com.utm.safety.conflict.domain.policy.LiveSeparationEvaluator;
import com.utm.safety.conflict.domain.policy.PairPersistencePolicy;
import com.utm.safety.conflict.domain.policy.ResolutionRuleAdvisor;
import com.utm.safety.conflict.domain.policy.SeraPriorityPolicy;
import com.utm.safety.conflict.infrastructure.client.ConflictAirspaceClient;
import com.utm.safety.conflict.infrastructure.client.ConflictTelemetryClient;
import com.utm.safety.conflict.infrastructure.config.ConflictThresholdsProperties;
import com.utm.safety.conflict.infrastructure.mapper.ConflictDetectionMapper;
import com.utm.safety.conflict.infrastructure.persistence.repository.ConflictRepository;
import com.utm.safety.conflict.infrastructure.redis.RedisConflictStateStore;
import com.utm.starter.benchmark.RedisCommandCounter;
import com.utm.starter.benchmark.RedisCommandCounter.Snapshot;
import io.lettuce.core.AbstractRedisClient;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mapstruct.factory.Mappers;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("I/O Benchmark: safety-service ConflictScan & LiveConflict Redis Wire Commands")
@EnabledIfSystemProperty(named = "benchmark.run", matches = "true")
class ConflictScanIoBenchmarkTest {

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
    void measureConflictScan100AndLiveSinglePacket() {
        ObjectProvider<StringRedisTemplate> redisProvider = providerOf(StringRedisTemplate.class, redisTemplate);
        RedisConflictStateStore stateStore = new RedisConflictStateStore(redisProvider, null, CLOCK);

        ConflictRepository conflictRepo = mock(ConflictRepository.class);
        when(conflictRepo.findByStatusInOrderByDetectedAtDesc(anyList())).thenReturn(List.of());
        ConflictDetectionMapper mapper = Mappers.getMapper(ConflictDetectionMapper.class);
        ConflictTelemetryClient telemetryClient = mock(ConflictTelemetryClient.class);
        AlertCommandPort alertPort = mock(AlertCommandPort.class);
        ActiveFlightSnapshotProvider snapshotProvider = mock(ActiveFlightSnapshotProvider.class);
        AirspaceBreachUseCase airspaceScanStub = mock(AirspaceBreachUseCase.class);
        when(airspaceScanStub.evaluateScanAirspaceBatch(any(), any(), any())).thenReturn(new ScanAirspaceOutcome(0, 0));

        SeraPriorityPolicy sera = new SeraPriorityPolicy();
        LiveSeparationEvaluator separation = new LiveSeparationEvaluator(new Trajectory4DEngine(), sera);
        PairPersistencePolicy persistencePolicy = new PairPersistencePolicy();
        ConflictDomainAdapter domainAdapter = new ConflictDomainAdapter();
        ConflictThresholdsProperties props = new ConflictThresholdsProperties();
        PairConflictResolutionHandler resolutionHandler = mock(PairConflictResolutionHandler.class);
        PairConflictSideEffectDispatcher dispatcher = mock(PairConflictSideEffectDispatcher.class);
        PairConflictPersistenceHandler persistenceHandler = new PairConflictPersistenceHandler(
                conflictRepo, mock(ConflictSnapshotService.class), mapper, stateStore,
                domainAdapter, separation, persistencePolicy, resolutionHandler, null, CLOCK);

        int n = 100;
        List<FlightBriefVm> flights = new ArrayList<>(n);
        Map<String, FlightBriefVm> flightsById = new LinkedHashMap<>(n * 2);
        Map<String, TelemetryBriefVm> telByFlight = new LinkedHashMap<>(n * 2);
        ZonedDateTime ts = NOW.atZone(ZoneOffset.UTC);
        for (int i = 0; i < n; i++) {
            String fid = String.format("flight-%03d", i);
            FlightBriefVm fb = new FlightBriefVm(fid, "FL-" + i, "drone-" + i, "hub-1");
            flights.add(fb);
            flightsById.put(fid, fb);
            double lat = 10.0 + (i % 10) * 0.05;
            double lon = 106.0 + (i / 10) * 0.05;
            telByFlight.put(fid, new TelemetryBriefVm(
                    fid, "drone-" + i, lat, lon, 60.0 + (i % 5) * 10.0, 12.0, 90.0, 0.0,
                    "AUTONOMOUS", 3.0, 5.0, 60.0, "HA3m", "VA10m", "airborne", ts));
        }
        when(snapshotProvider.fetchFreshFlightsDegraded()).thenReturn(DegradedData.live(flights));
        when(telemetryClient.getActiveTelemetryByFlight()).thenReturn(telByFlight);

        ConflictScanUseCase scanUseCase = new ConflictScanUseCase(
                conflictRepo, mapper, telemetryClient, alertPort, snapshotProvider, airspaceScanStub,
                persistenceHandler, resolutionHandler, dispatcher, stateStore, domainAdapter,
                separation, sera, persistencePolicy, props, CLOCK);

        redisCounter.reset();
        long t0 = System.nanoTime();
        ConflictScanResultVm scanRes = scanUseCase.runConflictScan();
        double scanMs = (System.nanoTime() - t0) / 1_000_000.0;
        Snapshot scanSnap = redisCounter.snapshot();

        assertThat(scanRes).isNotNull();
        System.out.printf(Locale.US,
                "[IO-BENCH] safety-service ConflictScanUseCase(N=100 clean) => %.3f ms, redis=%s%n",
                scanMs, scanSnap.formatSummary());

        ConflictAirspaceClient airspaceClient = mock(ConflictAirspaceClient.class);
        AirspaceCheckResponseVm safeResp = new AirspaceCheckResponseVm(true, List.of());
        when(airspaceClient.checkPoint(anyDouble(), anyDouble(), any())).thenReturn(safeResp);
        when(airspaceClient.fetchCheckPoint(anyDouble(), anyDouble(), any())).thenReturn(DegradedData.live(Optional.of(safeResp)));
        AirspaceBreachUseCase realAirspaceUseCase = new AirspaceBreachUseCase(
                conflictRepo, mock(ConflictSnapshotService.class), mapper, airspaceClient, alertPort,
                stateStore, domainAdapter, new AirspaceBreachClassifier(separation),
                mock(ResolutionRuleAdvisor.class), null);
        when(snapshotProvider.getCachedSnapshot())
                .thenReturn(new CachedActiveFlights(flights, flightsById, NOW.toEpochMilli()));

        LiveConflictEvaluationUseCase liveUseCase = new LiveConflictEvaluationUseCase(
                conflictRepo, telemetryClient, snapshotProvider, realAirspaceUseCase,
                persistenceHandler, resolutionHandler, dispatcher, stateStore, domainAdapter,
                separation, sera, props, CLOCK);
        stateStore.markPairConflictCacheInitialized();

        TelemetryBriefVm incoming = telByFlight.get("flight-000");
        liveUseCase.evaluateLiveTelemetry(incoming);
        redisCounter.reset();

        long t1 = System.nanoTime();
        liveUseCase.evaluateLiveTelemetry(incoming);
        double liveMs = (System.nanoTime() - t1) / 1_000_000.0;
        Snapshot liveSnap = redisCounter.snapshot();

        System.out.printf(Locale.US,
                "[IO-BENCH] safety-service LiveConflictEvaluationUseCase(1 clean packet) => %.3f ms, redis=%s%n",
                liveMs, liveSnap.formatSummary());
        assertThat(scanSnap.countOf("GET")).isGreaterThanOrEqualTo(4_950L);
    }

    private static <T> ObjectProvider<T> providerOf(Class<T> type, T instance) {
        StaticListableBeanFactory bf = new StaticListableBeanFactory();
        bf.addBean(type.getName(), instance);
        return bf.getBeanProvider(type);
    }
}
