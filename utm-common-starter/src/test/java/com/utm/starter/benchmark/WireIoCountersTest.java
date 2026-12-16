package com.utm.starter.benchmark;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;
import java.net.URI;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Unit Tests: Wire I/O Counters and Thread Allocation Meter")
class WireIoCountersTest {

    @Test
    @DisplayName("RedisCommandCounter aggregates commands by uppercase name and resets cleanly")
    void redisCommandCounter_recordsAndResetsCounts() {
        RedisCommandCounter counter = new RedisCommandCounter();
        counter.record("get");
        counter.record("GET");
        counter.record("hset");
        counter.record("expire");

        RedisCommandCounter.Snapshot snap = counter.snapshot();
        assertThat(snap.totalCommands()).isEqualTo(4L);
        assertThat(snap.countOf("GET")).isEqualTo(2L);
        assertThat(snap.countOf("HSET")).isEqualTo(1L);
        assertThat(snap.countOf("EXPIRE")).isEqualTo(1L);
        assertThat(snap.formatSummary()).contains("total=4");

        counter.reset();
        assertThat(counter.totalCommands()).isZero();
        assertThat(counter.countOf("GET")).isZero();
    }

    @Test
    @DisplayName("SqlStatementCounter tracks SELECT, FOR UPDATE, INSERT, UPDATE, and batch statements over JDBC DataSource")
    void sqlStatementCounter_wrapsDataSourceAndClassifiesStatements() throws Exception {
        DriverManagerDataSource raw = new DriverManagerDataSource(
                "jdbc:h2:mem:sql_counter_test;DB_CLOSE_DELAY=-1", "sa", "");
        SqlStatementCounter counter = new SqlStatementCounter();
        DataSource wrapped = counter.wrap(raw);

        try (Connection conn = wrapped.getConnection();
             Statement stmt = conn.createStatement()) {
            stmt.execute("CREATE TABLE IF NOT EXISTS sample_items (id INT PRIMARY KEY, label VARCHAR(64))");
        }
        counter.reset();

        try (Connection conn = wrapped.getConnection()) {
            try (PreparedStatement insert = conn.prepareStatement("INSERT INTO sample_items (id, label) VALUES (?, ?)")) {
                insert.setInt(1, 1);
                insert.setString(2, "alpha");
                insert.addBatch();
                insert.setInt(1, 2);
                insert.setString(2, "beta");
                insert.addBatch();
                insert.executeBatch();
            }
            try (PreparedStatement select = conn.prepareStatement("SELECT id, label FROM sample_items WHERE id = ?")) {
                select.setInt(1, 1);
                select.executeQuery().close();
            }
            try (PreparedStatement lock = conn.prepareStatement("SELECT id FROM sample_items WHERE id = ? FOR UPDATE")) {
                lock.setInt(1, 1);
                lock.executeQuery().close();
            }
            try (PreparedStatement update = conn.prepareStatement("UPDATE sample_items SET label = ? WHERE id = ?")) {
                update.setString(1, "gamma");
                update.setInt(2, 1);
                update.executeUpdate();
            }
        }

        SqlStatementCounter.Snapshot snap = counter.snapshot();
        assertThat(snap.totalStatements()).isEqualTo(4L);
        assertThat(snap.insertCount()).isEqualTo(1L);
        assertThat(snap.batchExecutions()).isEqualTo(1L);
        assertThat(snap.selectCount()).isEqualTo(2L);
        assertThat(snap.selectForUpdateCount()).isEqualTo(1L);
        assertThat(snap.updateCount()).isEqualTo(1L);
        assertThat(snap.deleteCount()).isZero();
    }

    @Test
    @DisplayName("HttpCallCounter counts methods, normalized paths, and query targets")
    void httpCallCounter_recordsMethodPathAndQueryTargets() {
        HttpCallCounter counter = new HttpCallCounter();
        counter.record("GET", URI.create("http://flight-ops:8086/api/v1/flights?limit=0"));
        counter.record("GET", URI.create("http://flight-ops:8086/api/v1/flights/f-1"));
        counter.record("POST", "/api/v1/airspace/check-path");

        HttpCallCounter.Snapshot snap = counter.snapshot();
        assertThat(snap.totalCalls()).isEqualTo(3L);
        assertThat(snap.byMethod()).containsEntry("GET", 2L).containsEntry("POST", 1L);
        assertThat(snap.countByPathPrefix("/api/v1/flights")).isEqualTo(2L);
        assertThat(snap.countMatchingTarget("limit=0")).isEqualTo(1L);

        counter.reset();
        assertThat(counter.totalCalls()).isZero();
    }

    @Test
    @DisplayName("ThreadAllocationMeter measures non-negative bytes and elapsed time on OpenJDK")
    void threadAllocationMeter_measuresAllocationAndLatency() {
        assertThat(ThreadAllocationMeter.isSupported()).isTrue();
        ThreadAllocationMeter.Measurement<byte[]> measurement =
                ThreadAllocationMeter.measure(() -> new byte[4096]);
        assertThat(measurement.value()).hasSize(4096);
        assertThat(measurement.elapsedNanos()).isGreaterThanOrEqualTo(0L);
        assertThat(measurement.allocatedBytes()).isGreaterThanOrEqualTo(4096L);

        long avgBytes = ThreadAllocationMeter.measureAverageBytesPerOp(() -> {
            byte[] buf = new byte[1024];
            assertThat(buf.length).isEqualTo(1024);
        }, 5, 20);
        assertThat(avgBytes).isGreaterThanOrEqualTo(0L);
    }
}
