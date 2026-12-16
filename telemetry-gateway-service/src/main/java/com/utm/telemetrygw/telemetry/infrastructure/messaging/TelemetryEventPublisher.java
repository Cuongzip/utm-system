package com.utm.telemetrygw.telemetry.infrastructure.messaging;

import com.utm.telemetrygw.telemetry.api.viewmodel.TelemetryRecordVm;
import com.utm.telemetrygw.telemetry.application.port.EncodedTelemetry;
import com.utm.telemetrygw.telemetry.application.port.PreEncodedJson;
import com.utm.telemetrygw.telemetry.application.port.TelemetrySideEffectPublisher;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageHeaders;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Component;
import org.springframework.util.MimeTypeUtils;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

@Component
@Slf4j
public class TelemetryEventPublisher implements TelemetrySideEffectPublisher {

    private static final String DEFAULT_TOPIC = "utm.telemetry.ingest";
    private static final MessageHeaders JSON_MESSAGE_HEADERS = new MessageHeaders(
            Map.of(MessageHeaders.CONTENT_TYPE, MimeTypeUtils.APPLICATION_JSON));

    private final SimpMessagingTemplate messagingTemplate;
    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final String telemetryTopic;
    private final boolean usesStringKafkaSerializer;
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
        this.usesStringKafkaSerializer = usesStringValueSerializer(
                kafkaTemplate != null ? kafkaTemplate.getProducerFactory() : null);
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
        sendKafkaPayload(vm.droneId(), vm);
    }

    @Override
    public void publishBatchToKafka(List<EncodedTelemetry> records) {
        if (records == null || records.isEmpty() || kafkaTemplate == null) {
            return;
        }
        for (EncodedTelemetry encoded : records) {
            if (encoded == null) {
                continue;
            }
            TelemetryRecordVm vm = encoded.record();
            PreEncodedJson payload = encoded.payload();
            Object wirePayload = payload != null
                    ? (usesStringKafkaSerializer ? payload.json() : payload)
                    : vm;
            sendKafkaPayload(vm.droneId(), wirePayload);
        }
    }

    private void sendKafkaPayload(String droneId, Object wirePayload) {
        try {
            var future = kafkaTemplate.send(telemetryTopic, droneId, wirePayload);
            if (future != null) {
                future.whenComplete((result, ex) -> {
                    if (ex != null) {
                        log.error("Async failure publishing telemetry to Kafka topic '{}' for drone '{}': {}",
                                telemetryTopic, droneId, ex.getMessage());
                    }
                });
            }
        } catch (Exception ex) {
            log.error("Failed to publish telemetry to Kafka topic '{}' for drone '{}': {}",
                    telemetryTopic, droneId, ex.getMessage());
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

    @Override
    public void broadcastEncodedAsync(List<EncodedTelemetry> records) {
        if (records == null || records.isEmpty() || messagingTemplate == null) {
            return;
        }
        try {
            broadcastExecutor.execute(() -> {
                for (EncodedTelemetry encoded : records) {
                    broadcastEncodedTelemetry(encoded);
                }
            });
        } catch (RejectedExecutionException ex) {
            log.warn("Dropped WebSocket telemetry broadcast for {} record(s) during shutdown: {}",
                    records.size(), ex.getMessage());
        }
    }

    private void broadcastEncodedTelemetry(EncodedTelemetry encoded) {
        if (encoded == null) {
            return;
        }
        TelemetryRecordVm vm = encoded.record();
        PreEncodedJson payload = encoded.payload();
        if (payload == null) {
            broadcastTelemetry(vm);
            return;
        }
        try {
            Message<byte[]> message = MessageBuilder.createMessage(payload.utf8Bytes(), JSON_MESSAGE_HEADERS);
            messagingTemplate.send("/topic/telemetry/live", message);
            messagingTemplate.send("/topic/telemetry/drone/" + vm.droneId(), message);
            if (vm.flightId() != null && !vm.flightId().isBlank()) {
                messagingTemplate.send("/topic/telemetry/flight/" + vm.flightId(), message);
            }
        } catch (Exception ex) {
            log.error("Failed to broadcast telemetry via WebSocket for drone '{}': {}", vm.droneId(), ex.getMessage());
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

    private static boolean usesStringValueSerializer(ProducerFactory<?, ?> producerFactory) {
        if (producerFactory == null) {
            return false;
        }
        if (producerFactory.getValueSerializer() instanceof StringSerializer) {
            return true;
        }
        Map<String, Object> props = producerFactory.getConfigurationProperties();
        if (props == null) {
            return false;
        }
        Object configured = props.get(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG);
        return StringSerializer.class.equals(configured)
                || StringSerializer.class.getName().equals(configured);
    }
}
