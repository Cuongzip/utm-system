package com.utm.drone.kafka;

import com.utm.commonlibrary.kafka.event.DroneCommandAckEvent;
import com.utm.drone.model.enumeration.CommandStatus;
import com.utm.drone.repository.DroneCommandRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZonedDateTime;

@Slf4j
@Service
@RequiredArgsConstructor
public class DroneCommandAckHandler {

    private final DroneCommandRepository droneCommandRepository;

    @Transactional
    public void onCommandAckReceived(String key, DroneCommandAckEvent ack) {
        if (ack == null || ack.commandId() == null || ack.status() == null) {
            return;
        }
        droneCommandRepository.findById(ack.commandId()).ifPresent(cmd -> {
            if (cmd.getStatus() == CommandStatus.COMPLETED
                    || cmd.getStatus() == CommandStatus.FAILED
                    || cmd.getStatus() == CommandStatus.CANCELLED) {
                return;
            }
            CommandStatus nextStatus = CommandStatus.fromValue(ack.status());
            if (nextStatus == null || statusRank(nextStatus) <= statusRank(cmd.getStatus())) {
                return;
            }
            cmd.setStatus(nextStatus);
            ZonedDateTime ts = ack.timestamp() != null ? ack.timestamp() : ZonedDateTime.now();
            if ((nextStatus == CommandStatus.ACKNOWLEDGED
                    || nextStatus == CommandStatus.EXECUTING
                    || nextStatus == CommandStatus.COMPLETED)
                    && cmd.getAcknowledgedAt() == null) {
                cmd.setAcknowledgedAt(ts);
            }
            if (nextStatus == CommandStatus.COMPLETED) {
                cmd.setCompletedAt(ts);
            } else if (nextStatus == CommandStatus.FAILED || nextStatus == CommandStatus.CANCELLED) {
                cmd.setCompletedAt(ts);
                if (ack.message() != null && !ack.message().isBlank()) {
                    cmd.setErrorMessage(ack.message());
                }
            }
            if (ack.retryCount() != null) {
                cmd.setRetryCount(ack.retryCount());
            }
            droneCommandRepository.save(cmd);
        });
    }

    private static int statusRank(CommandStatus status) {
        if (status == null) {
            return -1;
        }
        return switch (status) {
            case PENDING -> 0;
            case SENT -> 1;
            case ACKNOWLEDGED -> 2;
            case EXECUTING -> 3;
            case COMPLETED, FAILED, CANCELLED -> 4;
        };
    }
}
