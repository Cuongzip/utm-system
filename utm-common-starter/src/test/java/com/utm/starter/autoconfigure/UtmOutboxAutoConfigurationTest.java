package com.utm.starter.autoconfigure;

import com.utm.starter.outbox.JdbcOutboxEventRepository;
import com.utm.starter.outbox.OutboxEvent;
import com.utm.starter.outbox.OutboxEventRepository;
import com.utm.starter.outbox.OutboxEventSender;
import com.utm.starter.outbox.OutboxPublisher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.List;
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
    @DisplayName("Should auto-configure repository and publisher when JdbcTemplate bean is present")
    void autoConfiguration_withJdbcTemplate_registersOutboxBeans() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        contextRunner
                .withBean(JdbcTemplate.class, () -> jdbcTemplate)
                .run(context -> {
                    assertThat(context).hasSingleBean(OutboxEventRepository.class);
                    assertThat(context).hasSingleBean(OutboxPublisher.class);
                });
    }

    @Test
    @DisplayName("Should back off cleanly in DB-less services without JdbcTemplate")
    void autoConfiguration_withoutJdbcTemplate_doesNotRegisterOutboxBeans() {
        contextRunner.run(context -> {
            assertThat(context).doesNotHaveBean(OutboxEventRepository.class);
            assertThat(context).doesNotHaveBean(OutboxPublisher.class);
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
}
