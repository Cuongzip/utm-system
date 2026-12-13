package com.utm.starter.outbox;

@FunctionalInterface
public interface OutboxEventSender {

    void send(OutboxEvent event);
}
