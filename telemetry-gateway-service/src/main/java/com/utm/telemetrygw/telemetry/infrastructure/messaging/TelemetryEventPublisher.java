package com.utm.telemetrygw.telemetry.infrastructure.messaging;

import com.utm.telemetrygw.telemetry.api.viewmodel.TelemetryRecordVm;
import com.utm.telemetrygw.telemetry.application.port.TelemetrySideEffectPublisher;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

@Component
@Slf4j
public class TelemetryEventPublisher implements TelemetrySideEffectPublisher {

    private static final String DEFAULT_TOPIC = "utm.telemetry.ingest";

    private final SimpMessagingTemplate messagingTemplate;
    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final String telemetryTopic;
    private final ExecutorService broadcastExecutor = Executors.newVirtualThreadPerTaskExecutor();

    public TelemetryEventPublisher(
            SimpMessagingTemplate messagingTemplate,
            KafkaTemplate<String, Object> kafkaTemplate,
            @Value("${utm.kafka.topic.telemetry-ingest:utm.telemetry.ingest}") String telemetryTopic) {
        this.messagingTemplate = messagingTemplate;
        this.kafkaTemplate = kafkaTemplate;
        this.telemetryTopic = (telemetryTopic != null && !telemetryTopic.isBlank())
                ? telemetryTopic.trim()
                : DEFAULT_TOPIC;
    }

    @Override
    @PreDestroy
    public void shutdown() {
        broadcastExecutor.shutdown();
    }

    @Override
    public void publishToKafka(TelemetryRecordVm vm) {
        if (vm == null || kafkaTemplate == null) {
            return;
        }
        try {
            var future = kafkaTemplate.send(telemetryTopic, vm.droneId(), vm);
            if (future != null) {
                future.whenComplete((result, ex) -> {
                    if (ex != null) {
                        log.error("Async failure publishing telemetry to Kafka topic '{}' for drone '{}': {}",
                                telemetryTopic, vm.droneId(), ex.getMessage());
                    }
                });
            }
        } catch (Exception ex) {
            log.error("Failed to publish telemetry to Kafka topic '{}' for drone '{}': {}",
                    telemetryTopic, vm.droneId(), ex.getMessage());
        }
    }

    @Override
    public void broadcastAsync(List<TelemetryRecordVm> vms) {
        if (vms == null || vms.isEmpty() || messagingTemplate == null) {
            return;
        }
        try {
            broadcastExecutor.execute(() -> {
                for (TelemetryRecordVm vm : vms) {
                    broadcastTelemetry(vm);
                }
            });
        } catch (RejectedExecutionException ex) {
            log.warn("Dropped WebSocket telemetry broadcast for {} record(s) during shutdown: {}",
                    vms.size(), ex.getMessage());
        }
    }

    private void broadcastTelemetry(TelemetryRecordVm vm) {
        if (vm == null) {
            return;
        }
        try {
            messagingTemplate.convertAndSend("/topic/telemetry/live", vm);
            messagingTemplate.convertAndSend("/topic/telemetry/drone/" + vm.droneId(), vm);
            if (vm.flightId() != null && !vm.flightId().isBlank()) {
                messagingTemplate.convertAndSend("/topic/telemetry/flight/" + vm.flightId(), vm);
            }
        } catch (Exception ex) {
            log.error("Failed to broadcast telemetry via WebSocket for drone '{}': {}", vm.droneId(), ex.getMessage());
        }
    }
}
