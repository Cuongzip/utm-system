package com.utm.telemetrygw.telemetry;

import com.utm.starter.benchmark.RedisCommandCounter;
import com.utm.starter.benchmark.SqlStatementCounter;
import com.utm.telemetrygw.TelemetryGatewayLiquibaseConfiguration;
import com.utm.telemetrygw.telemetry.api.viewmodel.TelemetryIngestVm;
import com.utm.telemetrygw.telemetry.api.viewmodel.TelemetryRecordVm;
import com.utm.telemetrygw.telemetry.application.TelemetryService;
import com.utm.telemetrygw.telemetry.application.TelemetryServiceImpl;
import com.utm.telemetrygw.telemetry.application.port.TelemetryLatestStore;
import com.utm.telemetrygw.telemetry.application.port.TelemetrySideEffectPublisher;
import com.utm.telemetrygw.telemetry.domain.policy.AstmTelemetryNormalizationPolicy;
import com.utm.telemetrygw.telemetry.infrastructure.cache.RedisTelemetryLatestStore;
import com.utm.telemetrygw.telemetry.infrastructure.mapper.TelemetryMapper;
import com.utm.telemetrygw.telemetry.infrastructure.persistence.repository.TelemetryRecordRepository;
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
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import javax.sql.DataSource;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

@DisplayName("I/O Benchmark: telemetry-gateway-service ingestTelemetryBatch Redis & PostgreSQL")
@EnabledIfSystemProperty(named = "benchmark.run", matches = "true")
class TelemetryIngestIoBenchmarkTest {

    private static PostgreSQLContainer postgres;
    private static GenericContainer<?> redis;
    private static HikariDataSource rawDataSource;
    private static SqlStatementCounter sqlCounter;
    private static RedisCommandCounter redisCounter;
    private static LettuceConnectionFactory redisFactory;
    private static AnnotationConfigApplicationContext ctx;

    @BeforeAll
    static void startInfrastructure() throws Exception {
        postgres = new PostgreSQLContainer("postgres:16-alpine")
                .withDatabaseName("utm_telemetry")
                .withUsername("utm")
                .withPassword("utm");
        postgres.start();
        redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);
        redis.start();

        String jdbcUrl = postgres.getJdbcUrl();
        jdbcUrl += jdbcUrl.contains("?") ? "&reWriteBatchedInserts=true" : "?reWriteBatchedInserts=true";
        HikariConfig hc = new HikariConfig();
        hc.setJdbcUrl(jdbcUrl);
        hc.setUsername(postgres.getUsername());
        hc.setPassword(postgres.getPassword());
        hc.setMaximumPoolSize(4);
        rawDataSource = new HikariDataSource(hc);

        SpringLiquibase liquibase = new TelemetryGatewayLiquibaseConfiguration()
                .telemetryGatewayMultiSchemaLiquibase(rawDataSource);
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

        ctx = new AnnotationConfigApplicationContext();
        ctx.registerBean("countingDataSource", DataSource.class, () -> sqlCounter.wrap(rawDataSource));
        ctx.registerBean(StringRedisTemplate.class, () -> template);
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
    void measureIngestTelemetryBatch100() {
        TelemetryService service = ctx.getBean(TelemetryService.class);
        ZonedDateTime base = ZonedDateTime.now(ZoneOffset.UTC);

        service.ingestTelemetryBatch(buildBatch(5, "warm-", base.minusSeconds(10)));
        sqlCounter.reset();
        redisCounter.reset();

        List<TelemetryIngestVm> batch = buildBatch(100, "b-", base);
        long t0 = System.nanoTime();
        List<TelemetryRecordVm> saved = service.ingestTelemetryBatch(batch);
        double elapsedMs = (System.nanoTime() - t0) / 1_000_000.0;
        SqlStatementCounter.Snapshot sql = sqlCounter.snapshot();
        RedisCommandCounter.Snapshot redisSnap = redisCounter.snapshot();

        assertThat(saved).hasSize(100);
        System.out.printf(Locale.US,
                "[IO-BENCH] telemetry-gateway-service ingestTelemetryBatch(100) => %.3f ms, redis=%s, sql=%s%n",
                elapsedMs, redisSnap.formatSummary(), sql.formatSummary());
        assertThat(redisSnap.countOf("SET")).isGreaterThanOrEqualTo(200L);
    }

    private static List<TelemetryIngestVm> buildBatch(int count, String prefix, ZonedDateTime base) {
        List<TelemetryIngestVm> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            list.add(new TelemetryIngestVm(
                    prefix + "drone-" + i, prefix + "flight-" + i,
                    10.77 + i * 0.0002, 106.70 + i * 0.0002, 65.0, 14.0, 90.0, 1.0, 0.0, 90.0, 82.0,
                    base.plusNanos(i * 1_000_000L), 65.0, 0.2, 48.0, 33.0, 220.0, 88.0, 1.0, 14,
                    "AUTO", "ACTIVE", "SIMULATOR", null, null, null));
        }
        return list;
    }

    @Configuration
    @EnableTransactionManagement
    @EnableJpaRepositories(basePackageClasses = TelemetryRecordRepository.class)
    static class JpaSliceConfig {

        @Bean
        LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource countingDataSource) {
            LocalContainerEntityManagerFactoryBean emf = new LocalContainerEntityManagerFactoryBean();
            emf.setDataSource(countingDataSource);
            emf.setPackagesToScan("com.utm.telemetrygw.telemetry.infrastructure.persistence.entity");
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
        TelemetryLatestStore latestStore(ObjectProvider<StringRedisTemplate> redisProvider) {
            return new RedisTelemetryLatestStore(redisProvider, null);
        }

        @Bean
        TelemetryService telemetryService(TelemetryRecordRepository repo, TelemetryLatestStore latestStore) {
            return new TelemetryServiceImpl(
                    repo, Mappers.getMapper(TelemetryMapper.class),
                    new AstmTelemetryNormalizationPolicy(), latestStore,
                    mock(TelemetrySideEffectPublisher.class));
        }
    }
}
