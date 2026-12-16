package com.utm.starter.benchmark;

import com.utm.starter.benchmark.SqlStatementCounter.Snapshot;
import com.utm.starter.outbox.JdbcOutboxEventRepository;
import com.utm.starter.outbox.OutboxEvent;
import com.utm.starter.outbox.OutboxPublisher;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("I/O Benchmark: OutboxPublisher.relayPendingBatch on PostgreSQL")
@EnabledIfSystemProperty(named = "benchmark.run", matches = "true")
class OutboxRelayIoBenchmarkTest {

    private static PostgreSQLContainer postgres;
    private static SqlStatementCounter sqlCounter;
    private static JdbcTemplate jdbcTemplate;
    private static JdbcOutboxEventRepository repository;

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
                    last_error VARCHAR(1000)
                )
                """);
        jdbcTemplate.execute("CREATE INDEX idx_outbox_status_created ON outbox_event (status, created_at)");
        repository = new JdbcOutboxEventRepository(jdbcTemplate, "outbox_event");
    }

    @AfterAll
    static void stopPostgres() {
        if (postgres != null) {
            postgres.stop();
        }
    }

    @Test
    void measureRelayPendingBatch100() {
        Instant base = Instant.parse("2026-12-16T08:00:00Z");
        for (int i = 0; i < 100; i++) {
            repository.save(new OutboxEvent(
                    UUID.randomUUID().toString(),
                    "Flight",
                    "flight-" + i,
                    "FLIGHT_STATUS_CHANGED",
                    "utm.flight.lifecycle",
                    "{\"flightId\":\"flight-" + i + "\"}",
                    OutboxEvent.OutboxStatus.PENDING,
                    0,
                    base.plusMillis(i),
                    null,
                    null));
        }

        OutboxPublisher publisher = new OutboxPublisher(repository, event -> {
        });
        sqlCounter.reset();

        long t0 = System.nanoTime();
        int published = publisher.relayPendingBatch(100);
        double elapsedMs = (System.nanoTime() - t0) / 1_000_000.0;
        Snapshot snap = sqlCounter.snapshot();

        assertThat(published).isEqualTo(100);
        System.out.printf(Locale.US,
                "[IO-BENCH] utm-common-starter OutboxPublisher.relayPendingBatch(100) => %.3f ms, sql=%s%n",
                elapsedMs, snap.formatSummary());
    }
}
