package com.utm.starter.outbox;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.regex.Pattern;

public class JdbcOutboxEventRepository implements OutboxEventRepository {

    private static final Pattern SAFE_IDENTIFIER = Pattern.compile("^[a-zA-Z_][a-zA-Z0-9_.]*$");
    private static final int MAX_ERROR_LENGTH = 1000;
    private static final int PUBLISHED_BATCH_CHUNK_SIZE = 500;
    private static final int FAILED_BATCH_CHUNK_SIZE = 250;

    private static final RowMapper<OutboxEvent> ROW_MAPPER = (rs, rowNum) -> {
        Timestamp createdTs = rs.getTimestamp("created_at");
        Timestamp publishedTs = rs.getTimestamp("published_at");
        return new OutboxEvent(
                rs.getString("id"),
                rs.getString("aggregate_type"),
                rs.getString("aggregate_id"),
                rs.getString("event_type"),
                rs.getString("topic"),
                rs.getString("payload"),
                OutboxEvent.OutboxStatus.valueOf(rs.getString("status")),
                rs.getInt("retry_count"),
                createdTs != null ? createdTs.toInstant() : Instant.now(),
                publishedTs != null ? publishedTs.toInstant() : null,
                rs.getString("last_error")
        );
    };

    private final JdbcTemplate jdbcTemplate;
    private final String tableName;
    private volatile TransactionTemplate fallbackTxTemplate;
    private volatile boolean fallbackTxInitialized;

    public JdbcOutboxEventRepository(JdbcTemplate jdbcTemplate, String tableName) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate must not be null");
        if (tableName == null || !SAFE_IDENTIFIER.matcher(tableName).matches()) {
            throw new IllegalArgumentException("Unsafe outbox table identifier: " + tableName);
        }
        this.tableName = tableName;
    }

    @Override
    public OutboxEvent save(OutboxEvent event) {
        Objects.requireNonNull(event, "event must not be null");
        String sql = "INSERT INTO " + tableName
                + " (id, aggregate_type, aggregate_id, event_type, topic, payload, status, retry_count, created_at, published_at, last_error)"
                + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        jdbcTemplate.update(
                sql,
                event.id(),
                event.aggregateType(),
                event.aggregateId(),
                event.eventType(),
                event.topic(),
                event.payload(),
                event.status().name(),
                event.retryCount(),
                Timestamp.from(event.createdAt()),
                event.publishedAt() != null ? Timestamp.from(event.publishedAt()) : null,
                event.lastError()
        );
        return event;
    }

    @Override
    public List<OutboxEvent> findPendingBatch(int limit) {
        int effectiveLimit = Math.max(1, limit);
        String sql = "SELECT id, aggregate_type, aggregate_id, event_type, topic, payload, status, retry_count, created_at, published_at, last_error"
                + " FROM " + tableName
                + " WHERE status IN ('PENDING', 'FAILED')"
                + " ORDER BY created_at ASC LIMIT ?";
        return jdbcTemplate.query(sql, ROW_MAPPER, effectiveLimit);
    }

    @Override
    public List<OutboxEvent> claimPendingBatch(int limit, int maxRetries) {
        int effectiveLimit = Math.max(1, limit);
        int effectiveMaxRetries = Math.max(1, maxRetries);
        String sql = "SELECT id, aggregate_type, aggregate_id, event_type, topic, payload, status, retry_count, created_at, published_at, last_error"
                + " FROM " + tableName
                + " WHERE status IN ('PENDING', 'FAILED') AND retry_count < ?"
                + " ORDER BY created_at ASC, id ASC LIMIT ?"
                + " FOR UPDATE SKIP LOCKED";
        return jdbcTemplate.query(sql, ROW_MAPPER, effectiveMaxRetries, effectiveLimit);
    }

    @Override
    public void markPublished(String id, Instant publishedAt) {
        String sql = "UPDATE " + tableName
                + " SET status = 'PUBLISHED', published_at = ?, last_error = NULL WHERE id = ?";
        jdbcTemplate.update(sql, Timestamp.from(publishedAt != null ? publishedAt : Instant.now()), id);
    }

    @Override
    public void markPublishedBatch(List<String> ids, Instant publishedAt) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        if (ids.size() == 1) {
            markPublished(ids.getFirst(), publishedAt);
            return;
        }
        Timestamp ts = Timestamp.from(publishedAt != null ? publishedAt : Instant.now());
        for (int start = 0; start < ids.size(); start += PUBLISHED_BATCH_CHUNK_SIZE) {
            List<String> chunk = ids.subList(start, Math.min(ids.size(), start + PUBLISHED_BATCH_CHUNK_SIZE));
            String placeholders = String.join(", ", Collections.nCopies(chunk.size(), "?"));
            String sql = "UPDATE " + tableName
                    + " SET status = 'PUBLISHED', published_at = ?, last_error = NULL"
                    + " WHERE id IN (" + placeholders + ")";
            Object[] args = new Object[chunk.size() + 1];
            args[0] = ts;
            for (int i = 0; i < chunk.size(); i++) {
                args[i + 1] = chunk.get(i);
            }
            jdbcTemplate.update(sql, args);
        }
    }

    @Override
    public void markFailed(String id, String errorMessage) {
        String sql = "UPDATE " + tableName
                + " SET status = 'FAILED', retry_count = retry_count + 1, last_error = ? WHERE id = ?";
        jdbcTemplate.update(sql, truncateError(errorMessage), id);
    }

    @Override
    public void markFailedBatch(Map<String, String> errorsById) {
        if (errorsById == null || errorsById.isEmpty()) {
            return;
        }
        if (errorsById.size() == 1) {
            Map.Entry<String, String> only = errorsById.entrySet().iterator().next();
            markFailed(only.getKey(), only.getValue());
            return;
        }
        List<Map.Entry<String, String>> entries = new ArrayList<>(errorsById.entrySet());
        for (int start = 0; start < entries.size(); start += FAILED_BATCH_CHUNK_SIZE) {
            List<Map.Entry<String, String>> chunk = entries.subList(start, Math.min(entries.size(), start + FAILED_BATCH_CHUNK_SIZE));
            StringBuilder sql = new StringBuilder("UPDATE ").append(tableName)
                    .append(" SET status = 'FAILED', retry_count = retry_count + 1, last_error = CASE id");
            Object[] args = new Object[chunk.size() * 3];
            int idx = 0;
            for (Map.Entry<String, String> entry : chunk) {
                sql.append(" WHEN ? THEN CAST(? AS VARCHAR(1000))");
                args[idx++] = entry.getKey();
                args[idx++] = truncateError(entry.getValue());
            }
            sql.append(" END WHERE id IN (");
            for (int i = 0; i < chunk.size(); i++) {
                if (i > 0) {
                    sql.append(", ");
                }
                sql.append('?');
                args[idx++] = chunk.get(i).getKey();
            }
            sql.append(')');
            jdbcTemplate.update(sql.toString(), args);
        }
    }

    @Override
    public <T> T executeInClaimTransaction(Supplier<T> action) {
        TransactionTemplate tx = resolveFallbackTxTemplate();
        if (tx == null) {
            return action.get();
        }
        return tx.execute(status -> action.get());
    }

    private TransactionTemplate resolveFallbackTxTemplate() {
        if (!fallbackTxInitialized) {
            synchronized (this) {
                if (!fallbackTxInitialized) {
                    DataSource dataSource = jdbcTemplate.getDataSource();
                    if (dataSource != null) {
                        fallbackTxTemplate = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
                    }
                    fallbackTxInitialized = true;
                }
            }
        }
        return fallbackTxTemplate;
    }

    private static String truncateError(String errorMessage) {
        return errorMessage != null && errorMessage.length() > MAX_ERROR_LENGTH
                ? errorMessage.substring(0, MAX_ERROR_LENGTH)
                : errorMessage;
    }
}
