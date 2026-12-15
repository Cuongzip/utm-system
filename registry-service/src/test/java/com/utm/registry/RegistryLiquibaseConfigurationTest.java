package com.utm.registry;

import com.utm.registry.RegistryLiquibaseConfiguration.SchemaMigration;
import com.utm.registry.RegistryLiquibaseConfiguration.SchemaScopedDataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("Unit Tests: RegistryLiquibaseConfiguration")
class RegistryLiquibaseConfigurationTest {

    @Test
    @DisplayName("Configures all 5 isolated schemas (org, hub, drone, airspace, shared) with resolvable master changelogs")
    void schemaMigrations_containsAllFiveSchemasWithExistingMasterFiles() {
        DefaultResourceLoader resourceLoader = new DefaultResourceLoader();

        assertThat(RegistryLiquibaseConfiguration.SCHEMA_MIGRATIONS)
                .extracting(SchemaMigration::schema)
                .containsExactly("org", "hub", "drone", "airspace", "shared");

        for (SchemaMigration migration : RegistryLiquibaseConfiguration.SCHEMA_MIGRATIONS) {
            assertThat(resourceLoader.getResource(migration.changeLog()).exists())
                    .as("Master changelog must exist for schema %s: %s", migration.schema(), migration.changeLog())
                    .isTrue();
        }
    }

    @Test
    @DisplayName("SchemaMigration rejects unsafe schema identifiers and blank changelog paths")
    void schemaMigration_invalidInputs_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> new SchemaMigration("org; DROP TABLE x", "classpath:a.yaml"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SchemaMigration("UPPER", "classpath:a.yaml"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SchemaMigration("org", "   "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("SchemaScopedDataSource sets search_path on borrow and resets to DEFAULT before connection close")
    void schemaScopedDataSource_setsAndResetsSearchPath() throws Exception {
        DataSource delegate = mock(DataSource.class);
        Connection rawConnection = mock(Connection.class);
        Statement openStmt = mock(Statement.class);
        Statement closeStmt = mock(Statement.class);

        when(delegate.getConnection()).thenReturn(rawConnection);
        when(rawConnection.isClosed()).thenReturn(false);
        when(rawConnection.createStatement()).thenReturn(openStmt, closeStmt);

        SchemaScopedDataSource scoped = new SchemaScopedDataSource(delegate, "drone");
        Connection borrowed = scoped.getConnection();
        borrowed.close();

        var order = inOrder(openStmt, closeStmt, rawConnection);
        order.verify(openStmt).execute("SET search_path TO drone");
        order.verify(openStmt).close();
        order.verify(closeStmt).execute("SET search_path TO DEFAULT");
        order.verify(closeStmt).close();
        order.verify(rawConnection).close();
    }
}
