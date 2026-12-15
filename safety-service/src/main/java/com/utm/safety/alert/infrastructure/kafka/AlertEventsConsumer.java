package com.utm.safety.alert.infrastructure.kafka;

import static com.utm.safety.alert.infrastructure.kafka.AlertEventsKafkaListenerConfig.ALERT_EVENTS_LISTENER_CONTAINER_FACTORY;

import com.utm.commonlibrary.kafka.cdc.BaseCdcConsumer;
import com.utm.commonlibrary.kafka.cdc.RetrySupportDql;
import com.utm.safety.alert.api.AlertCommandPort;
import com.utm.safety.alert.api.AlertTriggerCommand;
import com.utm.safety.alert.api.viewmodel.alert.AlertPostVm;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.MessageHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Headers;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class AlertEventsConsumer extends BaseCdcConsumer<String, AlertPostVm> {

    private final AlertCommandPort alertCommandPort;

    public AlertEventsConsumer(AlertCommandPort alertCommandPort) {
        this.alertCommandPort = alertCommandPort;
    }

    @KafkaListener(
            id = "safety-alert-events",
            groupId = "${utm.kafka.consumer.alert-events-group-id:safety-alert-events}",
            topics = "${utm.kafka.topic.alert-events:utm.alert.events}",
            containerFactory = ALERT_EVENTS_LISTENER_CONTAINER_FACTORY
    )
    @RetrySupportDql(listenerContainerFactory = ALERT_EVENTS_LISTENER_CONTAINER_FACTORY)
    public void processMessage(
            @Header(value = KafkaHeaders.RECEIVED_KEY, required = false) String key,
            @Payload(required = false) AlertPostVm event,
            @Headers MessageHeaders headers) {
        processMessage(key, event, headers, this::onAlertEventReceived);
    }

    public void onAlertEventReceived(String key, AlertPostVm event) {
        if (event == null || event.message() == null || event.message().isBlank()) {
            return;
        }
        alertCommandPort.triggerAlert(new AlertTriggerCommand(
                event.alertType(),
                event.severity(),
                event.flightId(),
                event.droneId(),
                event.hubId(),
                event.conflictId(),
                event.incidentId(),
                event.message(),
                event.detailsJson()));
    }
}
