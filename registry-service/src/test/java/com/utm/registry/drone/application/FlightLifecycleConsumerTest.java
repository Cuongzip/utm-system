package com.utm.registry.drone.application;

import com.utm.commonlibrary.kafka.event.FlightLifecycleEvent;
import com.utm.registry.drone.domain.model.DroneStatus;
import com.utm.registry.drone.infrastructure.kafka.FlightLifecycleConsumer;
import com.utm.registry.drone.infrastructure.persistence.entity.Drone;
import com.utm.registry.drone.infrastructure.persistence.repository.DroneRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.MessageHeaders;

import java.time.ZonedDateTime;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: FlightLifecycleConsumer & DroneFlightSyncHandler")
class FlightLifecycleConsumerTest {

    @Mock
    private DroneRepository droneRepository;

    private FlightLifecycleConsumer consumer;

    @BeforeEach
    void setUp() {
        DroneFlightSyncHandler handler = new DroneFlightSyncHandler(droneRepository);
        consumer = new FlightLifecycleConsumer(handler);
    }

    @Test
    @DisplayName("FLIGHT_COMPLETED at RECHARGE hub updates battery from telemetry and transitions drone to CHARGING")
    void onFlightEventReceived_completedAtRechargeStop_setsChargingStatusAndBattery() {
        Drone drone = Drone.builder()
                .id("drone-1")
                .status(DroneStatus.IN_FLIGHT)
                .currentBatteryPct(100.0)
                .totalFlights(5)
                .totalFlightHours(2.0)
                .build();
        when(droneRepository.findById("drone-1")).thenReturn(Optional.of(drone));

        FlightLifecycleEvent event = new FlightLifecycleEvent(
                FlightLifecycleEvent.FLIGHT_COMPLETED,
                "flt-1", "FLT-1", "msn-1", "exec-1", 0, 2,
                "drone-1", "hub-a", "hub-b", "hub-b",
                "completed", null, 0.5, null, ZonedDateTime.now(),
                24.5, "recharge", null);

        consumer.processMessage("exec-1", event, new MessageHeaders(Map.of()));

        assertThat(drone.getCurrentHubId()).isEqualTo("hub-b");
        assertThat(drone.getCurrentBatteryPct()).isEqualTo(24.5);
        assertThat(drone.getStatus()).isEqualTo(DroneStatus.CHARGING);
        assertThat(drone.getTotalFlights()).isEqualTo(6);
        verify(droneRepository).save(drone);
    }

    @Test
    @DisplayName("FLIGHT_COMPLETED at BATTERY_SWAP hub resets battery to 100% and sets status AVAILABLE")
    void onFlightEventReceived_completedAtBatterySwapStop_resetsBatteryToFull() {
        Drone drone = Drone.builder()
                .id("drone-2")
                .status(DroneStatus.IN_FLIGHT)
                .currentBatteryPct(80.0)
                .totalFlights(1)
                .build();
        when(droneRepository.findById("drone-2")).thenReturn(Optional.of(drone));

        FlightLifecycleEvent event = new FlightLifecycleEvent(
                FlightLifecycleEvent.FLIGHT_COMPLETED,
                "flt-2", "FLT-2", "msn-1", "exec-1", 0, 2,
                "drone-2", "hub-a", "hub-b", "hub-b",
                "completed", null, 0.3, null, ZonedDateTime.now(),
                28.0, "battery_swap", null);

        consumer.processMessage("exec-1", event, new MessageHeaders(Map.of()));

        assertThat(drone.getCurrentBatteryPct()).isEqualTo(100.0);
        assertThat(drone.getStatus()).isEqualTo(DroneStatus.AVAILABLE);
        verify(droneRepository).save(drone);
    }

    @Test
    @DisplayName("FLIGHT_COMPLETED at PAYLOAD_DROPOFF hub preserves reduced ending battery and sets AVAILABLE")
    void onFlightEventReceived_completedAtPayloadDropoff_preservesReducedBattery() {
        Drone drone = Drone.builder()
                .id("drone-3")
                .status(DroneStatus.IN_FLIGHT)
                .currentBatteryPct(100.0)
                .totalFlights(2)
                .build();
        when(droneRepository.findById("drone-3")).thenReturn(Optional.of(drone));

        FlightLifecycleEvent event = new FlightLifecycleEvent(
                FlightLifecycleEvent.FLIGHT_COMPLETED,
                "flt-3", "FLT-3", "msn-1", "exec-1", 0, 2,
                "drone-3", "hub-a", "hub-b", "hub-b",
                "completed", null, 0.2, null, ZonedDateTime.now(),
                52.0, "payload_dropoff", null);

        consumer.processMessage("exec-1", event, new MessageHeaders(Map.of()));

        assertThat(drone.getCurrentBatteryPct()).isEqualTo(52.0);
        assertThat(drone.getStatus()).isEqualTo(DroneStatus.AVAILABLE);
        verify(droneRepository).save(drone);
    }

    @Test
    @DisplayName("FLIGHT_DIVERTED keeps drone IN_FLIGHT until actual FLIGHT_COMPLETED touchdown at departure hub")
    void onFlightEventReceived_divertedThenCompletedAtDepartureHub_keepsInFlightThenLandsAtDepartureHub() {
        Drone drone = Drone.builder()
                .id("drone-4")
                .status(DroneStatus.IN_FLIGHT)
                .currentBatteryPct(90.0)
                .totalFlights(3)
                .build();
        when(droneRepository.findById("drone-4")).thenReturn(Optional.of(drone));

        FlightLifecycleEvent divertedEvent = new FlightLifecycleEvent(
                FlightLifecycleEvent.FLIGHT_DIVERTED,
                "flt-4", "FLT-4", null, null, null, null,
                "drone-4", "hub-dep", "hub-dep", "hub-dep",
                "diverted", null, null, "RTH to departure hub", ZonedDateTime.now(),
                84.0, null, null);

        consumer.processMessage("flt-4", divertedEvent, new MessageHeaders(Map.of()));

        assertThat(drone.getStatus()).isEqualTo(DroneStatus.IN_FLIGHT);
        assertThat(drone.getCurrentHubId()).isNull();
        assertThat(drone.getCurrentBatteryPct()).isEqualTo(84.0);

        FlightLifecycleEvent completedAtDep = new FlightLifecycleEvent(
                FlightLifecycleEvent.FLIGHT_COMPLETED,
                "flt-4", "FLT-4", null, null, null, null,
                "drone-4", "hub-dep", "hub-arr", "hub-dep",
                "completed", null, 0.25, "RTH completed", ZonedDateTime.now(),
                76.5, "none", null);

        consumer.processMessage("flt-4", completedAtDep, new MessageHeaders(Map.of()));

        assertThat(drone.getStatus()).isEqualTo(DroneStatus.AVAILABLE);
        assertThat(drone.getCurrentHubId()).isEqualTo("hub-dep");
        assertThat(drone.getCurrentBatteryPct()).isEqualTo(76.5);
    }
}
