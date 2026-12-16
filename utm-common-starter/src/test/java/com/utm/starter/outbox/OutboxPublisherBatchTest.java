package com.utm.starter.outbox;

import com.utm.starter.autoconfigure.UtmOutboxAutoConfiguration;
import com.utm.starter.benchmark.SqlStatementCounter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("Unit Tests: OutboxPublisher Batch Claim, Poison-Pill Guard & Pipelined Kafka Sender")
class OutboxPublisherBatchTest {

    private SingleConnectionDataSource rawDataSource;
    private SqlStatementCounter sqlCounter;
    private JdbcTemplate jdbcTemplate;
    private JdbcOutboxEventRepository repository;

    @BeforeEach
    void setUp() {
        String dbName = "outbox_batch_" + UUID.randomUUID().toString().replace("-", "");
        rawDataSource = new SingleConnectionDataSource(
                "jdbc:h2:mem:" + dbName + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
                "sa", "", true);
        sqlCounter = new SqlStatementCounter();
        jdbcTemplate = new JdbcTemplate(sqlCounter.wrap(rawDataSource));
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
                    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    published_at TIMESTAMP WITH TIME ZONE,
                    last_error VARCHAR(1000),
                    CONSTRAINT chk_outbox_status CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED'))
                )
                """);
        repository = new JdbcOutboxEventRepository(jdbcTemplate, "outbox_event");
    }

    @AfterEach
    void tearDown() {
        if (rawDataSource != null) {
            rawDataSource.destroy();
        }
    }

    @Test
    @DisplayName("Relays 100 pending rows in 2 SQL statements (1 FOR UPDATE claim + 1 batch UPDATE)")
    void relayPendingBatch_100PendingRows_usesTwoSqlStatements() {
        Instant base = Instant.parse("2026-12-16T08:00:00Z");
        for (int i = 0; i < 100; i++) {
            repository.save(new OutboxEvent(
                    "evt-" + i, "Flight", "flt-" + i, "FLIGHT_STARTED", "utm.flight.events",
                    "{\"i\":" + i + "}", OutboxEvent.OutboxStatus.PENDING, 0, base.plusMillis(i), null, null));
        }

        OutboxPublisher publisher = new OutboxPublisher(repository, event -> {
        });
        sqlCounter.reset();

        int published = publisher.relayPendingBatch(100);
        SqlStatementCounter.Snapshot snap = sqlCounter.snapshot();

        assertThat(published).isEqualTo(100);
        assertThat(snap.totalStatements()).isEqualTo(2L);
        assertThat(snap.selectCount()).isEqualTo(1L);
        assertThat(snap.selectForUpdateCount()).isEqualTo(1L);
        assertThat(snap.updateCount()).isEqualTo(1L);
        Integer remaining = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_event WHERE status <> 'PUBLISHED'", Integer.class);
        assertThat(remaining).isZero();
    }

    @Test
    @DisplayName("Handles mixed success, failure, oversized error truncation, and null error in 3 SQL statements")
    void relayPendingBatch_mixedSuccessAndFailure_usesThreeSqlStatements() {
        Instant base = Instant.parse("2026-12-16T08:00:00Z");
        repository.save(new OutboxEvent("ok-1", "Flight", "f1", "EV", "t", "{}", OutboxEvent.OutboxStatus.PENDING, 0, base, null, null));
        repository.save(new OutboxEvent("ok-2", "Flight", "f2", "EV", "t", "{}", OutboxEvent.OutboxStatus.PENDING, 0, base.plusMillis(1), null, null));
        repository.save(new OutboxEvent("fail-long", "Flight", "f3", "EV", "t", "{}", OutboxEvent.OutboxStatus.PENDING, 0, base.plusMillis(2), null, null));
        repository.save(new OutboxEvent("fail-null", "Flight", "f4", "EV", "t", "{}", OutboxEvent.OutboxStatus.PENDING, 0, base.plusMillis(3), null, null));

        String longError = "E".repeat(1500);
        OutboxPublisher publisher = new OutboxPublisher(repository, event -> {
            if ("fail-long".equals(event.id())) {
                throw new IllegalStateException(longError);
            }
            if ("fail-null".equals(event.id())) {
                throw new IllegalStateException((String) null);
            }
        });
        sqlCounter.reset();

        int published = publisher.relayPendingBatch(10);
        SqlStatementCounter.Snapshot snap = sqlCounter.snapshot();

        assertThat(published).isEqualTo(2);
        assertThat(snap.totalStatements()).isEqualTo(3L);
        assertThat(snap.selectCount()).isEqualTo(1L);
        assertThat(snap.updateCount()).isEqualTo(2L);

        Map<String, Object> longRow = jdbcTemplate.queryForMap(
                "SELECT status, retry_count, last_error FROM outbox_event WHERE id = 'fail-long'");
        assertThat(longRow.get("status")).isEqualTo("FAILED");
        assertThat(longRow.get("retry_count")).isEqualTo(1);
        assertThat((String) longRow.get("last_error")).hasSize(1000);

        Map<String, Object> nullRow = jdbcTemplate.queryForMap(
                "SELECT status, retry_count, last_error FROM outbox_event WHERE id = 'fail-null'");
        assertThat(nullRow.get("status")).isEqualTo("FAILED");
        assertThat(nullRow.get("retry_count")).isEqualTo(1);
        assertThat(nullRow.get("last_error")).isNull();
    }

    @Test
    @DisplayName("Quarantines poison-pill rows once retry_count reaches maxRetries with zero further re-polls")
    void relayPendingBatch_poisonPillReachesMaxRetries_stopsClaiming() {
        repository.save(new OutboxEvent(
                "poison-1", "Flight", "f-bad", "EV", "t", "{}", OutboxEvent.OutboxStatus.PENDING, 0,
                Instant.parse("2026-12-16T08:00:00Z"), null, null));

        AtomicInteger attempts = new AtomicInteger();
        OutboxPublisher publisher = new OutboxPublisher(repository, event -> {
            attempts.incrementAndGet();
            throw new RuntimeException("permanent serialization error");
        }, 3);

        assertThat(publisher.relayPendingBatch(10)).isZero();
        assertThat(publisher.relayPendingBatch(10)).isZero();
        assertThat(publisher.relayPendingBatch(10)).isZero();
        assertThat(attempts.get()).isEqualTo(3);

        sqlCounter.reset();
        assertThat(publisher.relayPendingBatch(10)).isZero();
        assertThat(attempts.get()).isEqualTo(3);
        assertThat(sqlCounter.snapshot().updateCount()).isZero();
    }

    @Test
    @DisplayName("KafkaOutboxEventSender submits all futures before awaiting and reports only failed event IDs")
    @SuppressWarnings("unchecked")
    void kafkaOutboxEventSender_sendBatch_pipelinesAllSendsBeforeAwaiting() {
        KafkaTemplate<String, Object> kafkaTemplate = mock(KafkaTemplate.class);
        List<CompletableFuture<SendResult<String, Object>>> futures = new ArrayList<>();
        AtomicInteger dispatched = new AtomicInteger();
        when(kafkaTemplate.send(any(), any(), any())).thenAnswer(inv -> {
            dispatched.incrementAndGet();
            CompletableFuture<SendResult<String, Object>> f = new CompletableFuture<>();
            futures.add(f);
            if (futures.size() == 5) {
                futures.get(0).complete(null);
                futures.get(1).complete(null);
                futures.get(2).completeExceptionally(new RuntimeException("broker timeout"));
                futures.get(3).complete(null);
                futures.get(4).complete(null);
            }
            return f;
        });

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(UtmOutboxAutoConfiguration.class))
                .withPropertyValues("utm.outbox.enabled=true", "utm.outbox.send-timeout-ms=5000")
                .withBean(JdbcTemplate.class, () -> jdbcTemplate)
                .withBean(KafkaTemplate.class, () -> kafkaTemplate)
                .run(context -> {
                    OutboxEventSender sender = context.getBean(OutboxEventSender.class);
                    List<OutboxEvent> batch = new ArrayList<>();
                    for (int i = 0; i < 5; i++) {
                        batch.add(OutboxEvent.pending("Flight", "f-" + i, "EV", "utm.flight.events", "{\"i\":" + i + "}"));
                    }
                    Map<String, String> failures = sender.sendBatch(batch);
                    assertThat(dispatched.get()).isEqualTo(5);
                    assertThat(failures).containsOnlyKeys(batch.get(2).id());
                    assertThat(failures.get(batch.get(2).id())).contains("broker timeout");
                });
    }
}
