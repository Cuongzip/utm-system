package com.utm.registry;

import liquibase.exception.LiquibaseException;
import liquibase.integration.spring.SpringLiquibase;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.datasource.DelegatingDataSource;

import javax.sql.DataSource;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.regex.Pattern;

@Configuration
public class RegistryLiquibaseConfiguration {

    static final List<SchemaMigration> SCHEMA_MIGRATIONS = List.of(
            new SchemaMigration("org", "classpath:db/changelog/org/db.changelog-master.yaml"),
            new SchemaMigration("hub", "classpath:db/changelog/hub/db.changelog-master.yaml"),
            new SchemaMigration("drone", "classpath:db/changelog/drone/db.changelog-master.yaml"),
            new SchemaMigration("airspace", "classpath:db/changelog/airspace/db.changelog-master.yaml"),
            new SchemaMigration("shared", "classpath:db/changelog/shared/db.changelog-master.yaml")
    );

    @Bean(name = "liquibase")
    @ConditionalOnProperty(prefix = "spring.liquibase", name = "enabled", havingValue = "true", matchIfMissing = true)
    public SpringLiquibase registryMultiSchemaLiquibase(DataSource dataSource) {
        return new MultiSchemaSpringLiquibase(dataSource, SCHEMA_MIGRATIONS);
    }

    public record SchemaMigration(String schema, String changeLog) {
        private static final Pattern SAFE_SCHEMA = Pattern.compile("^[a-z_][a-z0-9_]*$");

        public SchemaMigration {
            if (schema == null || !SAFE_SCHEMA.matcher(schema).matches()) {
                throw new IllegalArgumentException("Invalid PostgreSQL schema name: " + schema);
            }
            if (changeLog == null || changeLog.isBlank()) {
                throw new IllegalArgumentException("Changelog path must not be blank for schema: " + schema);
            }
        }
    }

    static final class MultiSchemaSpringLiquibase extends SpringLiquibase {

        private final List<SchemaMigration> migrations;
        private boolean enabled = true;

        MultiSchemaSpringLiquibase(DataSource dataSource, List<SchemaMigration> migrations) {
            setDataSource(dataSource);
            this.migrations = List.copyOf(migrations);
        }

        @Override
        public void setShouldRun(boolean shouldRun) {
            super.setShouldRun(shouldRun);
            this.enabled = shouldRun;
        }

        @Override
        public void afterPropertiesSet() throws LiquibaseException {
            if (!this.enabled) {
                return;
            }
            DataSource baseDataSource = getDataSource();
            for (SchemaMigration migration : migrations) {
                ensureSchemaExists(baseDataSource, migration.schema());
                DataSource scopedDataSource = new SchemaScopedDataSource(baseDataSource, migration.schema());
                SpringLiquibase runner = new SpringLiquibase();
                runner.setDataSource(scopedDataSource);
                runner.setChangeLog(migration.changeLog());
                runner.setDefaultSchema(migration.schema());
                runner.setLiquibaseSchema(migration.schema());
                runner.setResourceLoader(getResourceLoader());
                runner.setShouldRun(true);
                runner.afterPropertiesSet();
            }
        }

        private static void ensureSchemaExists(DataSource dataSource, String schema) throws LiquibaseException {
            try (Connection conn = dataSource.getConnection();
                 Statement stmt = conn.createStatement()) {
                stmt.execute("CREATE SCHEMA IF NOT EXISTS " + schema);
            } catch (SQLException ex) {
                throw new LiquibaseException("Failed to create schema " + schema, ex);
            }
        }
    }

    static final class SchemaScopedDataSource extends DelegatingDataSource {

        private final String schema;

        SchemaScopedDataSource(DataSource targetDataSource, String schema) {
            super(targetDataSource);
            this.schema = schema;
        }

        @Override
        public Connection getConnection() throws SQLException {
            return wrapWithSearchPath(super.getConnection());
        }

        @Override
        public Connection getConnection(String username, String password) throws SQLException {
            return wrapWithSearchPath(super.getConnection(username, password));
        }

        private Connection wrapWithSearchPath(Connection raw) throws SQLException {
            try (Statement stmt = raw.createStatement()) {
                stmt.execute("SET search_path TO " + schema);
            } catch (SQLException ex) {
                try {
                    raw.close();
                } catch (SQLException suppressed) {
                    ex.addSuppressed(suppressed);
                }
                throw ex;
            }
            return (Connection) Proxy.newProxyInstance(
                    Connection.class.getClassLoader(),
                    new Class<?>[]{Connection.class},
                    (proxy, method, args) -> {
                        if ("close".equals(method.getName())) {
                            resetSearchPathQuietly(raw);
                        }
                        try {
                            return method.invoke(raw, args);
                        } catch (java.lang.reflect.InvocationTargetException ex) {
                            throw ex.getTargetException();
                        }
                    });
        }

        private static void resetSearchPathQuietly(Connection raw) {
            try {
                if (!raw.isClosed()) {
                    try (Statement stmt = raw.createStatement()) {
                        stmt.execute("SET search_path TO DEFAULT");
                    }
                }
            } catch (SQLException ignored) {
                // Connection will be discarded by pool if broken
            }
        }
    }
}
