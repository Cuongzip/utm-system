package com.utm.starter.autoconfigure;

import com.utm.starter.outbox.JdbcOutboxEventRepository;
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
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@AutoConfiguration(afterName = {
        "org.springframework.boot.jdbc.autoconfigure.JdbcTemplateAutoConfiguration",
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
            ObjectProvider<OutboxEventSender> senderProvider) {
        return new OutboxPublisher(repository, senderProvider.getIfAvailable());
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
            return event -> {
                Object wirePayload = toWirePayload(event.payload(), usesStringSerializer);
                var future = typedTemplate.send(event.topic(), event.aggregateId(), wirePayload);
                if (future == null) {
                    return;
                }
                try {
                    future.get(timeoutMs, TimeUnit.MILLISECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Interrupted while sending outbox event " + event.id(), ex);
                } catch (ExecutionException | TimeoutException ex) {
                    Throwable cause = ex instanceof ExecutionException && ex.getCause() != null ? ex.getCause() : ex;
                    throw new IllegalStateException(
                            "Failed to send outbox event " + event.id() + ": " + cause.getMessage(), cause);
                }
            };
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
