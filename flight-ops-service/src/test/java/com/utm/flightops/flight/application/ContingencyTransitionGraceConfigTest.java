package com.utm.flightops.flight.application;

import com.utm.flightops.flight.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.flight.api.viewmodel.client.TelemetryBriefVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightVm;
import com.utm.flightops.flight.api.viewmodel.flight.LocationVm;
import com.utm.flightops.flight.domain.engine.FlightContingencyCalculator;
import com.utm.flightops.flight.domain.engine.FlightStateMachine;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.domain.model.GeoJsonLineString;
import com.utm.flightops.flight.infrastructure.client.DroneClientService;
import com.utm.flightops.flight.infrastructure.client.HubClientService;
import com.utm.flightops.flight.infrastructure.client.TelemetryClientService;
import com.utm.flightops.flight.infrastructure.config.OptionalBeanProvider;
import com.utm.flightops.flight.infrastructure.mapper.FlightMapper;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightRepository;
import com.utm.flightops.flight.infrastructure.redis.ConformanceStateStore;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: Contingency Transition Grace Configuration")
class ContingencyTransitionGraceConfigTest {

    @Mock
    private FlightRepository flightRepository;

    @Mock
    private FlightMapper flightMapper;

    @Mock
    private DroneClientService droneClientService;

    @Mock
    private HubClientService hubClientService;

    @Mock
    private TelemetryClientService telemetryClientService;

    @Mock
    private ConformanceStateStore conformanceStateStore;

    @Test
    @DisplayName("FlightContingencySupport applies configured positive grace seconds when recording corridor")
    void contingencySupport_positiveGraceSeconds_recordsExpectedGraceDeadline() {
        Flight flight = activeFlight("flt-cs-30");
        when(flightRepository.saveAndFlush(flight)).thenReturn(flight);
        List<List<Double>> corridor = List.of(
                List.of(106.7000, 10.7700, 60.0),
                List.of(106.7100, 10.7800, 0.0));

        FlightContingencySupport support = createContingencySupport(30L);
        Instant before = Instant.now();
        support.persistContingencyCorridor("flt-cs-30", flight, "hub-alt", corridor, "Divert", "hub-alt", "Contingency");
        Instant after = Instant.now();

        ArgumentCaptor<Instant> graceCaptor = ArgumentCaptor.forClass(Instant.class);
        verify(conformanceStateStore).recordContingencyCorridor(eq("flt-cs-30"), anyList(), graceCaptor.capture());
        assertThat(graceCaptor.getValue())
                .isNotNull()
                .isBetween(before.plusSeconds(30), after.plusSeconds(30));
    }

    @Test
    @DisplayName("FlightContingencySupport disables transition grace when configured to zero or negative")
    void contingencySupport_zeroOrNegativeGrace_recordsNullGraceUntil() {
        List<List<Double>> corridor = List.of(
                List.of(106.7000, 10.7700, 60.0),
                List.of(106.7100, 10.7800, 0.0));

        Flight zeroFlight = activeFlight("flt-cs-0");
        when(flightRepository.saveAndFlush(zeroFlight)).thenReturn(zeroFlight);
        createContingencySupport(0L).persistContingencyCorridor(
                "flt-cs-0", zeroFlight, "hub-alt", corridor, "Divert", "hub-alt", "Contingency");
        verify(conformanceStateStore).recordContingencyCorridor(eq("flt-cs-0"), anyList(), eq(null));

        Flight negFlight = activeFlight("flt-cs-neg");
        when(flightRepository.saveAndFlush(negFlight)).thenReturn(negFlight);
        createContingencySupport(-5L).persistContingencyCorridor(
                "flt-cs-neg", negFlight, "hub-alt", corridor, "Divert", "hub-alt", "Contingency");
        verify(conformanceStateStore).recordContingencyCorridor(eq("flt-cs-neg"), anyList(), eq(null));
    }

    @Test
    @DisplayName("FlightTacticalControlUseCase honors positive, zero, and negative contingency transition grace")
    void tacticalControl_configuredGraceSeconds_propagatesToStateStore() {
        Flight positiveFlight = activeFlight("flt-tc-30");
        stubDivertDependencies(positiveFlight);
        FlightServiceImpl service30 = createFlightService(30L);

        Instant before = Instant.now();
        service30.divertFlight("flt-tc-30", "hub-divert", "ATC diversion");
        Instant after = Instant.now();

        ArgumentCaptor<Instant> graceCaptor = ArgumentCaptor.forClass(Instant.class);
        verify(conformanceStateStore).recordContingencyCorridor(eq("flt-tc-30"), anyList(), graceCaptor.capture());
        assertThat(graceCaptor.getValue())
                .isNotNull()
                .isBetween(before.plusSeconds(30), after.plusSeconds(30));

        Flight zeroFlight = activeFlight("flt-tc-0");
        stubDivertDependencies(zeroFlight);
        createFlightService(0L).divertFlight("flt-tc-0", "hub-divert", "ATC diversion");
        verify(conformanceStateStore).recordContingencyCorridor(eq("flt-tc-0"), anyList(), eq(null));

        Flight negFlight = activeFlight("flt-tc-neg");
        stubDivertDependencies(negFlight);
        createFlightService(-5L).divertFlight("flt-tc-neg", "hub-divert", "ATC diversion");
        verify(conformanceStateStore).recordContingencyCorridor(eq("flt-tc-neg"), anyList(), eq(null));
    }

    private FlightContingencySupport createContingencySupport(long graceSec) {
        return new FlightContingencySupport(
                flightRepository, droneClientService, hubClientService,
                new FlightStateMachine(), new FlightContingencyCalculator(),
                OptionalBeanProvider.empty(), OptionalBeanProvider.of(telemetryClientService),
                OptionalBeanProvider.empty(), OptionalBeanProvider.empty(),
                OptionalBeanProvider.empty(), OptionalBeanProvider.empty(),
                OptionalBeanProvider.of(conformanceStateStore), OptionalBeanProvider.empty(),
                graceSec);
    }

    private FlightServiceImpl createFlightService(long graceSec) {
        return FlightServiceTestAssembler.flightBuilder(
                        flightRepository, flightMapper, droneClientService, hubClientService)
                .telemetryClient(telemetryClientService)
                .conformanceStateStore(conformanceStateStore)
                .contingencyTransitionGraceSec(graceSec)
                .build();
    }

    private void stubDivertDependencies(Flight flight) {
        when(flightRepository.findById(flight.getId())).thenReturn(Optional.of(flight));
        when(telemetryClientService.getLatestFlightTelemetry(flight.getId())).thenReturn(Optional.of(
                new TelemetryBriefVm(10.7850, 106.7120, 75.0, 15.0, 45.0, 80.0, ZonedDateTime.now())));
        when(hubClientService.getHubById("hub-divert")).thenReturn(Optional.of(
                new HubBriefVm("hub-divert", "H-DIV", "Divert Hub", new LocationVm(10.7600, 106.6900), 10.0)));
        when(flightRepository.saveAndFlush(flight)).thenReturn(flight);
        when(flightMapper.toVm(flight)).thenReturn(mock(FlightVm.class));
    }

    private static Flight activeFlight(String id) {
        return Flight.builder()
                .id(id)
                .flightNumber("FLT-" + id)
                .droneId("drone-" + id)
                .departureHubId("hub-dep")
                .arrivalHubId("hub-arr")
                .cruisingAltitudeM(60.0)
                .status(FlightStatus.ACTIVE)
                .plannedRoute(GeoJsonLineString.of(List.of(
                        List.of(106.7000, 10.7700, 0.0),
                        List.of(106.7300, 10.8000, 0.0))))
                .build();
    }
}
