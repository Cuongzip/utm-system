package com.utm.emergency.infrastructure.persistence;

import com.utm.emergency.domain.model.PendingActionStatus;
import com.utm.emergency.domain.model.ResponseAction;
import com.utm.emergency.infrastructure.persistence.entity.EmergencyPendingAction;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Unit Tests: EmergencyPendingAction Entity & Additive Liquibase Changelog")
class EmergencyPendingActionPersistenceTest {

    @Test
    @DisplayName("EmergencyPendingAction maps cleanly to emergency_pending_action JPA table")
    void entityMapping_hasExpectedTableAndDefaults() {
        assertThat(EmergencyPendingAction.class.getAnnotation(Entity.class)).isNotNull();
        Table table = EmergencyPendingAction.class.getAnnotation(Table.class);
        assertThat(table).isNotNull();
        assertThat(table.name()).isEqualTo("emergency_pending_action");

        ZonedDateTime timeoutAt = ZonedDateTime.now().plusSeconds(30);
        EmergencyPendingAction entity = EmergencyPendingAction.builder()
                .incidentId("inc-persist-1")
                .droneId("dr-persist-1")
                .protocolId("proto-1")
                .responseAction(ResponseAction.RTH)
                .fallbackAction(ResponseAction.LAND)
                .timeoutAt(timeoutAt)
                .build();

        assertThat(entity.getStatus()).isEqualTo(PendingActionStatus.PENDING);
        assertThat(entity.isAutoExecuteOnTimeout()).isTrue();
        assertThat(entity.getTimeoutAt()).isEqualTo(timeoutAt);
    }

    @Test
    @DisplayName("Additive Liquibase changelog 11 parses cleanly and is registered in db.changelog-master.yaml")
    @SuppressWarnings("unchecked")
    void liquibaseChangelog_isValidYamlAndRegisteredInMaster() throws IOException {
        Path masterPath = Path.of("src/main/resources/db/changelog/db.changelog-master.yaml");
        Path changePath = Path.of("src/main/resources/db/changelog/changes/11-create-emergency-pending-action-table.yaml");
        assertThat(masterPath).exists();
        assertThat(changePath).exists();

        Yaml yaml = new Yaml();
        Map<String, Object> master = yaml.load(Files.readString(masterPath));
        List<Map<String, Object>> includes = (List<Map<String, Object>>) master.get("databaseChangeLog");
        boolean registered = includes.stream()
                .map(entry -> (Map<String, Object>) entry.get("include"))
                .anyMatch(inc -> inc != null
                        && "db/changelog/changes/11-create-emergency-pending-action-table.yaml".equals(inc.get("file")));
        assertThat(registered).isTrue();

        Map<String, Object> changeLog = yaml.load(Files.readString(changePath));
        List<Map<String, Object>> changeSets = (List<Map<String, Object>>) changeLog.get("databaseChangeLog");
        assertThat(changeSets).hasSize(1);
        Map<String, Object> changeSet = (Map<String, Object>) changeSets.getFirst().get("changeSet");
        assertThat(changeSet.get("id")).isEqualTo("11-create-emergency-pending-action-table");
        List<Map<String, Object>> changes = (List<Map<String, Object>>) changeSet.get("changes");
        Map<String, Object> createTable = (Map<String, Object>) changes.getFirst().get("createTable");
        assertThat(createTable.get("tableName")).isEqualTo("emergency_pending_action");
    }
}
