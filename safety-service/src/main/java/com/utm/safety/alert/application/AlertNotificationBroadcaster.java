package com.utm.safety.alert.application;

import com.utm.safety.alert.api.viewmodel.alert.AlertVm;
import com.utm.safety.alert.domain.model.AlertSeverity;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;

@Component
@Slf4j
public class AlertNotificationBroadcaster {

    private final SimpMessagingTemplate messagingTemplate;

    public AlertNotificationBroadcaster(SimpMessagingTemplate messagingTemplate) {
        this.messagingTemplate = messagingTemplate;
    }

    public void broadcastAlert(AlertVm vm) {
        if (vm != null) {
            broadcastAlerts(List.of(vm));
        }
    }

    public void broadcastAlerts(List<AlertVm> vms) {
        if (vms == null || vms.isEmpty() || messagingTemplate == null) {
            return;
        }
        List<AlertVm> snapshot = List.copyOf(vms);
        Runnable sendTask = () -> {
            for (AlertVm vm : snapshot) {
                if (vm == null) {
                    continue;
                }
                try {
                    messagingTemplate.convertAndSend("/topic/alerts/live", vm);
                    if (vm.severity() == AlertSeverity.CRITICAL) {
                        messagingTemplate.convertAndSend("/topic/alerts/critical", vm);
                    }
                    if (vm.droneId() != null && !vm.droneId().isBlank()) {
                        messagingTemplate.convertAndSend("/topic/alerts/drone/" + vm.droneId(), vm);
                    }
                    if (vm.flightId() != null && !vm.flightId().isBlank()) {
                        messagingTemplate.convertAndSend("/topic/alerts/flight/" + vm.flightId(), vm);
                    }
                } catch (Exception ex) {
                    log.error("Failed to broadcast alert via WebSocket: {}", ex.getMessage());
                }
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    sendTask.run();
                }
            });
        } else {
            sendTask.run();
        }
    }
}
