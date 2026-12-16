package com.utm.starter.benchmark;

import javax.sql.DataSource;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.LongAdder;

public final class SqlStatementCounter {

    private static final Set<String> EXEC_METHODS = Set.of(
            "execute", "executeQuery", "executeUpdate", "executeLargeUpdate", "executeBatch", "executeLargeBatch");

    private final LongAdder totalStatements = new LongAdder();
    private final LongAdder selectCount = new LongAdder();
    private final LongAdder selectForUpdateCount = new LongAdder();
    private final LongAdder insertCount = new LongAdder();
    private final LongAdder updateCount = new LongAdder();
    private final LongAdder deleteCount = new LongAdder();
    private final LongAdder batchExecutions = new LongAdder();
    private final LongAdder otherCount = new LongAdder();

    public record Snapshot(
            long totalStatements,
            long selectCount,
            long selectForUpdateCount,
            long insertCount,
            long updateCount,
            long deleteCount,
            long batchExecutions,
            long otherCount) {

        public String formatSummary() {
            return String.format(
                    Locale.ROOT,
                    "total=%d (SELECT=%d, FOR_UPDATE=%d, INSERT=%d, UPDATE=%d, DELETE=%d, BATCH=%d, OTHER=%d)",
                    totalStatements, selectCount, selectForUpdateCount, insertCount, updateCount,
                    deleteCount, batchExecutions, otherCount);
        }
    }

    public DataSource wrap(DataSource delegate) {
        return (DataSource) Proxy.newProxyInstance(
                DataSource.class.getClassLoader(),
                new Class<?>[]{DataSource.class},
                (proxy, method, args) -> {
                    Object result = invoke(delegate, method, args);
                    if (result instanceof Connection conn && "getConnection".equals(method.getName())) {
                        return wrapConnection(conn);
                    }
                    return result;
                });
    }

    public void recordSql(String sql, boolean isBatch) {
        totalStatements.increment();
        if (isBatch) {
            batchExecutions.increment();
        }
        String normalized = sql == null ? "" : sql.trim().replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
        if (normalized.startsWith("SELECT") || normalized.startsWith("WITH")) {
            selectCount.increment();
            if (normalized.contains("FOR UPDATE") || normalized.contains("FOR NO KEY UPDATE")) {
                selectForUpdateCount.increment();
            }
        } else if (normalized.startsWith("INSERT")) {
            insertCount.increment();
        } else if (normalized.startsWith("UPDATE")) {
            updateCount.increment();
        } else if (normalized.startsWith("DELETE")) {
            deleteCount.increment();
        } else {
            otherCount.increment();
        }
    }

    public void reset() {
        totalStatements.reset();
        selectCount.reset();
        selectForUpdateCount.reset();
        insertCount.reset();
        updateCount.reset();
        deleteCount.reset();
        batchExecutions.reset();
        otherCount.reset();
    }

    public Snapshot snapshot() {
        return new Snapshot(
                totalStatements.sum(),
                selectCount.sum(),
                selectForUpdateCount.sum(),
                insertCount.sum(),
                updateCount.sum(),
                deleteCount.sum(),
                batchExecutions.sum(),
                otherCount.sum());
    }

    private Connection wrapConnection(Connection delegate) {
        return (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    Object result = invoke(delegate, method, args);
                    String name = method.getName();
                    if (result instanceof CallableStatement cs && "prepareCall".equals(name)) {
                        return wrapStatement(cs, CallableStatement.class, extractSqlArg(args));
                    }
                    if (result instanceof PreparedStatement ps && "prepareStatement".equals(name)) {
                        return wrapStatement(ps, PreparedStatement.class, extractSqlArg(args));
                    }
                    if (result instanceof Statement st && "createStatement".equals(name)) {
                        return wrapStatement(st, Statement.class, null);
                    }
                    return result;
                });
    }

    private <T extends Statement> T wrapStatement(T delegate, Class<T> iface, String preparedSql) {
        return iface.cast(Proxy.newProxyInstance(
                iface.getClassLoader(),
                new Class<?>[]{iface},
                (proxy, method, args) -> {
                    String name = method.getName();
                    if (EXEC_METHODS.contains(name)) {
                        String sql = preparedSql != null ? preparedSql : extractSqlArg(args);
                        boolean isBatch = "executeBatch".equals(name) || "executeLargeBatch".equals(name);
                        recordSql(sql, isBatch);
                    }
                    return invoke(delegate, method, args);
                }));
    }

    private static String extractSqlArg(Object[] args) {
        if (args != null && args.length > 0 && args[0] instanceof String s) {
            return s;
        }
        return null;
    }

    private static Object invoke(Object target, java.lang.reflect.Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException ex) {
            throw ex.getTargetException();
        }
    }
}
