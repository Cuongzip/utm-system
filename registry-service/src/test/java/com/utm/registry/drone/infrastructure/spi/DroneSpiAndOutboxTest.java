package com.utm.registry.drone.infrastructure.spi;

import com.utm.registry.drone.domain.model.CommandStatus;
import com.utm.registry.drone.domain.model.CommandType;
import com.utm.registry.drone.domain.model.DroneStatus;
import com.utm.registry.drone.infrastructure.kafka.DroneCommandEventPublisher;
import com.utm.registry.drone.infrastructure.persistence.entity.DroneCommand;
import com.utm.registry.drone.infrastructure.persistence.repository.DroneRepository;
import com.utm.starter.outbox.OutboxEvent;
import com.utm.starter.outbox.OutboxPublisher;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: Drone Cross-Submodule SPI Adapters & Transactional Outbox Publisher")
class DroneSpiAndOutboxTest {

    @Mock
    private DroneRepository droneRepository;

    @Mock
    private OutboxPublisher outboxPublisher;

    @Test
    @DisplayName("DroneOrganizationDeletionGuard checks IN_FLIGHT drones for trimmed organization ID")
    void organizationDeletionGuard_checksInFlightDronesByOwnerId() {
        DroneOrganizationDeletionGuard guard = new DroneOrganizationDeletionGuard(droneRepository);
        when(droneRepository.existsByOwnerIdAndStatus("org-1", DroneStatus.IN_FLIGHT)).thenReturn(true);

        assertThat(guard.hasActiveInFlightDrones(" org-1 ")).isTrue();
        assertThat(guard.hasActiveInFlightDrones("  ")).isFalse();
        assertThat(guard.hasActiveInFlightDrones(null)).isFalse();
    }

    @Test
    @DisplayName("DroneHubSpiAdapter counts stationed drones at hub and short-circuits blank hub IDs")
    void hubSpiAdapter_countStationedDronesAtHub_delegatesCleanly() {
        DroneHubSpiAdapter adapter = new DroneHubSpiAdapter(droneRepository);
        when(droneRepository.countStationedAtHub("hub-1")).thenReturn(7L);

        assertThat(adapter.countStationedDronesAtHub(" hub-1 ")).isEqualTo(7);
        assertThat(adapter.countStationedDronesAtHub("")).isZero();
        assertThat(adapter.countStationedDronesAtHub(null)).isZero();
    }

    @Test
    @DisplayName("DroneHubSpiAdapter checks active IN_FLIGHT drones associated with hub")
    void hubSpiAdapter_hasActiveDronesAtHub_checksInFlightStatus() {
        DroneHubSpiAdapter adapter = new DroneHubSpiAdapter(droneRepository);
        when(droneRepository.existsByHubIdAndStatus("hub-2", DroneStatus.IN_FLIGHT)).thenReturn(true);

        assertThat(adapter.hasActiveDronesAtHub(" hub-2 ")).isTrue();
        assertThat(adapter.hasActiveDronesAtHub(" ")).isFalse();
    }

    @Test
    @DisplayName("DroneCommandEventPublisher publishes serialized OutboxEvent to utm.drone.commands")
    void commandEventPublisher_publishesPendingOutboxEvent() {
        DroneCommandEventPublisher publisher = new DroneCommandEventPublisher(
                outboxPublisher, null, "utm.drone.commands");
        DroneCommand cmd = DroneCommand.builder()
                .id("cmd-1")
                .droneId("drone-1")
                .flightId("flight-1")
                .commandType(CommandType.RTL)
                .parameters(Map.of("reason", "LOW_BATTERY"))
                .priority(1)
                .status(CommandStatus.PENDING)
                .build();

        publisher.publishAfterCommit(cmd);

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxPublisher).publish(captor.capture());
        OutboxEvent event = captor.getValue();
        assertThat(event.aggregateType()).isEqualTo("DroneCommand");
        assertThat(event.aggregateId()).isEqualTo("drone-1");
        assertThat(event.eventType()).isEqualTo("RTL");
        assertThat(event.topic()).isEqualTo("utm.drone.commands");
        assertThat(event.payload()).contains("\"commandId\":\"cmd-1\"").contains("\"droneId\":\"drone-1\"");
    }

    @Test
    @DisplayName("DroneCommandEventPublisher ignores null command or missing droneId safely")
    void commandEventPublisher_nullOrMissingDroneId_doesNotPublish() {
        DroneCommandEventPublisher publisher = new DroneCommandEventPublisher(
                outboxPublisher, null, "utm.drone.commands");

        publisher.publishAfterCommit(null);
        publisher.publishAfterCommit(DroneCommand.builder().id("cmd-empty").build());

        verifyNoInteractions(outboxPublisher);
    }

    @Test
    @DisplayName("DroneCommandEventPublisher defaults blank topic configuration to utm.drone.commands")
    void commandEventPublisher_blankTopic_fallsBackToDefaultTopic() {
        DroneCommandEventPublisher publisher = new DroneCommandEventPublisher(outboxPublisher, null, "   ");
        DroneCommand cmd = DroneCommand.builder()
                .id("cmd-2")
                .droneId("drone-2")
                .commandType(CommandType.LAND)
                .priority(0)
                .status(CommandStatus.PENDING)
                .build();

        publisher.publishAfterCommit(cmd);

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxPublisher).publish(captor.capture());
        assertThat(captor.getValue().topic()).isEqualTo("utm.drone.commands");
    }
}
