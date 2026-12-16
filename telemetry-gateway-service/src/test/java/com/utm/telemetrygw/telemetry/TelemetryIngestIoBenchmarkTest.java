package com.utm.telemetrygw.telemetry;

import com.fasterxml.jackson.databind.JsonNode;
import com.utm.starter.benchmark.RedisCommandCounter;
import com.utm.starter.benchmark.SqlStatementCounter;
import com.utm.starter.config.CommonJacksonConfig;
import com.utm.telemetrygw.TelemetryGatewayLiquibaseConfiguration;
import com.utm.telemetrygw.telemetry.api.viewmodel.TelemetryIngestVm;
import com.utm.telemetrygw.telemetry.api.viewmodel.TelemetryRecordVm;
import com.utm.telemetrygw.telemetry.application.TelemetryService;
import com.utm.telemetrygw.telemetry.application.TelemetryServiceImpl;
import com.utm.telemetrygw.telemetry.application.port.EncodedTelemetry;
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
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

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
    private static final AtomicLong lastRedisBatchNanos = new AtomicLong();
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
    void measureIngestTelemetryBatch100() throws Exception {
        TelemetryService service = ctx.getBean(TelemetryService.class);
        StringRedisTemplate redisTemplate = ctx.getBean(StringRedisTemplate.class);
        ZonedDateTime base = ZonedDateTime.now(ZoneOffset.UTC);

        sqlCounter.reset();
        redisCounter.reset();
        long coldStart = System.nanoTime();
        List<TelemetryRecordVm> coldSaved = service.ingestTelemetryBatch(buildBatch(100, "cold-", base.minusSeconds(20)));
        double coldMs = (System.nanoTime() - coldStart) / 1_000_000.0;
        SqlStatementCounter.Snapshot coldSql = sqlCounter.snapshot();
        RedisCommandCounter.Snapshot coldRedis = redisCounter.snapshot();
        assertThat(coldSaved).hasSize(100);
        assertThat(coldRedis.totalCommands()).isLessThanOrEqualTo(2L);
        assertThat(coldRedis.countOf("SET")).isZero();
        System.out.printf(Locale.US,
                "[IO-BENCH] telemetry-gateway-service ingestTelemetryBatch(100, cold) => %.3f ms, redis=%s, sql=%s%n",
                coldMs, coldRedis.formatSummary(), coldSql.formatSummary());

        int runs = 10;
        double[] warmTimes = new double[runs];
        double[] redisTimes = new double[runs];
        RedisCommandCounter.Snapshot lastRedis = null;
        SqlStatementCounter.Snapshot lastSql = null;
        List<TelemetryRecordVm> lastSaved = null;
        for (int r = 0; r < runs; r++) {
            sqlCounter.reset();
            redisCounter.reset();
            lastRedisBatchNanos.set(0L);
            List<TelemetryIngestVm> batch = buildBatch(100, "b-", base.plusSeconds(r + 1L));
            long t0 = System.nanoTime();
            lastSaved = service.ingestTelemetryBatch(batch);
            warmTimes[r] = (System.nanoTime() - t0) / 1_000_000.0;
            redisTimes[r] = lastRedisBatchNanos.get() / 1_000_000.0;
            lastSql = sqlCounter.snapshot();
            lastRedis = redisCounter.snapshot();
            assertThat(lastSaved).hasSize(100);
            assertThat(lastRedis.totalCommands()).isEqualTo(1L);
            assertThat(lastRedis.countOf("EVALSHA")).isEqualTo(1L);
            assertThat(lastRedis.countOf("SET")).isZero();
            assertThat(lastSql.insertCount()).isEqualTo(2L);
            assertThat(lastSql.batchExecutions()).isEqualTo(2L);
        }
        double meanMs = Arrays.stream(warmTimes).average().orElse(0.0);
        double redisMeanMs = Arrays.stream(redisTimes).average().orElse(0.0);
        Arrays.sort(warmTimes);
        Arrays.sort(redisTimes);
        double medianMs = (warmTimes[runs / 2 - 1] + warmTimes[runs / 2]) / 2.0;
        double redisMedianMs = (redisTimes[runs / 2 - 1] + redisTimes[runs / 2]) / 2.0;
        System.out.printf(Locale.US,
                "[IO-BENCH] telemetry-gateway-service ingestTelemetryBatch(100, warm n=%d) => median=%.3f ms, mean=%.3f ms (redis median=%.3f ms, mean=%.3f ms), redis=%s, sql=%s%n",
                runs, medianMs, meanMs, redisMedianMs, redisMeanMs, lastRedis.formatSummary(), lastSql.formatSummary());

        TelemetryRecordVm sample = lastSaved.getFirst();
        String droneKey = RedisTelemetryLatestStore.droneRedisKey(sample.droneId());
        String flightKey = RedisTelemetryLatestStore.flightRedisKey(sample.flightId());
        String rawDrone = redisTemplate.opsForValue().get(droneKey);
        String rawFlight = redisTemplate.opsForValue().get(flightKey);
        JsonNode expectedNode = CommonJacksonConfig.SHARED_MAPPER.valueToTree(sample);
        JsonNode droneNode = CommonJacksonConfig.SHARED_MAPPER.readTree(rawDrone);
        JsonNode flightNode = CommonJacksonConfig.SHARED_MAPPER.readTree(rawFlight);
        assertThat(droneNode.isObject()).isTrue();
        assertThat(droneNode).isEqualTo(expectedNode);
        assertThat(flightNode).isEqualTo(expectedNode);
        assertThat(redisTemplate.getExpire(droneKey, TimeUnit.SECONDS)).isBetween(1700L, 1800L);
        assertThat(redisTemplate.getExpire(flightKey, TimeUnit.SECONDS)).isBetween(1700L, 1800L);
    }

    @Test
    void cacheLatestBatchIfNewer_outOfOrderAndCrossReplicaAndOffsets_preservesNewestMonotonically() {
        ObjectProvider<StringRedisTemplate> redisProvider = ctx.getBeanProvider(StringRedisTemplate.class);
        RedisTelemetryLatestStore replicaA = new RedisTelemetryLatestStore(redisProvider, null);
        RedisTelemetryLatestStore replicaB = new RedisTelemetryLatestStore(redisProvider, null);
        RedisTelemetryLatestStore coldReader = new RedisTelemetryLatestStore(redisProvider, null);

        String droneId = "mono-drone-1";
        String flightId = "mono-flight-1";
        ZonedDateTime t10 = ZonedDateTime.of(2026, 12, 16, 10, 0, 10, 0, ZoneOffset.UTC);
        ZonedDateTime t20 = ZonedDateTime.of(2026, 12, 16, 10, 0, 20, 0, ZoneOffset.UTC);
        ZonedDateTime t30 = ZonedDateTime.of(2026, 12, 16, 10, 0, 30, 0, ZoneOffset.UTC);
        ZonedDateTime t30Plus1Ns = ZonedDateTime.of(2026, 12, 16, 10, 0, 30, 1, ZoneOffset.UTC);
        ZonedDateTime t15Offset = t10.plusSeconds(5).withZoneSameInstant(ZoneOffset.ofHours(7));
        ZonedDateTime t40Offset = t30.plusSeconds(10).withZoneSameInstant(ZoneOffset.ofHours(7));

        replicaA.cacheLatestIfNewer(sampleVm("r-null", droneId, flightId, null));
        replicaA.cacheLatestBatchIfNewer(List.of(
                replicaA.encode(sampleVm("r-10", droneId, flightId, t10)),
                replicaA.encode(sampleVm("r-30", droneId, flightId, t30)),
                replicaA.encode(sampleVm("r-20", droneId, flightId, t20))));

        replicaB.cacheLatestBatchIfNewer(List.of(
                replicaB.encode(sampleVm("r-15-off", droneId, flightId, t15Offset)),
                replicaB.encode(sampleVm("r-30-dup", droneId, flightId, t30)),
                replicaB.encode(sampleVm("r-null-late", droneId, flightId, null))));

        Optional<TelemetryRecordVm> afterStale = coldReader.getLatestByDroneId(droneId);
        assertThat(afterStale).isPresent();
        assertThat(afterStale.get().id()).isEqualTo("r-30");
        assertThat(coldReader.getLatestByFlightId(flightId)).get().extracting(TelemetryRecordVm::id).isEqualTo("r-30");

        replicaB.cacheLatestIfNewer(sampleVm("r-30-1ns", droneId, flightId, t30Plus1Ns));
        assertThat(new RedisTelemetryLatestStore(redisProvider, null).getLatestByDroneId(droneId))
                .get().extracting(TelemetryRecordVm::id).isEqualTo("r-30-1ns");

        replicaB.cacheLatestIfNewer(sampleVm("r-40-off", droneId, flightId, t40Offset));
        assertThat(new RedisTelemetryLatestStore(redisProvider, null).getLatestByDroneId(droneId))
                .get().extracting(TelemetryRecordVm::id).isEqualTo("r-40-off");
        assertThat(new RedisTelemetryLatestStore(redisProvider, null).getLatestByFlightId(flightId))
                .get().extracting(TelemetryRecordVm::id).isEqualTo("r-40-off");
    }

    private static TelemetryRecordVm sampleVm(String id, String droneId, String flightId, ZonedDateTime timestamp) {
        return new TelemetryRecordVm(
                id, droneId, flightId, 10.77, 106.70, 80.0, 12.0, 90.0, 0.0, 0.0, 90.0, 80.0, timestamp);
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
            RedisTelemetryLatestStore delegate = new RedisTelemetryLatestStore(redisProvider, null);
            return new TelemetryLatestStore() {
                @Override
                public void cacheLatestIfNewer(TelemetryRecordVm vm) { delegate.cacheLatestIfNewer(vm); }
                @Override
                public void cacheLatestBatchIfNewer(List<EncodedTelemetry> records) {
                    long start = System.nanoTime();
                    delegate.cacheLatestBatchIfNewer(records);
                    lastRedisBatchNanos.addAndGet(System.nanoTime() - start);
                }
                @Override
                public EncodedTelemetry encode(TelemetryRecordVm vm) { return delegate.encode(vm); }
                @Override
                public Optional<TelemetryRecordVm> getLatestByDroneId(String droneId) { return delegate.getLatestByDroneId(droneId); }
                @Override
                public Optional<TelemetryRecordVm> getLatestByFlightId(String flightId) { return delegate.getLatestByFlightId(flightId); }
                @Override
                public List<TelemetryRecordVm> getActiveSnapshots(ZonedDateTime cutoff, Supplier<List<TelemetryRecordVm>> loader) {
                    return delegate.getActiveSnapshots(cutoff, loader);
                }
            };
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
