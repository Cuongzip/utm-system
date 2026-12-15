package com.utm.registry.drone.application;

import com.utm.commonlibrary.kafka.event.DroneCommandAckEvent;
import com.utm.registry.drone.domain.model.CommandStatus;
import com.utm.registry.drone.infrastructure.kafka.DroneCommandAckConsumer;
import com.utm.registry.drone.infrastructure.persistence.entity.DroneCommand;
import com.utm.registry.drone.infrastructure.persistence.repository.DroneCommandRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.MessageHeaders;

import java.time.ZonedDateTime;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: DroneCommandAckConsumer & DroneCommandAckHandler")
class DroneCommandAckHandlerTest {

    @Mock
    private DroneCommandRepository droneCommandRepository;

    private DroneCommandAckConsumer consumer;

    @BeforeEach
    void setUp() {
        DroneCommandAckHandler handler = new DroneCommandAckHandler(droneCommandRepository);
        consumer = new DroneCommandAckConsumer(handler);
    }

    @Test
    @DisplayName("Monotonic status progression updates status, timestamps, and retry count")
    void processMessage_advancesStatusAndTimestamps() {
        DroneCommand cmd = DroneCommand.builder()
                .id("cmd-1")
                .status(CommandStatus.SENT)
                .build();
        when(droneCommandRepository.findById("cmd-1")).thenReturn(Optional.of(cmd));

        ZonedDateTime ts = ZonedDateTime.now();
        DroneCommandAckEvent ack = new DroneCommandAckEvent(
                "cmd-1", "drone-1", "flt-1", "RTL", "completed", 1, null, ts);

        consumer.processMessage("cmd-1", ack, new MessageHeaders(Map.of()));

        assertThat(cmd.getStatus()).isEqualTo(CommandStatus.COMPLETED);
        assertThat(cmd.getAcknowledgedAt()).isEqualTo(ts);
        assertThat(cmd.getCompletedAt()).isEqualTo(ts);
        assertThat(cmd.getRetryCount()).isEqualTo(1);
        verify(droneCommandRepository).save(cmd);
    }

    @Test
    @DisplayName("Terminal command ignores further ACKs")
    void processMessage_terminalCommand_isIgnored() {
        DroneCommand cmd = DroneCommand.builder()
                .id("cmd-2")
                .status(CommandStatus.COMPLETED)
                .build();
        when(droneCommandRepository.findById("cmd-2")).thenReturn(Optional.of(cmd));

        DroneCommandAckEvent ack = new DroneCommandAckEvent(
                "cmd-2", "drone-1", "flt-1", "RTL", "failed", 2, "late error", ZonedDateTime.now());

        consumer.processMessage("cmd-2", ack, new MessageHeaders(Map.of()));

        assertThat(cmd.getStatus()).isEqualTo(CommandStatus.COMPLETED);
        verify(droneCommandRepository, never()).save(any());
    }
}
