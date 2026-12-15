package com.utm.safety.emergency.infrastructure.persistence;

import com.utm.safety.emergency.domain.model.PendingActionStatus;
import com.utm.safety.emergency.domain.model.ResponseAction;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyPendingAction;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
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
    void entityMapping_hasExpectedTableAndDefaults() throws NoSuchFieldException {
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
        assertThat(EmergencyPendingAction.class.getDeclaredField("version").getAnnotation(Version.class)).isNotNull();
    }

    @Test
    @DisplayName("Additive Liquibase changelog 11 parses cleanly and is registered in db.changelog-master.yaml")
    @SuppressWarnings("unchecked")
    void liquibaseChangelog_isValidYamlAndRegisteredInMaster() throws IOException {
        Path masterPath = Path.of("src/main/resources/db/changelog/emergency/db.changelog-master.yaml");
        Path changePath = Path.of("src/main/resources/db/changelog/emergency/changes/11-create-emergency-pending-action-table.yaml");
        assertThat(masterPath).exists();
        assertThat(changePath).exists();

        Yaml yaml = new Yaml();
        Map<String, Object> master = yaml.load(Files.readString(masterPath));
        List<Map<String, Object>> includes = (List<Map<String, Object>>) master.get("databaseChangeLog");
        boolean registered = includes.stream()
                .map(entry -> (Map<String, Object>) entry.get("include"))
                .anyMatch(inc -> inc != null
                        && "db/changelog/emergency/changes/11-create-emergency-pending-action-table.yaml".equals(inc.get("file")));
        assertThat(registered).isTrue();

        Map<String, Object> changeLog = yaml.load(Files.readString(changePath));
        List<Map<String, Object>> changeSets = (List<Map<String, Object>>) changeLog.get("databaseChangeLog");
        assertThat(changeSets).hasSize(1);
        Map<String, Object> changeSet = (Map<String, Object>) changeSets.getFirst().get("changeSet");
        assertThat(changeSet.get("id")).isEqualTo("11-create-emergency-pending-action-table");
        List<Map<String, Object>> changes = (List<Map<String, Object>>) changeSet.get("changes");
        Map<String, Object> createTable = (Map<String, Object>) changes.getFirst().get("createTable");
        assertThat(createTable.get("tableName")).isEqualTo("emergency_pending_action");
        List<Map<String, Object>> columns = (List<Map<String, Object>>) createTable.get("columns");
        Map<String, Map<String, Object>> byName = new java.util.LinkedHashMap<>();
        for (Map<String, Object> entry : columns) {
            Map<String, Object> col = (Map<String, Object>) entry.get("column");
            byName.put((String) col.get("name"), col);
        }
        assertThat(byName).containsKeys("version", "created_on");
        assertThat(byName.get("version").get("defaultValueNumeric")).isEqualTo(0);
        assertThat(((Map<String, Object>) byName.get("version").get("constraints")).get("nullable")).isEqualTo(false);
        assertThat(((Map<String, Object>) byName.get("created_on").get("constraints")).get("nullable")).isEqualTo(false);
        List<Map<String, Object>> rollback = (List<Map<String, Object>>) changeSet.get("rollback");
        assertThat(rollback).hasSize(1);
        Map<String, Object> dropTable = (Map<String, Object>) rollback.getFirst().get("dropTable");
        assertThat(dropTable.get("tableName")).isEqualTo("emergency_pending_action");
    }
}
