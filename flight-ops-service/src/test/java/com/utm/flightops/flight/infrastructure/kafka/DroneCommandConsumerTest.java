package com.utm.flightops.flight.infrastructure.kafka;

import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.commonlibrary.kafka.event.DroneCommandEvent;
import com.utm.flightops.flight.application.FlightConformanceService;
import com.utm.flightops.flight.application.FlightService;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.ZonedDateTime;
import java.util.Optional;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: DroneCommandConsumer (C2 Conformance Override Lifecycle)")
class DroneCommandConsumerTest {

    @Mock
    private FlightRepository flightRepository;

    @Mock
    private FlightService flightService;

    @Mock
    private FlightConformanceService conformanceService;

    private DroneCommandConsumer consumer;
    private Flight activeFlight;

    @BeforeEach
    void setUp() {
        consumer = DroneCommandConsumer.createForTest(
                flightRepository, flightService, CommonJacksonConfig.SHARED_MAPPER, conformanceService);
        activeFlight = Flight.builder()
                .id("flight-acas-1")
                .droneId("drone-acas-1")
                .status(FlightStatus.ACTIVE)
                .build();
    }

    @Test
    @DisplayName("SET_ALTITUDE records commanded altitude override while RESUME releases with grace and RTL clears immediately")
    void onCommandReceived_managesAltitudeOverrideLifecycle() {
        when(flightRepository.findById("flight-acas-1")).thenReturn(Optional.of(activeFlight));

        consumer.onCommandReceived("drone-acas-1", new DroneCommandEvent(
                "cmd-1", "drone-acas-1", "flight-acas-1", "SET_ALTITUDE", 0,
                "{\"targetAltitude\":130.0,\"source\":\"ACAS_RA\"}", "PENDING", ZonedDateTime.now()));
        verify(conformanceService).recordCommandedAltitudeOverride("flight-acas-1", 130.0);

        consumer.onCommandReceived("drone-acas-1", new DroneCommandEvent(
                "cmd-2", "drone-acas-1", "flight-acas-1", "RESUME", 1,
                "{\"reason\":\"CLEAR_OF_CONFLICT\"}", "PENDING", ZonedDateTime.now()));
        verify(conformanceService).releaseCommandedAltitudeOverrideWithGrace("flight-acas-1", 25L);

        consumer.onCommandReceived("drone-acas-1", new DroneCommandEvent(
                "cmd-3", "drone-acas-1", "flight-acas-1", "RTL", 0,
                "{}", "PENDING", ZonedDateTime.now()));
        verify(conformanceService).clearCommandedAltitudeOverride("flight-acas-1");
    }
}
