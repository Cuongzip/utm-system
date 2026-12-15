package com.utm.registry.drone.application;

import com.utm.commonlibrary.kafka.event.DroneCommandAckEvent;
import com.utm.registry.drone.domain.model.CommandStatus;
import com.utm.registry.drone.domain.policy.DroneCommandPriorityPolicy;
import com.utm.registry.drone.infrastructure.persistence.repository.DroneCommandRepository;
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
            if (DroneCommandPriorityPolicy.isTerminal(cmd.getStatus())) {
                return;
            }
            CommandStatus nextStatus = CommandStatus.fromValue(ack.status());
            if (nextStatus == null
                    || DroneCommandPriorityPolicy.statusRank(nextStatus)
                            <= DroneCommandPriorityPolicy.statusRank(cmd.getStatus())) {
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
}
