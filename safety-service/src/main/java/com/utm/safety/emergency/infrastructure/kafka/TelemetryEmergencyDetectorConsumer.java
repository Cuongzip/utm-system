package com.utm.safety.emergency.infrastructure.kafka;

import static com.utm.safety.emergency.infrastructure.kafka.EmergencyTelemetryKafkaListenerConfig.TELEMETRY_LISTENER_CONTAINER_FACTORY;

import com.utm.commonlibrary.kafka.cdc.BaseCdcConsumer;
import com.utm.commonlibrary.kafka.cdc.RetrySupportDql;
import com.utm.safety.emergency.api.viewmodel.client.TelemetryStreamVm;
import com.utm.safety.emergency.application.TelemetryAnomalyDetectionUseCase;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.MessageHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Headers;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class TelemetryEmergencyDetectorConsumer extends BaseCdcConsumer<String, TelemetryStreamVm> {

    private final TelemetryAnomalyDetectionUseCase detectionUseCase;

    public TelemetryEmergencyDetectorConsumer(TelemetryAnomalyDetectionUseCase detectionUseCase) {
        this.detectionUseCase = detectionUseCase;
    }

    @KafkaListener(
            id = "emergency-telemetry-detector",
            groupId = "${utm.kafka.consumer.emergency-telemetry-group-id:safety-emergency-detector}",
            topics = "${utm.kafka.topic.telemetry-ingest:utm.telemetry.ingest}",
            containerFactory = TELEMETRY_LISTENER_CONTAINER_FACTORY
    )
    @RetrySupportDql(listenerContainerFactory = TELEMETRY_LISTENER_CONTAINER_FACTORY)
    public void processMessage(
            @Header(value = KafkaHeaders.RECEIVED_KEY, required = false) String key,
            @Payload(required = false) TelemetryStreamVm telemetry,
            @Headers MessageHeaders headers
    ) {
        processMessage(key, telemetry, headers, this::onTelemetryReceived);
    }

    public void onTelemetryReceived(String key, TelemetryStreamVm telemetry) {
        detectionUseCase.processTelemetry(telemetry);
    }

    @Scheduled(fixedDelay = 60_000L)
    public void evictStaleDetectorState() {
        detectionUseCase.evictStaleState();
    }
}
