package com.utm.registry;

import com.utm.commonlibrary.kafka.event.DroneCommandAckEvent;
import com.utm.commonlibrary.kafka.event.FlightLifecycleEvent;
import com.utm.contracts.event.DeviceLinkContractEvent;
import com.utm.contracts.event.FlightLifecycleContractEvent;
import com.utm.registry.drone.application.DroneCommandAckHandler;
import com.utm.registry.drone.application.DroneDeviceLinkProjectionHandler;
import com.utm.registry.drone.application.DroneFlightSyncHandler;
import com.utm.registry.drone.domain.model.CommandStatus;
import com.utm.registry.drone.domain.model.DroneStatus;
import com.utm.registry.drone.infrastructure.kafka.DeviceLinkEventConsumer;
import com.utm.registry.drone.infrastructure.kafka.DroneCommandAckConsumer;
import com.utm.registry.drone.infrastructure.kafka.FlightLifecycleConsumer;
import com.utm.registry.drone.infrastructure.persistence.entity.Drone;
import com.utm.registry.drone.infrastructure.persistence.entity.DroneCommand;
import com.utm.registry.drone.infrastructure.persistence.entity.DroneDeviceLinkProjection;
import com.utm.registry.drone.infrastructure.persistence.repository.DroneCommandRepository;
import com.utm.registry.drone.infrastructure.persistence.repository.DroneDeviceLinkProjectionRepository;
import com.utm.registry.drone.infrastructure.persistence.repository.DroneRepository;
import com.utm.registry.hub.application.HubFlightProjectionHandler;
import com.utm.registry.hub.infrastructure.kafka.HubFlightLifecycleConsumer;
import com.utm.registry.hub.infrastructure.persistence.entity.HubActiveFlightProjection;
import com.utm.registry.hub.infrastructure.persistence.repository.HubActiveFlightProjectionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.MessageHeaders;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.lang.reflect.Method;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

@SpringJUnitConfig(classes = RegistryKafkaTransactionalProxyTest.TestConfig.class)
@DisplayName("Spring AOP Proxy Tests: Registry Kafka Consumers @Transactional Delegation")
class RegistryKafkaTransactionalProxyTest {

    @Configuration
    @EnableTransactionManagement
    static class TestConfig {

        @Bean
        RecordingTransactionManager transactionManager() {
            return new RecordingTransactionManager();
        }

        @Bean
        DroneRepository droneRepository() {
            return mock(DroneRepository.class);
        }

        @Bean
        DroneCommandRepository droneCommandRepository() {
            return mock(DroneCommandRepository.class);
        }

        @Bean
        DroneFlightSyncHandler droneFlightSyncHandler(DroneRepository droneRepository) {
            return new DroneFlightSyncHandler(droneRepository);
        }

        @Bean
        FlightLifecycleConsumer flightLifecycleConsumer(DroneFlightSyncHandler handler) {
            return new FlightLifecycleConsumer(handler);
        }

        @Bean
        DroneCommandAckHandler droneCommandAckHandler(DroneCommandRepository droneCommandRepository) {
            return new DroneCommandAckHandler(droneCommandRepository);
        }

        @Bean
        DroneCommandAckConsumer droneCommandAckConsumer(DroneCommandAckHandler handler) {
            return new DroneCommandAckConsumer(handler);
        }

        @Bean
        DroneDeviceLinkProjectionRepository deviceLinkProjectionRepository() {
            return mock(DroneDeviceLinkProjectionRepository.class);
        }

        @Bean
        DroneDeviceLinkProjectionHandler deviceLinkProjectionHandler(
                DroneDeviceLinkProjectionRepository repository) {
            return new DroneDeviceLinkProjectionHandler(repository);
        }

        @Bean
        DeviceLinkEventConsumer deviceLinkEventConsumer(DroneDeviceLinkProjectionHandler handler) {
            return new DeviceLinkEventConsumer(handler);
        }

        @Bean
        HubActiveFlightProjectionRepository hubActiveFlightProjectionRepository() {
            return mock(HubActiveFlightProjectionRepository.class);
        }

        @Bean
        HubFlightProjectionHandler hubFlightProjectionHandler(
                HubActiveFlightProjectionRepository repository) {
            return new HubFlightProjectionHandler(repository);
        }

        @Bean
        HubFlightLifecycleConsumer hubFlightLifecycleConsumer(HubFlightProjectionHandler handler) {
            return new HubFlightLifecycleConsumer(handler);
        }
    }

    static class RecordingTransactionManager extends AbstractPlatformTransactionManager {
        final AtomicInteger beginCount = new AtomicInteger();
        final AtomicInteger commitCount = new AtomicInteger();
        final AtomicInteger rollbackCount = new AtomicInteger();

        void resetCounters() {
            beginCount.set(0);
            commitCount.set(0);
            rollbackCount.set(0);
        }

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
            beginCount.incrementAndGet();
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
            commitCount.incrementAndGet();
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
            rollbackCount.incrementAndGet();
        }
    }

    @Autowired
    private RecordingTransactionManager transactionManager;

    @Autowired
    private DroneRepository droneRepository;

    @Autowired
    private DroneCommandRepository droneCommandRepository;

    @Autowired
    private DroneFlightSyncHandler droneFlightSyncHandler;

    @Autowired
    private FlightLifecycleConsumer flightLifecycleConsumer;

    @Autowired
    private DroneCommandAckHandler droneCommandAckHandler;

    @Autowired
    private DroneCommandAckConsumer droneCommandAckConsumer;

    @Autowired
    private DroneDeviceLinkProjectionRepository deviceLinkProjectionRepository;

    @Autowired
    private DroneDeviceLinkProjectionHandler deviceLinkProjectionHandler;

    @Autowired
    private DeviceLinkEventConsumer deviceLinkEventConsumer;

    @Autowired
    private HubActiveFlightProjectionRepository hubActiveFlightProjectionRepository;

    @Autowired
    private HubFlightProjectionHandler hubFlightProjectionHandler;

    @Autowired
    private HubFlightLifecycleConsumer hubFlightLifecycleConsumer;

    @BeforeEach
    void setUp() {
        transactionManager.resetCounters();
        reset(droneRepository);
        reset(droneCommandRepository);
        reset(deviceLinkProjectionRepository);
        reset(hubActiveFlightProjectionRepository);
    }

    @Test
    @DisplayName("All Kafka handlers are Spring AOP proxies and consumers declare zero @Transactional methods")
    void handlersAreProxiedAndConsumersHaveNoTransactionalMethods() {
        assertThat(AopUtils.isAopProxy(droneFlightSyncHandler)).isTrue();
        assertThat(AopUtils.isAopProxy(droneCommandAckHandler)).isTrue();
        assertThat(AopUtils.isAopProxy(deviceLinkProjectionHandler)).isTrue();
        assertThat(AopUtils.isAopProxy(hubFlightProjectionHandler)).isTrue();

        for (Method m : FlightLifecycleConsumer.class.getDeclaredMethods()) {
            assertThat(m.isAnnotationPresent(Transactional.class)).isFalse();
        }
        for (Method m : DroneCommandAckConsumer.class.getDeclaredMethods()) {
            assertThat(m.isAnnotationPresent(Transactional.class)).isFalse();
        }
        for (Method m : DeviceLinkEventConsumer.class.getDeclaredMethods()) {
            assertThat(m.isAnnotationPresent(Transactional.class)).isFalse();
        }
        for (Method m : HubFlightLifecycleConsumer.class.getDeclaredMethods()) {
            assertThat(m.isAnnotationPresent(Transactional.class)).isFalse();
        }
    }

    @Test
    @DisplayName("FlightLifecycleConsumer.processMessage executes DB sync inside an active Spring transaction and commits")
    void flightLifecycleConsumer_opensAndCommitsTransactionViaProxy() {
        AtomicBoolean txActiveDuringSave = new AtomicBoolean(false);
        Drone drone = Drone.builder().id("drone-tx-1").status(DroneStatus.AVAILABLE).build();

        when(droneRepository.findById("drone-tx-1")).thenReturn(Optional.of(drone));
        when(droneRepository.save(any(Drone.class))).thenAnswer(inv -> {
            txActiveDuringSave.set(TransactionSynchronizationManager.isActualTransactionActive());
            return inv.getArgument(0);
        });

        FlightLifecycleEvent event = new FlightLifecycleEvent(
                FlightLifecycleEvent.FLIGHT_STARTED,
                "flt-1", "FLT-1", null, null, null, null,
                "drone-tx-1", "hub-a", "hub-b", null,
                "active", null, null, null, ZonedDateTime.now(),
                null, null, null);

        flightLifecycleConsumer.processMessage("flt-1", event, new MessageHeaders(Map.of()));

        assertThat(txActiveDuringSave).isTrue();
        assertThat(transactionManager.beginCount.get()).isEqualTo(1);
        assertThat(transactionManager.commitCount.get()).isEqualTo(1);
        assertThat(transactionManager.rollbackCount.get()).isZero();
    }

    @Test
    @DisplayName("FlightLifecycleConsumer.processMessage rolls back transaction when repository throws RuntimeException")
    void flightLifecycleConsumer_rollsBackOnRuntimeException() {
        Drone drone = Drone.builder().id("drone-tx-err").status(DroneStatus.AVAILABLE).build();
        when(droneRepository.findById("drone-tx-err")).thenReturn(Optional.of(drone));
        when(droneRepository.save(any(Drone.class))).thenThrow(new IllegalStateException("DB write failed"));

        FlightLifecycleEvent event = new FlightLifecycleEvent(
                FlightLifecycleEvent.FLIGHT_STARTED,
                "flt-err", "FLT-ERR", null, null, null, null,
                "drone-tx-err", "hub-a", "hub-b", null,
                "active", null, null, null, ZonedDateTime.now(),
                null, null, null);

        assertThatThrownBy(() -> flightLifecycleConsumer.processMessage("flt-err", event, new MessageHeaders(Map.of())))
                .isInstanceOf(IllegalStateException.class);

        assertThat(transactionManager.beginCount.get()).isEqualTo(1);
        assertThat(transactionManager.commitCount.get()).isZero();
        assertThat(transactionManager.rollbackCount.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("DroneCommandAckConsumer.processMessage executes DB update inside an active Spring transaction and commits")
    void droneCommandAckConsumer_opensAndCommitsTransactionViaProxy() {
        AtomicBoolean txActiveDuringSave = new AtomicBoolean(false);
        DroneCommand cmd = DroneCommand.builder().id("cmd-tx-1").status(CommandStatus.SENT).build();

        when(droneCommandRepository.findById("cmd-tx-1")).thenReturn(Optional.of(cmd));
        when(droneCommandRepository.save(any(DroneCommand.class))).thenAnswer(inv -> {
            txActiveDuringSave.set(TransactionSynchronizationManager.isActualTransactionActive());
            return inv.getArgument(0);
        });

        DroneCommandAckEvent ack = new DroneCommandAckEvent(
                "cmd-tx-1", "drone-1", "flt-1", "RTL", "acknowledged", 0, null, ZonedDateTime.now());

        droneCommandAckConsumer.processMessage("cmd-tx-1", ack, new MessageHeaders(Map.of()));

        assertThat(txActiveDuringSave).isTrue();
        assertThat(transactionManager.beginCount.get()).isEqualTo(1);
        assertThat(transactionManager.commitCount.get()).isEqualTo(1);
        assertThat(transactionManager.rollbackCount.get()).isZero();
    }

    @Test
    @DisplayName("DeviceLinkEventConsumer.processMessage executes projection upsert inside active Spring transaction")
    void deviceLinkEventConsumer_opensAndCommitsTransactionViaProxy() {
        AtomicBoolean txActiveDuringSave = new AtomicBoolean(false);
        when(deviceLinkProjectionRepository.findById("drone-dev-1")).thenReturn(Optional.empty());
        when(deviceLinkProjectionRepository.save(any(DroneDeviceLinkProjection.class))).thenAnswer(inv -> {
            txActiveDuringSave.set(TransactionSynchronizationManager.isActualTransactionActive());
            return inv.getArgument(0);
        });

        DeviceLinkContractEvent event = new DeviceLinkContractEvent(
                DeviceLinkContractEvent.DEVICE_CONNECTED,
                "dev-tx-1", "drone-dev-1", "MAC-TX-1", "MAVLINK", "ONLINE", "ACTIVE",
                Instant.now(), Instant.now());

        deviceLinkEventConsumer.processMessage("drone-dev-1", event, new MessageHeaders(Map.of()));

        assertThat(txActiveDuringSave).isTrue();
        assertThat(transactionManager.beginCount.get()).isEqualTo(1);
        assertThat(transactionManager.commitCount.get()).isEqualTo(1);
        assertThat(transactionManager.rollbackCount.get()).isZero();
    }

    @Test
    @DisplayName("HubFlightLifecycleConsumer.processMessage executes projection upsert inside active Spring transaction")
    void hubFlightLifecycleConsumer_opensAndCommitsTransactionViaProxy() {
        AtomicBoolean txActiveDuringSave = new AtomicBoolean(false);
        when(hubActiveFlightProjectionRepository.findById("flt-hub-tx")).thenReturn(Optional.empty());
        when(hubActiveFlightProjectionRepository.save(any(HubActiveFlightProjection.class))).thenAnswer(inv -> {
            txActiveDuringSave.set(TransactionSynchronizationManager.isActualTransactionActive());
            return inv.getArgument(0);
        });

        FlightLifecycleContractEvent event = new FlightLifecycleContractEvent(
                FlightLifecycleContractEvent.FLIGHT_STARTED,
                "flt-hub-tx", "FL-HUB-1", null, null, null, null,
                "drone-1", "hub-dep", "hub-arr", "hub-arr", "active",
                null, null, null, Instant.now(), null, null, null);

        hubFlightLifecycleConsumer.processMessage("flt-hub-tx", event, new MessageHeaders(Map.of()));

        assertThat(txActiveDuringSave).isTrue();
        assertThat(transactionManager.beginCount.get()).isEqualTo(1);
        assertThat(transactionManager.commitCount.get()).isEqualTo(1);
        assertThat(transactionManager.rollbackCount.get()).isZero();
    }
}
