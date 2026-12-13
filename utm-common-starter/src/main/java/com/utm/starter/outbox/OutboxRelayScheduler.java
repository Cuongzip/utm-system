package com.utm.starter.outbox;

import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;

import java.util.Objects;

@Slf4j
public class OutboxRelayScheduler {

    private final OutboxPublisher outboxPublisher;
    private final UtmOutboxProperties properties;

    public OutboxRelayScheduler(OutboxPublisher outboxPublisher, UtmOutboxProperties properties) {
        this.outboxPublisher = Objects.requireNonNull(outboxPublisher, "outboxPublisher must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
    }

    @Scheduled(fixedDelayString = "${utm.outbox.poll-interval-ms:5000}")
    public void pollAndRelay() {
        int relayed = outboxPublisher.relayPendingBatch(properties.getBatchSize());
        if (relayed > 0) {
            log.debug("Relayed {} pending/failed outbox events", relayed);
        }
    }
}
