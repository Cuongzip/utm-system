package com.utm.flightops.flight;

import com.utm.flightops.FlightOpsLiquibaseConfiguration;
import com.utm.flightops.flight.api.viewmodel.client.TelemetryBriefVm;
import com.utm.flightops.flight.application.ConformanceEvaluationUseCase;
import com.utm.flightops.flight.application.ConformanceNotificationDispatcher;
import com.utm.flightops.flight.application.ConformanceSampleEvaluator;
import com.utm.flightops.flight.application.ConformanceSlaCoordinator;
import com.utm.flightops.flight.application.ConformanceTrackingHelper;
import com.utm.flightops.flight.application.LocalTrajectory4DChecker;
import com.utm.flightops.flight.application.TrajectoryDeconflictionResult;
import com.utm.flightops.flight.domain.engine.ConformanceEnvelopeEvaluator;
import com.utm.flightops.flight.domain.engine.ConformanceHysteresisPolicy;
import com.utm.flightops.flight.domain.engine.FlightStateMachine;
import com.utm.flightops.flight.domain.engine.RouteGeometryCompiler;
import com.utm.flightops.flight.domain.model.ConformanceStatus;
import com.utm.flightops.flight.domain.model.FlightAuthorizationStatus;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.domain.model.GeoJsonLineString;
import com.utm.flightops.flight.domain.model.OperationalIntentState;
import com.utm.flightops.flight.infrastructure.client.TelemetryClientService;
import com.utm.flightops.flight.infrastructure.mapper.FlightConformanceMapper;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightConformanceRepository;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightRepository;
import com.utm.flightops.flight.infrastructure.redis.ConformanceStateStore;
import com.utm.flightops.flight.infrastructure.redis.RedisConformanceStateStore;
import com.utm.starter.benchmark.RedisCommandCounter;
import com.utm.starter.benchmark.SqlStatementCounter;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import io.lettuce.core.AbstractRedisClient;
import jakarta.persistence.EntityManagerFactory;
import liquibase.integration.spring.SpringLiquibase;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mapstruct.factory.Mappers;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import javax.sql.DataSource;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("I/O Benchmark: flight-ops-service Conformance Watchdog & LocalTrajectory4DChecker")
@EnabledIfSystemProperty(named = "benchmark.run", matches = "true")
class ConformanceAndStrategic4dIoBenchmarkTest {

    private static PostgreSQLContainer postgres;
    private static GenericContainer<?> redis;
    private static HikariDataSource rawDataSource;
    private static SqlStatementCounter sqlCounter;
    private static RedisCommandCounter redisCounter;
    private static LettuceConnectionFactory redisFactory;
    private static AnnotationConfigApplicationContext ctx;
    private static TelemetryClientService telemetryClient;

    @BeforeAll
    static void startInfrastructure() throws Exception {
        postgres = new PostgreSQLContainer("postgres:16-alpine")
                .withDatabaseName("utm_flight_ops")
                .withUsername("utm")
                .withPassword("utm");
        postgres.start();
        redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);
        redis.start();

        HikariConfig hc = new HikariConfig();
        String baseUrl = postgres.getJdbcUrl();
        hc.setJdbcUrl(baseUrl + (baseUrl.contains("?") ? "&" : "?") + "reWriteBatchedInserts=true");
        hc.setUsername(postgres.getUsername());
        hc.setPassword(postgres.getPassword());
        hc.setMaximumPoolSize(4);
        rawDataSource = new HikariDataSource(hc);

        SpringLiquibase liquibase = new FlightOpsLiquibaseConfiguration().flightOpsMultiSchemaLiquibase(rawDataSource);
        liquibase.setResourceLoader(new DefaultResourceLoader());
        liquibase.afterPropertiesSet();

        sqlCounter = new SqlStatementCounter();
        redisCounter = new RedisCommandCounter();
        RedisStandaloneConfiguration rcfg = new RedisStandaloneConfiguration(redis.getHost(), redis.getMappedPort(6379));
        redisFactory = new LettuceConnectionFactory(rcfg);
        redisFactory.afterPropertiesSet();
        redisCounter.attachTo((AbstractRedisClient) redisFactory.getRequiredNativeClient());
        StringRedisTemplate template = new StringRedisTemplate(redisFactory);
        template.afterPropertiesSet();
        template.execute(conn -> conn.ping(), true);
        if (redisCounter.totalCommands() == 0) {
            throw new IllegalStateException("RedisCommandCounter failed to observe PING");
        }

        telemetryClient = mock(TelemetryClientService.class);
        ctx = new AnnotationConfigApplicationContext();
        ctx.registerBean("countingDataSource", DataSource.class, () -> sqlCounter.wrap(rawDataSource));
        ctx.registerBean(StringRedisTemplate.class, () -> template);
        ctx.registerBean(TelemetryClientService.class, () -> telemetryClient);
        ctx.register(JpaSliceConfig.class);
        ctx.refresh();
    }

    @AfterAll
    static void stopInfrastructure() {
        if (ctx != null) ctx.close();
        if (redisFactory != null) redisFactory.destroy();
        if (rawDataSource != null) rawDataSource.close();
        if (redis != null) redis.stop();
        if (postgres != null) postgres.stop();
    }

    @Test
    void measureConformanceWatchdogAndStrategic4dCheck() {
        FlightRepository flightRepo = ctx.getBean(FlightRepository.class);
        ConformanceEvaluationUseCase conformanceUseCase = ctx.getBean(ConformanceEvaluationUseCase.class);
        LocalTrajectory4DChecker trajectoryChecker = ctx.getBean(LocalTrajectory4DChecker.class);

        ZonedDateTime now = ZonedDateTime.now(ZoneOffset.UTC);
        List<Flight> activeToSave = new ArrayList<>(50);
        for (int i = 0; i < 50; i++) {
            double lat = 10.75 + (i % 10) * 0.004;
            double lon = 106.68 + (i / 10) * 0.004;
            activeToSave.add(Flight.builder()
                    .flightNumber(String.format("FL-ACT-%03d", i))
                    .droneId("drone-" + i)
                    .departureHubId("hub-1")
                    .arrivalHubId("hub-2")
                    .scheduledDeparture(now.minusMinutes(5))
                    .scheduledArrival(now.plusMinutes(25))
                    .actualDeparture(now.minusMinutes(4))
                    .cruisingAltitudeM(60.0)
                    .plannedRoute(GeoJsonLineString.of(List.of(
                            List.of(lon, lat, 60.0), List.of(lon + 0.01, lat + 0.01, 60.0))))
                    .actualRoute(GeoJsonLineString.empty())
                    .status(FlightStatus.ACTIVE)
                    .authorizationStatus(FlightAuthorizationStatus.APPROVED)
                    .conformanceStatus(ConformanceStatus.CONFORMANT)
                    .operationalIntentState(OperationalIntentState.ACTIVATED)
                    .build());
        }
        List<Flight> savedActive = flightRepo.saveAll(activeToSave);

        Map<String, TelemetryBriefVm> activeTel = new LinkedHashMap<>(128);
        for (int i = 0; i < savedActive.size(); i++) {
            double lat = 10.75 + (i % 10) * 0.004 + 0.002;
            double lon = 106.68 + (i / 10) * 0.004 + 0.002;
            activeTel.put(savedActive.get(i).getId(), new TelemetryBriefVm(
                    lat, lon, 60.0, 14.0, 45.0, 84.0, now));
        }
        when(telemetryClient.getActiveTelemetryByFlight()).thenReturn(activeTel);

        conformanceUseCase.checkActiveFlightsConformanceAt(now);
        sqlCounter.reset();
        redisCounter.reset();

        long t0 = System.nanoTime();
        conformanceUseCase.checkActiveFlightsConformanceAt(now);
        double confMs = (System.nanoTime() - t0) / 1_000_000.0;
        SqlStatementCounter.Snapshot confSql = sqlCounter.snapshot();
        RedisCommandCounter.Snapshot confRedis = redisCounter.snapshot();

        System.out.printf(Locale.US,
                "[IO-BENCH] flight-ops-service ConformanceWatchdog(N=50 active, steady cold) => %.3f ms, redis=%s, sql=%s%n",
                confMs, confRedis.formatSummary(), confSql.formatSummary());
        assertThat(confRedis.totalCommands()).isLessThanOrEqualTo(10L);
        assertThat(confSql.selectForUpdateCount()).isZero();
        assertThat(confSql.totalStatements()).isLessThanOrEqualTo(10L);

        double[] steadyWarm = new double[10];
        for (int r = 0; r < steadyWarm.length; r++) {
            sqlCounter.reset();
            redisCounter.reset();
            long s0 = System.nanoTime();
            conformanceUseCase.checkActiveFlightsConformanceAt(now);
            steadyWarm[r] = (System.nanoTime() - s0) / 1_000_000.0;
        }
        java.util.Arrays.sort(steadyWarm);
        double steadyMean = java.util.Arrays.stream(steadyWarm).average().orElse(0.0);
        System.out.printf(Locale.US,
                "[IO-BENCH] flight-ops-service ConformanceWatchdog(N=50 active, steady warm n=10) => median=%.3f ms, mean=%.3f ms, redis=%s, sql=%s%n",
                steadyWarm[steadyWarm.length / 2], steadyMean, redisCounter.snapshot().formatSummary(), sqlCounter.snapshot().formatSummary());

        long d0 = System.nanoTime();
        flightRepo.findByStatusIn(List.of(FlightStatus.ACTIVE, FlightStatus.DIVERTED));
        double dFlightsMs = (System.nanoTime() - d0) / 1_000_000.0;
        List<String> actIds = savedActive.stream().map(Flight::getId).toList();
        long d1 = System.nanoTime();
        try (var s = ctx.getBean(ConformanceStateStore.class).openBatch(actIds)) {
            s.flush();
        }
        double dRedisMs = (System.nanoTime() - d1) / 1_000_000.0;
        long d2 = System.nanoTime();
        ctx.getBean(FlightConformanceRepository.class).findByFlightIdIn(actIds);
        double dConfMs = (System.nanoTime() - d2) / 1_000_000.0;
        System.out.printf(Locale.US,
                "[IO-BENCH] breakdown: findFlights=%.3f ms, redisBatchRead=%.3f ms, findConf=%.3f ms%n",
                dFlightsMs, dRedisMs, dConfMs);

        Map<String, TelemetryBriefVm> movingTel = new LinkedHashMap<>(128);
        for (int i = 0; i < savedActive.size(); i++) {
            double lat = 10.75 + (i % 10) * 0.004 + 0.0025;
            double lon = 106.68 + (i / 10) * 0.004 + 0.0025;
            movingTel.put(savedActive.get(i).getId(), new TelemetryBriefVm(
                    lat, lon, 60.0, 14.0, 45.0, 83.5 - (i * 0.01), now.plusSeconds(5)));
        }
        when(telemetryClient.getActiveTelemetryByFlight()).thenReturn(movingTel);
        sqlCounter.reset();
        redisCounter.reset();
        long tm0 = System.nanoTime();
        conformanceUseCase.checkActiveFlightsConformanceAt(now.plusSeconds(5));
        double movingMs = (System.nanoTime() - tm0) / 1_000_000.0;
        SqlStatementCounter.Snapshot movingSql = sqlCounter.snapshot();
        RedisCommandCounter.Snapshot movingRedis = redisCounter.snapshot();
        double[] movingWarm = new double[10];
        for (int r = 0; r < movingWarm.length; r++) {
            Map<String, TelemetryBriefVm> stepTel = new LinkedHashMap<>(128);
            ZonedDateTime stepNow = now.plusSeconds(6 + r);
            for (int i = 0; i < savedActive.size(); i++) {
                double lat = 10.75 + (i % 10) * 0.004 + 0.0026 + r * 0.0001;
                double lon = 106.68 + (i / 10) * 0.004 + 0.0026 + r * 0.0001;
                stepTel.put(savedActive.get(i).getId(), new TelemetryBriefVm(
                        lat, lon, 60.0, 14.0, 45.0, 83.0 - r * 0.1 - i * 0.01, stepNow));
            }
            when(telemetryClient.getActiveTelemetryByFlight()).thenReturn(stepTel);
            sqlCounter.reset();
            redisCounter.reset();
            long m0 = System.nanoTime();
            conformanceUseCase.checkActiveFlightsConformanceAt(stepNow);
            movingWarm[r] = (System.nanoTime() - m0) / 1_000_000.0;
        }
        java.util.Arrays.sort(movingWarm);
        double movingMean = java.util.Arrays.stream(movingWarm).average().orElse(0.0);
        System.out.printf(Locale.US,
                "[IO-BENCH] flight-ops-service ConformanceWatchdog(N=50 active, moving+dirty) => first=%.3f ms, warm median=%.3f ms, mean=%.3f ms, redis=%s, sql=%s%n",
                movingMs, movingWarm[movingWarm.length / 2], movingMean, movingRedis.formatSummary(), movingSql.formatSummary());
        assertThat(movingRedis.totalCommands()).isLessThanOrEqualTo(10L);
        assertThat(movingSql.selectForUpdateCount()).isZero();
        assertThat(movingSql.totalStatements()).isLessThanOrEqualTo(10L);

        String singleId = savedActive.getFirst().getId();
        when(telemetryClient.getLatestFlightTelemetry(singleId)).thenReturn(Optional.of(
                new TelemetryBriefVm(10.753, 106.683, 60.0, 14.0, 45.0, 81.5, now.plusSeconds(20))));
        sqlCounter.reset();
        redisCounter.reset();
        conformanceUseCase.evaluateFlightConformanceAt(singleId, now.plusSeconds(20));
        RedisCommandCounter.Snapshot singleRedis = redisCounter.snapshot();
        System.out.printf(Locale.US,
                "[IO-BENCH] flight-ops-service evaluateFlightConformance(single) => redis=%s%n",
                singleRedis.formatSummary());
        assertThat(singleRedis.totalCommands()).isLessThanOrEqualTo(2L);

        Map<String, TelemetryBriefVm> mixedTel = new LinkedHashMap<>(movingTel);
        for (int i = 0; i < savedActive.size(); i++) {
            double lat = 10.75 + (i % 10) * 0.004 + (i < 2 ? 0.01 : 0.0036);
            double lon = 106.68 + (i / 10) * 0.004 + (i < 2 ? 0.0 : 0.0036);
            mixedTel.put(savedActive.get(i).getId(), new TelemetryBriefVm(
                    lat, lon, 60.0, 14.0, 45.0, 81.0, now.plusSeconds(25)));
        }
        when(telemetryClient.getActiveTelemetryByFlight()).thenReturn(mixedTel);
        sqlCounter.reset();
        redisCounter.reset();
        conformanceUseCase.checkActiveFlightsConformanceAt(now.plusSeconds(25));
        SqlStatementCounter.Snapshot mixedSql = sqlCounter.snapshot();
        RedisCommandCounter.Snapshot mixedRedis = redisCounter.snapshot();
        System.out.printf(Locale.US,
                "[IO-BENCH] flight-ops-service ConformanceWatchdog(N=50 active, 48 steady + 2 breaching) => redis=%s, sql=%s%n",
                mixedRedis.formatSummary(), mixedSql.formatSummary());
        assertThat(mixedSql.selectForUpdateCount()).isEqualTo(2L);

        List<Flight> scheduled = new ArrayList<>(150);
        for (int i = 0; i < 150; i++) {
            ZonedDateTime dep = (i < 10) ? now.plusHours(1) : now.plusHours(6 + i);
            double lat = 10.80 + (i % 15) * 0.01;
            double lon = 106.72 + (i / 15) * 0.01;
            scheduled.add(Flight.builder()
                    .flightNumber(String.format("FL-SCH-%03d", i))
                    .droneId("drone-s-" + i)
                    .departureHubId("hub-1")
                    .arrivalHubId("hub-2")
                    .scheduledDeparture(dep)
                    .scheduledArrival(dep.plusMinutes(20))
                    .cruisingAltitudeM(70.0)
                    .plannedRoute(GeoJsonLineString.of(List.of(
                            List.of(lon, lat, 70.0), List.of(lon + 0.015, lat + 0.015, 70.0))))
                    .actualRoute(GeoJsonLineString.empty())
                    .status(FlightStatus.SCHEDULED)
                    .build());
        }
        flightRepo.saveAll(scheduled);

        Flight candidate = Flight.builder()
                .id("cand-4d")
                .flightNumber("FL-CAND-4D")
                .droneId("drone-cand")
                .departureHubId("hub-1")
                .arrivalHubId("hub-2")
                .scheduledDeparture(now.plusHours(1))
                .scheduledArrival(now.plusHours(1).plusMinutes(20))
                .cruisingAltitudeM(90.0)
                .plannedRoute(GeoJsonLineString.of(List.of(
                        List.of(106.50, 10.60, 90.0), List.of(106.52, 10.62, 90.0))))
                .build();

        sqlCounter.reset();
        long t1 = System.nanoTime();
        Optional<TrajectoryDeconflictionResult> res = trajectoryChecker.checkTrajectory4D(candidate);
        double checkMs = (System.nanoTime() - t1) / 1_000_000.0;
        SqlStatementCounter.Snapshot checkSql = sqlCounter.snapshot();

        assertThat(res).isPresent();
        assertThat(res.get().evaluatedFlightsCount()).isLessThanOrEqualTo(15);
        double[] checkWarm = new double[10];
        for (int r = 0; r < checkWarm.length; r++) {
            long c0 = System.nanoTime();
            trajectoryChecker.checkTrajectory4D(candidate);
            checkWarm[r] = (System.nanoTime() - c0) / 1_000_000.0;
        }
        java.util.Arrays.sort(checkWarm);
        double checkMean = java.util.Arrays.stream(checkWarm).average().orElse(0.0);
        System.out.printf(Locale.US,
                "[IO-BENCH] flight-ops-service LocalTrajectory4DChecker(200 seeded, 10 time-overlapping, disjoint bbox) => first=%.3f ms, warm median=%.3f ms, mean=%.3f ms, evaluated=%d, sql=%s%n",
                checkMs, checkWarm[checkWarm.length / 2], checkMean, res.get().evaluatedFlightsCount(), checkSql.formatSummary());

        Flight nullBboxFlight = Flight.builder()
                .flightNumber("FL-SCH-NULL-BBOX")
                .droneId("drone-s-null")
                .departureHubId("hub-1")
                .arrivalHubId("hub-2")
                .scheduledDeparture(now.plusHours(1))
                .scheduledArrival(now.plusHours(1).plusMinutes(20))
                .cruisingAltitudeM(70.0)
                .plannedRoute(GeoJsonLineString.of(List.of(
                        List.of(106.50, 10.60, 90.0), List.of(106.52, 10.62, 90.0))))
                .actualRoute(GeoJsonLineString.empty())
                .status(FlightStatus.SCHEDULED)
                .build();
        Flight savedNull = flightRepo.save(nullBboxFlight);
        try (var conn = rawDataSource.getConnection();
             var ps = conn.prepareStatement("UPDATE flight.flight SET route_min_lat = NULL, route_max_lat = NULL, route_min_lon = NULL, route_max_lon = NULL WHERE id = ?")) {
            ps.setString(1, savedNull.getId());
            ps.executeUpdate();
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
        sqlCounter.reset();
        Optional<TrajectoryDeconflictionResult> nullRes = trajectoryChecker.checkTrajectory4D(candidate);
        assertThat(nullRes).isPresent();
        assertThat(nullRes.get().clear()).isFalse();
        assertThat(nullRes.get().evaluatedFlightsCount()).isLessThanOrEqualTo(15);
        System.out.printf(Locale.US,
                "[IO-BENCH] flight-ops-service LocalTrajectory4DChecker(+1 NULL bbox conflict) => evaluated=%d, clear=%s, sql=%s%n",
                nullRes.get().evaluatedFlightsCount(), nullRes.get().clear(), sqlCounter.snapshot().formatSummary());
        flightRepo.deleteById(savedNull.getId());

        Flight earlyActiveFlight = Flight.builder()
                .flightNumber("FL-ACT-EARLY-DEP")
                .droneId("drone-act-early")
                .departureHubId("hub-1")
                .arrivalHubId("hub-2")
                .scheduledDeparture(now.plusHours(3))
                .scheduledArrival(now.plusHours(3).plusMinutes(30))
                .actualDeparture(now.plusMinutes(55))
                .cruisingAltitudeM(90.0)
                .plannedRoute(GeoJsonLineString.of(List.of(
                        List.of(106.50, 10.60, 90.0), List.of(106.52, 10.62, 90.0))))
                .actualRoute(GeoJsonLineString.empty())
                .status(FlightStatus.ACTIVE)
                .authorizationStatus(FlightAuthorizationStatus.APPROVED)
                .conformanceStatus(ConformanceStatus.CONFORMANT)
                .operationalIntentState(OperationalIntentState.ACTIVATED)
                .build();
        flightRepo.save(earlyActiveFlight);
        sqlCounter.reset();
        Optional<TrajectoryDeconflictionResult> earlyActiveRes = trajectoryChecker.checkTrajectory4D(candidate);
        assertThat(earlyActiveRes).isPresent();
        assertThat(earlyActiveRes.get().clear()).isFalse();
        assertThat(earlyActiveRes.get().evaluatedFlightsCount()).isEqualTo(1);
    }

    @Configuration
    @EnableTransactionManagement
    @EnableJpaRepositories(basePackageClasses = FlightRepository.class)
    static class JpaSliceConfig {

        @Bean
        LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource countingDataSource) {
            LocalContainerEntityManagerFactoryBean emf = new LocalContainerEntityManagerFactoryBean();
            emf.setDataSource(countingDataSource);
            emf.setPackagesToScan("com.utm.flightops.flight.infrastructure.persistence.entity");
            emf.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            Properties props = new Properties();
            props.setProperty("hibernate.hbm2ddl.auto", "none");
            props.setProperty("hibernate.jdbc.batch_size", "50");
            props.setProperty("hibernate.order_inserts", "true");
            props.setProperty("hibernate.order_updates", "true");
            emf.setJpaProperties(props);
            return emf;
        }

        @Bean
        PlatformTransactionManager transactionManager(EntityManagerFactory emf) {
            return new JpaTransactionManager(emf);
        }

        @Bean
        TransactionTemplate transactionTemplate(PlatformTransactionManager tm) {
            return new TransactionTemplate(tm);
        }

        @Bean
        ConformanceStateStore conformanceStateStore(ObjectProvider<StringRedisTemplate> redisProvider) {
            return new RedisConformanceStateStore(redisProvider, null);
        }

        @Bean
        ConformanceEvaluationUseCase conformanceEvaluationUseCase(
                FlightRepository flightRepo,
                FlightConformanceRepository conformanceRepo,
                TelemetryClientService telemetryClient,
                ConformanceStateStore stateStore,
                ObjectProvider<TransactionTemplate> txProvider) {
            FlightConformanceMapper mapper = Mappers.getMapper(FlightConformanceMapper.class);
            ConformanceEnvelopeEvaluator envelope = new ConformanceEnvelopeEvaluator();
            ConformanceHysteresisPolicy hysteresis = new ConformanceHysteresisPolicy();
            ConformanceSlaCoordinator sla = new ConformanceSlaCoordinator(
                    flightRepo, stateStore, new FlightStateMachine(), hysteresis);
            ConformanceTrackingHelper tracking = new ConformanceTrackingHelper(
                    stateStore, new RouteGeometryCompiler(), envelope);
            ConformanceSampleEvaluator sampleEval = new ConformanceSampleEvaluator(
                    conformanceRepo, mapper, stateStore, envelope, hysteresis, sla, tracking);
            return new ConformanceEvaluationUseCase(
                    flightRepo, conformanceRepo, telemetryClient, mapper, stateStore,
                    sampleEval, mock(ConformanceNotificationDispatcher.class), txProvider,
                    10L, 25L, 25.0, 15L, 4L);
        }

        @Bean
        LocalTrajectory4DChecker localTrajectory4DChecker(FlightRepository flightRepo) {
            return new LocalTrajectory4DChecker(flightRepo);
        }
    }
}
