package com.utm.simulation.simulation;

import com.utm.simulation.SimulationLiquibaseConfiguration;
import com.utm.simulation.simulation.domain.model.RuntimeSnapshot;
import com.utm.simulation.simulation.domain.model.SimulationStatus;
import com.utm.simulation.simulation.infrastructure.client.ConnectivityClientServiceImpl;
import com.utm.simulation.simulation.infrastructure.client.TelemetryClientServiceImpl;
import com.utm.simulation.simulation.infrastructure.config.ServiceUrlConfig;
import com.utm.simulation.simulation.infrastructure.external.ExternalTakeoverDetector;
import com.utm.simulation.simulation.infrastructure.persistence.entity.SimulationSession;
import com.utm.simulation.simulation.infrastructure.persistence.repository.SimulationEventRepository;
import com.utm.simulation.simulation.infrastructure.persistence.repository.SimulationSessionRepository;
import com.utm.simulation.simulation.application.SimulationStatePersistenceService;
import com.utm.starter.benchmark.HttpCallCounter;
import com.utm.starter.benchmark.SqlStatementCounter;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManagerFactory;
import liquibase.integration.spring.SpringLiquibase;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

@DisplayName("I/O Benchmark: simulation-service Batched Persistence & Takeover Sweep")
@EnabledIfSystemProperty(named = "benchmark.run", matches = "true")
class SimulationPersistenceIoBenchmarkTest {

    private static PostgreSQLContainer postgres;
    private static HikariDataSource rawDataSource;
    private static SqlStatementCounter sqlCounter;
    private static AnnotationConfigApplicationContext ctx;

    @BeforeAll
    static void startPostgres() throws Exception {
        postgres = new PostgreSQLContainer("postgres:16-alpine")
                .withDatabaseName("utm_simulation")
                .withUsername("utm")
                .withPassword("utm");
        postgres.start();

        HikariConfig hc = new HikariConfig();
        String baseUrl = postgres.getJdbcUrl();
        hc.setJdbcUrl(baseUrl + (baseUrl.contains("?") ? "&" : "?") + "reWriteBatchedInserts=true");
        hc.setUsername(postgres.getUsername());
        hc.setPassword(postgres.getPassword());
        hc.setMaximumPoolSize(4);
        rawDataSource = new HikariDataSource(hc);

        SpringLiquibase liquibase = new SimulationLiquibaseConfiguration().simulationMultiSchemaLiquibase(rawDataSource);
        liquibase.setResourceLoader(new DefaultResourceLoader());
        liquibase.afterPropertiesSet();

        sqlCounter = new SqlStatementCounter();
        ctx = new AnnotationConfigApplicationContext();
        ctx.registerBean("countingDataSource", DataSource.class, () -> sqlCounter.wrap(rawDataSource));
        ctx.register(JpaSliceConfig.class);
        ctx.refresh();
    }

    @AfterAll
    static void stopPostgres() {
        if (ctx != null) ctx.close();
        if (rawDataSource != null) rawDataSource.close();
        if (postgres != null) postgres.stop();
    }

    @Test
    void measureBatchedRuntimePersistenceAndTakeoverSweep() {
        SimulationSessionRepository repo = ctx.getBean(SimulationSessionRepository.class);
        TransactionTemplate txTemplate = ctx.getBean(TransactionTemplate.class);
        SimulationStatePersistenceService persistence = new SimulationStatePersistenceService(
                repo, mock(SimulationEventRepository.class), null, null, null, txTemplate, 1_000L);

        int count = 100;
        List<SimulationSession> seeded = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            seeded.add(SimulationSession.builder()
                    .droneId("drone-" + i)
                    .flightId("flight-" + i)
                    .status(SimulationStatus.RUNNING)
                    .flightPhase("CRUISE")
                    .speed(15.0)
                    .timeScale(1.0)
                    .currentLat(10.75)
                    .currentLon(106.70)
                    .currentAlt(60.0)
                    .currentHeading(90.0)
                    .currentBattery(95.0)
                    .progress(10.0)
                    .totalDistance(5000.0)
                    .traveledDistance(500.0)
                    .currentSegment(0)
                    .build());
        }
        List<SimulationSession> saved = repo.saveAllAndFlush(seeded);

        List<RuntimeSnapshot> round1 = new ArrayList<>(count);
        List<RuntimeSnapshot> round2 = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            String id = saved.get(i).getId();
            round1.add(new RuntimeSnapshot(id, "drone-" + i, SimulationStatus.RUNNING, 14.0, 1.0,
                    10.76, 106.71, 61.0, 91.0, 92.0, 92.0, 20.0, 1000.0, 1, null,
                    false, false, false, false, false, 0.0));
            round2.add(new RuntimeSnapshot(id, "drone-" + i, SimulationStatus.RUNNING, 13.5, 1.0,
                    10.77, 106.72, 62.0, 92.0, 89.5, 89.5, 30.0, 1500.0, 1, null,
                    false, false, false, false, false, 0.0));
        }

        sqlCounter.reset();
        long t0 = System.nanoTime();
        for (RuntimeSnapshot snap : round1) {
            persistence.persistRuntimeState(snap);
        }
        double singleMs = (System.nanoTime() - t0) / 1_000_000.0;
        SqlStatementCounter.Snapshot singleSql = sqlCounter.snapshot();

        sqlCounter.reset();
        long t1 = System.nanoTime();
        int updated = persistence.persistRuntimeStatesBatch(round2);
        double batchMs = (System.nanoTime() - t1) / 1_000_000.0;
        SqlStatementCounter.Snapshot batchSql = sqlCounter.snapshot();

        assertThat(updated).isEqualTo(count);
        assertThat(singleSql.totalStatements()).isGreaterThanOrEqualTo(200);
        assertThat(batchSql.selectCount()).isEqualTo(1);
        assertThat(batchSql.updateCount()).isLessThanOrEqualTo(2);
        assertThat(batchSql.batchExecutions()).isGreaterThanOrEqualTo(1);
        assertThat(repo.findAll()).allSatisfy(s -> {
            assertThat(s.getCurrentBattery()).isEqualTo(89.5);
            assertThat(s.getProgress()).isEqualTo(30.0);
        });

        System.out.printf(Locale.US,
                "[IO-BENCH] simulation-service persist(100) single => %.3f ms, sql=%s | batch => %.3f ms, sql=%s%n",
                singleMs, singleSql.formatSummary(), batchMs, batchSql.formatSummary());

        HttpCallCounter httpCounter = new HttpCallCounter();
        RestClient mockRest = RestClient.builder()
                .requestFactory((uri, method) -> new org.springframework.mock.http.client.MockClientHttpRequest(method, uri) {
                    @Override
                    protected org.springframework.http.client.ClientHttpResponse executeInternal() {
                        httpCounter.record(method.name(), uri);
                        String path = uri.getRawPath();
                        boolean isBulk = path.endsWith("/online") || path.endsWith("/active");
                        byte[] bytes = (isBulk ? "[]" : "{}").getBytes(StandardCharsets.UTF_8);
                        MockClientHttpResponse resp = new MockClientHttpResponse(bytes, isBulk ? HttpStatus.OK : HttpStatus.NOT_FOUND);
                        resp.getHeaders().add(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE);
                        return resp;
                    }
                })
                .build();
        ServiceUrlConfig urls = new ServiceUrlConfig(
                new ServiceUrlConfig.TelemetryUrlConfig("http://telemetry:8089"),
                null,
                new ServiceUrlConfig.ConnectivityUrlConfig("http://telemetry:8089"),
                null);
        ExternalTakeoverDetector detector = new ExternalTakeoverDetector(
                new ConnectivityClientServiceImpl(mockRest, urls),
                new TelemetryClientServiceImpl(mockRest, urls),
                Clock.systemUTC());

        httpCounter.reset();
        for (int i = 0; i < 500; i++) {
            detector.isExternalHardwareActive("drone-" + i, "flight-" + i, null);
        }
        HttpCallCounter.Snapshot perUavHttp = httpCounter.snapshot();

        httpCounter.reset();
        for (int i = 0; i < 500; i++) {
            detector.isExternalHardwareActiveForSweep("drone-" + i, "flight-" + i, 10_000L, null);
        }
        HttpCallCounter.Snapshot sweepHttp = httpCounter.snapshot();

        assertThat(perUavHttp.totalCalls()).isGreaterThanOrEqualTo(1_000);
        assertThat(sweepHttp.totalCalls()).isEqualTo(2);
        System.out.printf(Locale.US,
                "[IO-BENCH] simulation-service takeover(500 UAVs) perUav => http=%s | sweep => http=%s%n",
                perUavHttp.formatSummary(), sweepHttp.formatSummary());
    }

    @Configuration
    @EnableTransactionManagement
    @EnableJpaRepositories(basePackageClasses = SimulationSessionRepository.class)
    static class JpaSliceConfig {

        @Bean
        LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource countingDataSource) {
            LocalContainerEntityManagerFactoryBean emf = new LocalContainerEntityManagerFactoryBean();
            emf.setDataSource(countingDataSource);
            emf.setPackagesToScan("com.utm.simulation.simulation.infrastructure.persistence.entity");
            emf.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            Properties props = new Properties();
            props.setProperty("hibernate.hbm2ddl.auto", "none");
            props.setProperty("hibernate.jdbc.batch_size", "50");
            props.setProperty("hibernate.jdbc.batch_versioned_data", "true");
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
    }
}
