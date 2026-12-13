package com.utm.starter.autoconfigure;

import com.utm.starter.outbox.JdbcOutboxEventRepository;
import com.utm.starter.outbox.OutboxEventRepository;
import com.utm.starter.outbox.OutboxEventSender;
import com.utm.starter.outbox.OutboxPublisher;
import com.utm.starter.outbox.UtmOutboxProperties;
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
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@AutoConfiguration
@ConditionalOnClass({JdbcTemplate.class, TransactionSynchronizationManager.class})
@ConditionalOnProperty(prefix = "utm.outbox", name = "enabled", havingValue = "true", matchIfMissing = true)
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

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(KafkaTemplate.class)
    static class KafkaOutboxSenderConfiguration {

        @Bean
        @ConditionalOnBean(KafkaTemplate.class)
        @ConditionalOnMissingBean(OutboxEventSender.class)
        @SuppressWarnings("unchecked")
        public OutboxEventSender kafkaOutboxEventSender(
                KafkaTemplate<?, ?> kafkaTemplate,
                UtmOutboxProperties properties) {
            KafkaTemplate<String, Object> typedTemplate = (KafkaTemplate<String, Object>) kafkaTemplate;
            long timeoutMs = properties.getSendTimeoutMs() > 0 ? properties.getSendTimeoutMs() : 10_000L;
            return event -> {
                var future = typedTemplate.send(event.topic(), event.aggregateId(), event.payload());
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
    }
}
