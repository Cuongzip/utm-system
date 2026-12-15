package com.utm.flightops;

import com.utm.flightops.FlightOpsLiquibaseConfiguration.SchemaMigration;
import com.utm.flightops.FlightOpsLiquibaseConfiguration.SchemaScopedDataSource;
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

@DisplayName("Unit Tests: FlightOpsLiquibaseConfiguration")
class FlightOpsLiquibaseConfigurationTest {

    @Test
    @DisplayName("Configures all 4 isolated schemas (flight, mission, fleet, shared) with resolvable master changelogs")
    void schemaMigrations_containsAllFourSchemasWithExistingMasterFiles() {
        DefaultResourceLoader resourceLoader = new DefaultResourceLoader();

        assertThat(FlightOpsLiquibaseConfiguration.SCHEMA_MIGRATIONS)
                .extracting(SchemaMigration::schema)
                .containsExactly("flight", "mission", "fleet", "shared");

        for (SchemaMigration migration : FlightOpsLiquibaseConfiguration.SCHEMA_MIGRATIONS) {
            assertThat(resourceLoader.getResource(migration.changeLog()).exists())
                    .as("Master changelog must exist for schema %s: %s", migration.schema(), migration.changeLog())
                    .isTrue();
        }
    }

    @Test
    @DisplayName("SchemaMigration rejects unsafe schema identifiers and blank changelog paths")
    void schemaMigration_invalidInputs_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> new SchemaMigration("flight; DROP TABLE x", "classpath:a.yaml"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SchemaMigration("UPPER", "classpath:a.yaml"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SchemaMigration("flight", "   "))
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

        SchemaScopedDataSource scoped = new SchemaScopedDataSource(delegate, "mission");
        Connection borrowed = scoped.getConnection();
        borrowed.close();

        var order = inOrder(openStmt, closeStmt, rawConnection);
        order.verify(openStmt).execute("SET search_path TO mission");
        order.verify(openStmt).close();
        order.verify(closeStmt).execute("SET search_path TO DEFAULT");
        order.verify(closeStmt).close();
        order.verify(rawConnection).close();
    }
}
