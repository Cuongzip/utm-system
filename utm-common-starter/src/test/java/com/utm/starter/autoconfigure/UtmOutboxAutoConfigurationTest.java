package com.utm.starter.autoconfigure;

import com.utm.starter.outbox.JdbcOutboxEventRepository;
import com.utm.starter.outbox.OutboxEvent;
import com.utm.starter.outbox.OutboxEventRepository;
import com.utm.starter.outbox.OutboxEventSender;
import com.utm.starter.outbox.OutboxPublisher;
import com.utm.starter.outbox.OutboxRelayScheduler;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.JdbcTemplateAutoConfiguration;
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("Unit Tests: UtmOutboxAutoConfiguration & OutboxPublisher")
class UtmOutboxAutoConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(UtmOutboxAutoConfiguration.class));

    @AfterEach
    void tearDownTransactionSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @Test
    @DisplayName("Should auto-configure repository and publisher when utm.outbox.enabled=true and JdbcTemplate bean is present")
    void autoConfiguration_withJdbcTemplate_registersOutboxBeans() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        contextRunner
                .withPropertyValues("utm.outbox.enabled=true")
                .withBean(JdbcTemplate.class, () -> jdbcTemplate)
                .run(context -> {
                    assertThat(context).hasSingleBean(OutboxEventRepository.class);
                    assertThat(context).hasSingleBean(OutboxPublisher.class);
                });
    }

    @Test
    @DisplayName("Should back off cleanly in DB-less services without JdbcTemplate")
    void autoConfiguration_withoutJdbcTemplate_doesNotRegisterOutboxBeans() {
        contextRunner
                .withPropertyValues("utm.outbox.enabled=true")
                .run(context -> {
                    assertThat(context).doesNotHaveBean(OutboxEventRepository.class);
                    assertThat(context).doesNotHaveBean(OutboxPublisher.class);
                });
    }

    @Test
    @DisplayName("Should register all outbox beans after real JDBC and Kafka auto-configurations when utm.outbox.enabled=true")
    void autoConfiguration_withRealJdbcAndKafkaAutoConfigsAndEnabled_registersAllOutboxBeans() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(
                        UtmOutboxAutoConfiguration.class,
                        DataSourceAutoConfiguration.class,
                        JdbcTemplateAutoConfiguration.class,
                        KafkaAutoConfiguration.class))
                .withPropertyValues(
                        "utm.outbox.enabled=true",
                        "spring.datasource.url=jdbc:h2:mem:outbox_enabled_test;DB_CLOSE_DELAY=-1",
                        "spring.datasource.driver-class-name=org.h2.Driver",
                        "spring.datasource.username=sa",
                        "spring.datasource.password=",
                        "spring.kafka.bootstrap-servers=localhost:9092")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(JdbcTemplate.class);
                    assertThat(context).hasSingleBean(KafkaTemplate.class);
                    assertThat(context).hasSingleBean(OutboxEventRepository.class);
                    assertThat(context).hasSingleBean(OutboxPublisher.class);
                    assertThat(context).hasSingleBean(OutboxRelayScheduler.class);
                    assertThat(context).hasSingleBean(OutboxEventSender.class);
                });
    }

    @Test
    @DisplayName("Should not register outbox beans or relay scheduler by default when utm.outbox.enabled is omitted")
    void autoConfiguration_withRealJdbcAndKafkaAutoConfigsAndDefaultOptIn_doesNotRegisterOutboxBeans() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(
                        UtmOutboxAutoConfiguration.class,
                        DataSourceAutoConfiguration.class,
                        JdbcTemplateAutoConfiguration.class,
                        KafkaAutoConfiguration.class))
                .withPropertyValues(
                        "spring.datasource.url=jdbc:h2:mem:outbox_disabled_test;DB_CLOSE_DELAY=-1",
                        "spring.datasource.driver-class-name=org.h2.Driver",
                        "spring.datasource.username=sa",
                        "spring.datasource.password=",
                        "spring.kafka.bootstrap-servers=localhost:9092")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(JdbcTemplate.class);
                    assertThat(context).hasSingleBean(KafkaTemplate.class);
                    assertThat(context).doesNotHaveBean(OutboxEventRepository.class);
                    assertThat(context).doesNotHaveBean(OutboxPublisher.class);
                    assertThat(context).doesNotHaveBean(OutboxRelayScheduler.class);
                    assertThat(context).doesNotHaveBean(OutboxEventSender.class);
                });
    }

    @Test
    @DisplayName("Should defer event dispatch until TransactionSynchronization.afterCommit when transaction is active")
    void publish_activeTransaction_dispatchesOnlyOnAfterCommit() {
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        OutboxEventSender sender = mock(OutboxEventSender.class);
        OutboxEvent event = OutboxEvent.pending("Flight", "flight-1", "FLIGHT_STARTED", "utm.flight.events", "{}");
        when(repository.save(event)).thenReturn(event);

        OutboxPublisher publisher = new OutboxPublisher(repository, sender);
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);

        OutboxEvent saved = publisher.publish(event);

        assertThat(saved.id()).isEqualTo(event.id());
        verify(repository).save(event);
        verify(sender, never()).send(any());

        List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
        assertThat(synchronizations).hasSize(1);
        synchronizations.getFirst().afterCommit();

        verify(sender).send(event);
        verify(repository).markPublished(eq(event.id()), any(Instant.class));
    }

    @Test
    @DisplayName("Should mark outbox event as FAILED when sender throws an exception")
    void publish_senderFailure_marksEventFailed() {
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        OutboxEventSender sender = mock(OutboxEventSender.class);
        OutboxEvent event = OutboxEvent.pending("Flight", "flight-2", "FLIGHT_COMPLETED", "utm.flight.events", "{}");
        when(repository.save(event)).thenReturn(event);
        doThrow(new IllegalStateException("Kafka broker unavailable")).when(sender).send(event);

        OutboxPublisher publisher = new OutboxPublisher(repository, sender);
        publisher.publish(event);

        verify(repository).markFailed(event.id(), "Kafka broker unavailable");
        verify(repository, never()).markPublished(any(), any());
    }

    @Test
    @DisplayName("Should reject unsafe SQL table identifiers in JdbcOutboxEventRepository")
    void jdbcRepository_unsafeTableName_throwsIllegalArgumentException() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        assertThatThrownBy(() -> new JdbcOutboxEventRepository(jdbcTemplate, "outbox; DROP TABLE users"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Should await Kafka send future and mark event FAILED when broker send fails asynchronously")
    @SuppressWarnings("unchecked")
    void kafkaOutboxSender_failedFuture_marksEventFailedInsteadOfPublished() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        KafkaTemplate<String, Object> kafkaTemplate = mock(KafkaTemplate.class);
        when(kafkaTemplate.send(any(), any(), any()))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("Broker unavailable")));

        contextRunner
                .withPropertyValues("utm.outbox.enabled=true")
                .withBean(JdbcTemplate.class, () -> jdbcTemplate)
                .withBean(KafkaTemplate.class, () -> kafkaTemplate)
                .run(context -> {
                    OutboxEventSender sender = context.getBean(OutboxEventSender.class);
                    OutboxEventRepository repository = mock(OutboxEventRepository.class);
                    OutboxEvent event = OutboxEvent.pending("Flight", "flight-3", "FLIGHT_STARTED", "utm.flight.events", "{}");
                    when(repository.save(event)).thenReturn(event);

                    OutboxPublisher publisher = new OutboxPublisher(repository, sender);
                    publisher.publish(event);

                    verify(repository).markFailed(eq(event.id()), any());
                    verify(repository, never()).markPublished(any(), any());
                });
    }

    @Test
    @DisplayName("Should deserialize JSON object payloads to Map before sending via JSON-serializer KafkaTemplate")
    @SuppressWarnings("unchecked")
    void kafkaOutboxSender_jsonPayloadWithJsonSerializer_sendsStructuredObject() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        KafkaTemplate<String, Object> kafkaTemplate = mock(KafkaTemplate.class);
        when(kafkaTemplate.send(any(), any(), any())).thenReturn(CompletableFuture.completedFuture(null));

        contextRunner
                .withPropertyValues("utm.outbox.enabled=true")
                .withBean(JdbcTemplate.class, () -> jdbcTemplate)
                .withBean(KafkaTemplate.class, () -> kafkaTemplate)
                .run(context -> {
                    OutboxEventSender sender = context.getBean(OutboxEventSender.class);
                    OutboxEvent event = OutboxEvent.pending(
                            "Flight", "flight-4", "FLIGHT_STARTED", "utm.flight.events",
                            "{\"eventType\":\"FLIGHT_STARTED\",\"flightId\":\"flight-4\"}");

                    sender.send(event);

                    ArgumentCaptor<Object> payloadCaptor = ArgumentCaptor.forClass(Object.class);
                    verify(kafkaTemplate).send(eq("utm.flight.events"), eq("flight-4"), payloadCaptor.capture());
                    assertThat(payloadCaptor.getValue()).isInstanceOf(Map.class);
                    Map<?, ?> sentMap = (Map<?, ?>) payloadCaptor.getValue();
                    assertThat(sentMap.get("eventType")).isEqualTo("FLIGHT_STARTED");
                    assertThat(sentMap.get("flightId")).isEqualTo("flight-4");
                });
    }

    @Test
    @DisplayName("Should preserve raw JSON string payload when ProducerFactory configures StringSerializer")
    @SuppressWarnings("unchecked")
    void kafkaOutboxSender_stringSerializerConfigured_sendsRawString() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        KafkaTemplate<String, Object> kafkaTemplate = mock(KafkaTemplate.class);
        ProducerFactory<String, Object> producerFactory = mock(ProducerFactory.class);
        when(kafkaTemplate.getProducerFactory()).thenReturn(producerFactory);
        when(producerFactory.getConfigurationProperties())
                .thenReturn(Map.of(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class));
        when(kafkaTemplate.send(any(), any(), any())).thenReturn(CompletableFuture.completedFuture(null));

        String rawJson = "{\"eventType\":\"DEVICE_LINKED\"}";
        contextRunner
                .withPropertyValues("utm.outbox.enabled=true")
                .withBean(JdbcTemplate.class, () -> jdbcTemplate)
                .withBean(KafkaTemplate.class, () -> kafkaTemplate)
                .run(context -> {
                    OutboxEventSender sender = context.getBean(OutboxEventSender.class);
                    OutboxEvent event = OutboxEvent.pending(
                            "Device", "drone-1", "DEVICE_LINKED", "utm.connectivity.device.events", rawJson);

                    sender.send(event);

                    verify(kafkaTemplate).send("utm.connectivity.device.events", "drone-1", rawJson);
                });
    }

    @Test
    @DisplayName("Should auto-configure OutboxRelayScheduler and relay pending events when poller runs")
    void autoConfiguration_registersRelaySchedulerAndHonorsDisableFlag() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        OutboxPublisher customPublisher = mock(OutboxPublisher.class);
        when(customPublisher.relayPendingBatch(25)).thenReturn(2);

        contextRunner
                .withPropertyValues("utm.outbox.enabled=true", "utm.outbox.batch-size=25")
                .withBean(JdbcTemplate.class, () -> jdbcTemplate)
                .withBean(OutboxPublisher.class, () -> customPublisher)
                .run(context -> {
                    assertThat(context).hasSingleBean(OutboxRelayScheduler.class);
                    context.getBean(OutboxRelayScheduler.class).pollAndRelay();
                    verify(customPublisher).relayPendingBatch(25);
                });

        contextRunner
                .withPropertyValues("utm.outbox.enabled=true", "utm.outbox.poller-enabled=false")
                .withBean(JdbcTemplate.class, () -> jdbcTemplate)
                .run(context -> assertThat(context).doesNotHaveBean(OutboxRelayScheduler.class));
    }
}
