package com.utm.starter.autoconfigure;

import com.utm.starter.outbox.JdbcOutboxEventRepository;
import com.utm.starter.outbox.OutboxEvent;
import com.utm.starter.outbox.OutboxEventRepository;
import com.utm.starter.outbox.OutboxEventSender;
import com.utm.starter.outbox.OutboxPublisher;
import com.utm.starter.outbox.OutboxRelayScheduler;
import com.utm.starter.outbox.UtmOutboxProperties;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@AutoConfiguration(afterName = {
        "org.springframework.boot.jdbc.autoconfigure.JdbcTemplateAutoConfiguration",
        "org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration",
        "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration",
        "org.springframework.boot.transaction.autoconfigure.TransactionAutoConfiguration",
        "org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration"
})
@ConditionalOnClass({JdbcTemplate.class, TransactionSynchronizationManager.class})
@ConditionalOnProperty(prefix = "utm.outbox", name = "enabled", havingValue = "true", matchIfMissing = false)
@EnableConfigurationProperties(UtmOutboxProperties.class)
public class UtmOutboxAutoConfiguration {

    @Bean
    @ConditionalOnBean(JdbcTemplate.class)
    @ConditionalOnMissingBean(OutboxEventRepository.class)
    public OutboxEventRepository outboxEventRepository(
            JdbcTemplate jdbcTemplate,
            UtmOutboxProperties properties) {
        return new JdbcOutboxEventRepository(jdbcTemplate, properties.getTableName());
    }

    @Bean
    @ConditionalOnBean(OutboxEventRepository.class)
    @ConditionalOnMissingBean(OutboxPublisher.class)
    public OutboxPublisher outboxPublisher(
            OutboxEventRepository repository,
            ObjectProvider<OutboxEventSender> senderProvider,
            ObjectProvider<PlatformTransactionManager> transactionManagerProvider,
            UtmOutboxProperties properties) {
        return new OutboxPublisher(
                repository,
                senderProvider.getIfAvailable(),
                () -> {
                    PlatformTransactionManager txManager = transactionManagerProvider.getIfUnique();
                    return txManager != null ? new TransactionTemplate(txManager) : null;
                },
                properties.getMaxRetries());
    }

    @Bean
    @ConditionalOnBean(OutboxPublisher.class)
    @ConditionalOnMissingBean(OutboxRelayScheduler.class)
    @ConditionalOnProperty(prefix = "utm.outbox", name = "poller-enabled", havingValue = "true", matchIfMissing = true)
    public OutboxRelayScheduler outboxRelayScheduler(
            OutboxPublisher outboxPublisher,
            UtmOutboxProperties properties) {
        return new OutboxRelayScheduler(outboxPublisher, properties);
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(KafkaTemplate.class)
    static class KafkaOutboxSenderConfiguration {

        private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

        @Bean
        @ConditionalOnBean(KafkaTemplate.class)
        @ConditionalOnMissingBean(OutboxEventSender.class)
        @SuppressWarnings("unchecked")
        public OutboxEventSender kafkaOutboxEventSender(
                KafkaTemplate<?, ?> kafkaTemplate,
                UtmOutboxProperties properties) {
            KafkaTemplate<String, Object> typedTemplate = (KafkaTemplate<String, Object>) kafkaTemplate;
            long timeoutMs = properties.getSendTimeoutMs() > 0 ? properties.getSendTimeoutMs() : 10_000L;
            boolean usesStringSerializer = usesStringValueSerializer(kafkaTemplate.getProducerFactory());
            return new KafkaOutboxEventSender(typedTemplate, timeoutMs, usesStringSerializer);
        }

        private record PendingSend(OutboxEvent event, CompletableFuture<?> future) {
        }

        private static final class KafkaOutboxEventSender implements OutboxEventSender {

            private final KafkaTemplate<String, Object> kafkaTemplate;
            private final long timeoutMs;
            private final boolean usesStringSerializer;

            private KafkaOutboxEventSender(
                    KafkaTemplate<String, Object> kafkaTemplate,
                    long timeoutMs,
                    boolean usesStringSerializer) {
                this.kafkaTemplate = kafkaTemplate;
                this.timeoutMs = timeoutMs;
                this.usesStringSerializer = usesStringSerializer;
            }

            @Override
            public void send(OutboxEvent event) {
                Object wirePayload = toWirePayload(event.payload(), usesStringSerializer);
                CompletableFuture<?> future = kafkaTemplate.send(event.topic(), event.aggregateId(), wirePayload);
                awaitFuture(event, future, TimeUnit.MILLISECONDS.toNanos(timeoutMs));
            }

            @Override
            public Map<String, String> sendBatch(List<OutboxEvent> events) {
                if (events == null || events.isEmpty()) {
                    return Map.of();
                }
                Map<String, String> failures = new LinkedHashMap<>();
                List<PendingSend> inFlight = new ArrayList<>(events.size());
                for (OutboxEvent event : events) {
                    try {
                        Object wirePayload = toWirePayload(event.payload(), usesStringSerializer);
                        CompletableFuture<?> future = kafkaTemplate.send(event.topic(), event.aggregateId(), wirePayload);
                        if (future != null) {
                            inFlight.add(new PendingSend(event, future));
                        }
                    } catch (Exception ex) {
                        failures.put(event.id(), ex.getMessage());
                    }
                }
                long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
                for (int i = 0; i < inFlight.size(); i++) {
                    PendingSend pending = inFlight.get(i);
                    long remainingNanos = Math.max(0L, deadlineNanos - System.nanoTime());
                    try {
                        awaitFuture(pending.event(), pending.future(), remainingNanos);
                    } catch (InterruptedOutboxSendException ex) {
                        failures.put(pending.event().id(), ex.getMessage());
                        for (int j = i + 1; j < inFlight.size(); j++) {
                            OutboxEvent skipped = inFlight.get(j).event();
                            failures.put(skipped.id(), "Interrupted while sending outbox event " + skipped.id());
                        }
                        break;
                    } catch (Exception ex) {
                        failures.put(pending.event().id(), ex.getMessage());
                    }
                }
                return failures;
            }

            private static void awaitFuture(OutboxEvent event, CompletableFuture<?> future, long timeoutNanos) {
                if (future == null) {
                    return;
                }
                try {
                    future.get(timeoutNanos, TimeUnit.NANOSECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new InterruptedOutboxSendException("Interrupted while sending outbox event " + event.id(), ex);
                } catch (ExecutionException | TimeoutException ex) {
                    Throwable cause = ex instanceof ExecutionException && ex.getCause() != null ? ex.getCause() : ex;
                    throw new IllegalStateException(
                            "Failed to send outbox event " + event.id() + ": " + cause.getMessage(), cause);
                }
            }
        }

        private static final class InterruptedOutboxSendException extends IllegalStateException {
            private InterruptedOutboxSendException(String message, Throwable cause) {
                super(message, cause);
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

        private static Object toWirePayload(String payload, boolean usesStringSerializer) {
            if (usesStringSerializer || payload == null) {
                return payload;
            }
            String trimmed = payload.trim();
            if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                return JSON_MAPPER.readValue(trimmed, Object.class);
            }
            return payload;
        }
    }
}
