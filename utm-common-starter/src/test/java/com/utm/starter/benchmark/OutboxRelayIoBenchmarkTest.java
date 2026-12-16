package com.utm.starter.benchmark;

import com.utm.starter.benchmark.SqlStatementCounter.Snapshot;
import com.utm.starter.outbox.JdbcOutboxEventRepository;
import com.utm.starter.outbox.OutboxPublisher;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("I/O Benchmark: OutboxPublisher.relayPendingBatch on PostgreSQL")
@EnabledIfSystemProperty(named = "benchmark.run", matches = "true")
class OutboxRelayIoBenchmarkTest {

    private static PostgreSQLContainer postgres;
    private static HikariDataSource pooledRaw;
    private static SqlStatementCounter sqlCounter;
    private static JdbcTemplate jdbcTemplate;
    private static JdbcOutboxEventRepository repository;
    private static SqlStatementCounter pooledSqlCounter;
    private static JdbcOutboxEventRepository pooledRepository;

    @BeforeAll
    static void startPostgres() {
        postgres = new PostgreSQLContainer("postgres:16-alpine")
                .withDatabaseName("utm_bench")
                .withUsername("utm")
                .withPassword("utm");
        postgres.start();

        DriverManagerDataSource raw = new DriverManagerDataSource(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        sqlCounter = new SqlStatementCounter();
        DataSource wrapped = sqlCounter.wrap(raw);
        jdbcTemplate = new JdbcTemplate(wrapped);
        jdbcTemplate.execute("""
                CREATE TABLE outbox_event (
                    id VARCHAR(36) PRIMARY KEY NOT NULL,
                    aggregate_type VARCHAR(100) NOT NULL,
                    aggregate_id VARCHAR(100) NOT NULL,
                    event_type VARCHAR(100) NOT NULL,
                    topic VARCHAR(200) NOT NULL,
                    payload TEXT NOT NULL,
                    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
                    retry_count INTEGER NOT NULL DEFAULT 0,
                    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    published_at TIMESTAMPTZ,
                    last_error VARCHAR(1000),
                    CONSTRAINT chk_outbox_event_status CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED'))
                )
                """);
        jdbcTemplate.execute("CREATE INDEX idx_outbox_status_created ON outbox_event (status, created_at)");
        repository = new JdbcOutboxEventRepository(jdbcTemplate, "outbox_event");

        HikariConfig hc = new HikariConfig();
        hc.setJdbcUrl(postgres.getJdbcUrl());
        hc.setUsername(postgres.getUsername());
        hc.setPassword(postgres.getPassword());
        hc.setMaximumPoolSize(8);
        hc.setMinimumIdle(4);
        pooledRaw = new HikariDataSource(hc);
        pooledSqlCounter = new SqlStatementCounter();
        pooledRepository = new JdbcOutboxEventRepository(new JdbcTemplate(pooledSqlCounter.wrap(pooledRaw)), "outbox_event");
    }

    @AfterAll
    static void stopPostgres() {
        if (pooledRaw != null) {
            pooledRaw.close();
        }
        if (postgres != null) {
            postgres.stop();
        }
    }

    @BeforeEach
    void truncateTable() {
        jdbcTemplate.execute("TRUNCATE TABLE outbox_event");
    }

    @Test
    void measureRelayPendingBatch100() {
        seedRows(100, "dm-", "PENDING", 0);
        OutboxPublisher dmPublisher = new OutboxPublisher(repository, event -> {
        });
        sqlCounter.reset();
        long dmStart = System.nanoTime();
        int dmPublished = dmPublisher.relayPendingBatch(100);
        double dmElapsedMs = (System.nanoTime() - dmStart) / 1_000_000.0;
        Snapshot dmSnap = sqlCounter.snapshot();

        assertThat(dmPublished).isEqualTo(100);
        assertThat(dmSnap.totalStatements()).isLessThanOrEqualTo(3L);
        assertThat(dmSnap.selectForUpdateCount()).isEqualTo(1L);
        assertThat(dmSnap.updateCount()).isEqualTo(1L);
        System.out.printf(Locale.US,
                "[IO-BENCH] utm-common-starter OutboxPublisher.relayPendingBatch(100, DriverManagerDataSource) => %.3f ms, sql=%s%n",
                dmElapsedMs, dmSnap.formatSummary());

        OutboxPublisher pooledPublisher = new OutboxPublisher(pooledRepository, event -> {
        });
        int runs = 10;
        double[] times = new double[runs];
        Snapshot lastSnap = null;
        for (int r = 0; r < runs; r++) {
            jdbcTemplate.execute("TRUNCATE TABLE outbox_event");
            seedRows(100, "p" + r + "-", "PENDING", 0);
            pooledSqlCounter.reset();
            long t0 = System.nanoTime();
            int published = pooledPublisher.relayPendingBatch(100);
            times[r] = (System.nanoTime() - t0) / 1_000_000.0;
            lastSnap = pooledSqlCounter.snapshot();
            assertThat(published).isEqualTo(100);
            assertThat(lastSnap.totalStatements()).isLessThanOrEqualTo(3L);
            assertThat(lastSnap.selectForUpdateCount()).isEqualTo(1L);
            assertThat(lastSnap.updateCount()).isEqualTo(1L);
        }
        double meanMs = Arrays.stream(times).average().orElse(0.0);
        Arrays.sort(times);
        double medianMs = (times[runs / 2 - 1] + times[runs / 2]) / 2.0;
        System.out.printf(Locale.US,
                "[IO-BENCH] utm-common-starter OutboxPublisher.relayPendingBatch(100, HikariCP n=%d) => median=%.3f ms, mean=%.3f ms, sql=%s%n",
                runs, medianMs, meanMs, lastSnap.formatSummary());

        jdbcTemplate.execute("TRUNCATE TABLE outbox_event");
        seedRows(100, "mix-", "PENDING", 0);
        OutboxPublisher mixedPublisher = new OutboxPublisher(pooledRepository, event -> {
            if (event.id().endsWith("0")) {
                throw new IllegalStateException("transient broker error");
            }
            if (event.id().endsWith("5")) {
                throw new IllegalStateException((String) null);
            }
        });
        pooledSqlCounter.reset();
        int mixedPublished = mixedPublisher.relayPendingBatch(100);
        Snapshot mixedSnap = pooledSqlCounter.snapshot();
        assertThat(mixedPublished).isEqualTo(80);
        assertThat(mixedSnap.totalStatements()).isEqualTo(3L);
        assertThat(mixedSnap.selectForUpdateCount()).isEqualTo(1L);
        assertThat(mixedSnap.updateCount()).isEqualTo(2L);
        Map<String, Object> nullErrRow = jdbcTemplate.queryForMap(
                "SELECT status, retry_count, last_error FROM outbox_event WHERE id = 'mix-5'");
        assertThat(nullErrRow.get("status")).isEqualTo("FAILED");
        assertThat(nullErrRow.get("retry_count")).isEqualTo(1);
        assertThat(nullErrRow.get("last_error")).isNull();
        System.out.printf(Locale.US,
                "[IO-BENCH] utm-common-starter OutboxPublisher.relayPendingBatch(100, mixed 80 ok / 20 fail) => sql=%s%n",
                mixedSnap.formatSummary());
    }

    @Test
    void relayPendingBatch_concurrentFourWorkers_500EventsPlusPoisonPills_exactOnceAndZeroRepolls() throws Exception {
        int pendingCount = 500;
        int poisonCount = 10;
        int maxRetries = 5;
        seedRows(pendingCount, "evt-", "PENDING", 0);
        seedRows(poisonCount, "poison-", "FAILED", maxRetries);

        Set<String> deliveredIds = ConcurrentHashMap.newKeySet();
        AtomicInteger totalDeliveries = new AtomicInteger();
        AtomicInteger poisonDeliveries = new AtomicInteger();
        AtomicInteger duplicateDeliveries = new AtomicInteger();

        OutboxPublisher publisher = new OutboxPublisher(pooledRepository, event -> {
            try {
                Thread.sleep(2);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(ex);
            }
            totalDeliveries.incrementAndGet();
            if (event.id().startsWith("poison-")) {
                poisonDeliveries.incrementAndGet();
            }
            if (!deliveredIds.add(event.id())) {
                duplicateDeliveries.incrementAndGet();
            }
        }, maxRetries);

        int workers = 4;
        CountDownLatch ready = new CountDownLatch(workers);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger totalRelayed = new AtomicInteger();
        try (ExecutorService exec = Executors.newFixedThreadPool(workers)) {
            List<Future<?>> futures = new ArrayList<>();
            for (int w = 0; w < workers; w++) {
                futures.add(exec.submit(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    int emptyRounds = 0;
                    while (emptyRounds < 2) {
                        int count = publisher.relayPendingBatch(25);
                        if (count > 0) {
                            totalRelayed.addAndGet(count);
                            emptyRounds = 0;
                        } else {
                            emptyRounds++;
                        }
                    }
                    return null;
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        }

        assertThat(totalRelayed.get()).isEqualTo(pendingCount);
        assertThat(totalDeliveries.get()).isEqualTo(pendingCount);
        assertThat(deliveredIds).hasSize(pendingCount);
        assertThat(duplicateDeliveries.get()).isZero();
        assertThat(poisonDeliveries.get()).isZero();

        Integer publishedDb = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_event WHERE status = 'PUBLISHED'", Integer.class);
        Integer failedDb = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_event WHERE status = 'FAILED' AND retry_count = ?", Integer.class, maxRetries);
        assertThat(publishedDb).isEqualTo(pendingCount);
        assertThat(failedDb).isEqualTo(poisonCount);

        pooledSqlCounter.reset();
        assertThat(publisher.relayPendingBatch(100)).isZero();
        assertThat(pooledSqlCounter.snapshot().updateCount()).isZero();
        System.out.printf(Locale.US,
                "[IO-BENCH] utm-common-starter OutboxPublisher concurrent 4-worker (500 pending + 10 poison) => delivered=%d, unique=%d, duplicates=%d, poisonDelivered=%d%n",
                totalDeliveries.get(), deliveredIds.size(), duplicateDeliveries.get(), poisonDeliveries.get());
    }

    private static void seedRows(int count, String prefix, String status, int retryCount) {
        Instant base = Instant.parse("2026-12-16T08:00:00Z");
        List<Object[]> batchArgs = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            batchArgs.add(new Object[]{
                    prefix + i,
                    "Flight",
                    "flight-" + i,
                    "FLIGHT_STATUS_CHANGED",
                    "utm.flight.lifecycle",
                    "{\"flightId\":\"flight-" + i + "\"}",
                    status,
                    retryCount,
                    Timestamp.from(base.plusMillis(i)),
                    null,
                    "FAILED".equals(status) ? "quarantined" : null
            });
        }
        jdbcTemplate.batchUpdate(
                "INSERT INTO outbox_event (id, aggregate_type, aggregate_id, event_type, topic, payload, status, retry_count, created_at, published_at, last_error)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                batchArgs);
    }
}
