package com.utm.flightops.flight.application;

import com.utm.contracts.exception.NotFoundException;
import com.utm.flightops.flight.infrastructure.kafka.FlightEventPublisher;
import com.utm.flightops.flight.infrastructure.mapper.FlightConformanceMapper;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.entity.FlightConformance;
import com.utm.flightops.flight.domain.model.GeoJsonLineString;
import com.utm.flightops.flight.domain.model.ConformanceStatus;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.domain.model.OperationalIntentState;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightConformanceRepository;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightRepository;
import com.utm.flightops.flight.infrastructure.client.TelemetryClientService;
import com.utm.flightops.flight.api.viewmodel.client.TelemetryBriefVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightConformanceVm;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: FlightConformanceServiceImpl (Specification-Driven)")
class FlightConformanceServiceImplTest {

    @Mock
    private FlightRepository flightRepository;

    @Mock
    private FlightConformanceRepository conformanceRepository;

    @Mock
    private TelemetryClientService telemetryClientService;

    @Mock
    private FlightEventPublisher flightEventPublisher;

    @Mock
    private FlightConformanceMapper conformanceMapper;

    private FlightConformanceServiceImpl conformanceService;

    private static final String FLIGHT_ID = "flight-123-uuid";
    private Flight testFlight;
    private FlightConformance testConformance;
    private FlightConformanceVm testConformanceVm;

    @BeforeEach
    void setUp() {
        conformanceService = FlightServiceTestAssembler.conformanceBuilder(
                        flightRepository, conformanceRepository, telemetryClientService, conformanceMapper)
                .eventPublisher(flightEventPublisher)
                .build();
        testFlight = Flight.builder()
                .id(FLIGHT_ID)
                .flightNumber("FL-2026-001")
                .droneId("drone-001")
                .status(FlightStatus.ACTIVE)
                .conformanceStatus(ConformanceStatus.CONFORMANT)
                .cruisingAltitudeM(100.0)
                .plannedRoute(GeoJsonLineString.of(List.of(
                        List.of(106.7009, 10.7769),
                        List.of(106.6598, 10.7554))))
                .build();

        testConformance = FlightConformance.builder()
                .id("conf-001")
                .flight(testFlight)
                .status(ConformanceStatus.CONFORMANT)
                .corridorRadiusM(15.0)
                .altitudeBufferM(10.0)
                .currentLatitude(10.7769)
                .currentLongitude(106.7009)
                .currentAltitude(100.0)
                .build();

        testConformanceVm = new FlightConformanceVm(
                FLIGHT_ID,
                "conformant",
                0.0,
                0.0,
                15.0,
                10.0,
                10.7769,
                106.7009,
                100.0,
                15.0,
                45.0,
                ZonedDateTime.now(),
                ZonedDateTime.now(),
                null,
                ZonedDateTime.now(),
                ZonedDateTime.now()
        );
    }

    @Test
    @DisplayName("getConformance - when existing record found returns mapped VM")
    void getConformance_whenExisting_returnsMappedVm() {
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        FlightConformanceVm result = conformanceService.getConformance(FLIGHT_ID);

        assertThat(result).isNotNull();
        assertThat(result.flightId()).isEqualTo(FLIGHT_ID);
        assertThat(result.status()).isEqualTo("conformant");
        assertThat(result.corridorRadiusM()).isEqualTo(15.0);
    }

    @Test
    @DisplayName("getConformance - when not yet recorded creates default entity from flight and returns VM")
    void getConformance_whenNotYetRecorded_createsDefaultAndReturnsVm() {
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.empty());
        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceMapper.toEntity(testFlight)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        FlightConformanceVm result = conformanceService.getConformance(FLIGHT_ID);

        assertThat(result).isNotNull();
        assertThat(result.flightId()).isEqualTo(FLIGHT_ID);
        verify(conformanceMapper).toEntity(testFlight);
    }

    @Test
    @DisplayName("getConformance - when flight not found throws NotFoundException")
    void getConformance_whenFlightNotFound_throwsNotFoundException() {
        when(conformanceRepository.findByFlightId("unknown-flight")).thenReturn(Optional.empty());
        when(flightRepository.findById("unknown-flight")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> conformanceService.getConformance("unknown-flight"))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("evaluateFlightConformance - when flight not found throws NotFoundException")
    void evaluateFlightConformance_whenFlightNotFound_throwsNotFoundException() {
        when(flightRepository.findById("unknown-flight")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> conformanceService.evaluateFlightConformance("unknown-flight"))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("evaluateFlightConformance - when telemetry is empty handles missing telemetry and saves")
    void evaluateFlightConformance_whenTelemetryEmpty_handlesMissingTelemetry() {
        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.empty());
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        FlightConformanceVm result = conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(result).isNotNull();
        verify(conformanceRepository).save(testConformance);
    }

    @Test
    @DisplayName("evaluateFlightConformance - when telemetry is on corridor trajectory marks CONFORMANT")
    void evaluateFlightConformance_whenOnCorridor_marksConformant() {
        TelemetryBriefVm telemetry = new TelemetryBriefVm(
                10.7769, 106.7009, 100.0, 15.0, 45.0, 85.0, ZonedDateTime.now()
        );

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(telemetry));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        FlightConformanceVm result = conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(result).isNotNull();
        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONFORMANT);
        verify(conformanceRepository).save(testConformance);
    }

    @Test
    @DisplayName("evaluateFlightConformance - when telemetry is late beyond warning timeout marks NON_CONFORMING and reports signal_weak emergency without conflict bloat")
    void evaluateFlightConformance_whenTelemetryLate15s_marksNonConformingAndReportsSignalWeakEmergency() {
        TelemetryBriefVm lateTelemetry = new TelemetryBriefVm(
                10.7769, 106.7009, 100.0, 15.0, 45.0, 85.0, ZonedDateTime.now().minusSeconds(15)
        );

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(lateTelemetry));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.NON_CONFORMING);
        verify(flightEventPublisher, never()).publishConformanceConflictBreach(any(), any(), any(), anyString(), any(), any());
        verify(flightEventPublisher).publishConformanceEmergencyBreach(
                eq(testFlight), eq("signal_weak"), eq("warning"), anyString(), eq(lateTelemetry), any());
    }

    @Test
    @DisplayName("evaluateFlightConformance - when telemetry is late beyond contingent timeout marks CONTINGENT and triggers emergency without conflict bloat")
    void evaluateFlightConformance_whenTelemetryLate30s_marksContingentAndTriggersEmergency() {
        TelemetryBriefVm lostTelemetry = new TelemetryBriefVm(
                10.7769, 106.7009, 100.0, 15.0, 45.0, 85.0, ZonedDateTime.now().minusSeconds(30)
        );

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(lostTelemetry));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONTINGENT);
        verify(flightEventPublisher, never()).publishConformanceConflictBreach(any(), any(), any(), anyString(), any(), any());
        verify(flightEventPublisher).publishConformanceEmergencyBreach(eq(testFlight), eq("signal_lost"), eq("critical"), anyString(), eq(lostTelemetry), any());
    }

    @Test
    @DisplayName("evaluateFlightConformance - when telemetry stream is missing preserves last known coordinates and auto-resolves upon recovery")
    void evaluateFlightConformance_whenMissingTelemetryRecovers_preservesCoordsAndAutoResolvesConflicts() {
        testConformance.setLastTelemetryTime(ZonedDateTime.now().minusSeconds(30));

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.empty());
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONTINGENT);
        org.mockito.ArgumentCaptor<TelemetryBriefVm> telCaptor = org.mockito.ArgumentCaptor.forClass(TelemetryBriefVm.class);
        verify(flightEventPublisher).publishConformanceEmergencyBreach(
                eq(testFlight), eq("signal_lost"), eq("critical"), anyString(), telCaptor.capture(), any());
        assertThat(telCaptor.getValue().latitude()).isEqualTo(10.7769);
        assertThat(telCaptor.getValue().longitude()).isEqualTo(106.7009);

        TelemetryBriefVm recoveredTelemetry = new TelemetryBriefVm(
                10.7769, 106.7009, 100.0, 15.0, 45.0, 82.0, ZonedDateTime.now()
        );
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(recoveredTelemetry));

        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONFORMANT);
        verify(flightEventPublisher).publishConformanceResolved(eq(testFlight), anyString());
    }

    @Test
    @DisplayName("evaluateFlightConformance - when rapid descent detected marks CONTINGENT and reports emergency")
    void evaluateFlightConformance_whenRapidDescent_marksContingentAndReportsEmergency() {
        testConformance.setCurrentAltitude(120.0);
        testConformance.setLastTelemetryTime(ZonedDateTime.now().minusSeconds(2));

        TelemetryBriefVm fallingTelemetry = new TelemetryBriefVm(
                10.7769, 106.7009, 80.0, 15.0, 45.0, 85.0, ZonedDateTime.now()
        );

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(fallingTelemetry));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONTINGENT);
        verify(flightEventPublisher).publishConformanceEmergencyBreach(eq(testFlight), eq("motor_failure"), eq("critical"), anyString(), eq(fallingTelemetry), any());
    }

    @Test
    @DisplayName("evaluateFlightConformance - when battery is critical under 10% marks CONTINGENT and reports emergency")
    void evaluateFlightConformance_whenBatteryCritical_marksContingent() {
        TelemetryBriefVm criticalBatteryTelemetry = new TelemetryBriefVm(
                10.7769, 106.7009, 100.0, 15.0, 45.0, 8.0, ZonedDateTime.now()
        );

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(criticalBatteryTelemetry));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONTINGENT);
        verify(flightEventPublisher).publishConformanceEmergencyBreach(eq(testFlight), eq("battery_critical"), eq("critical"), anyString(), eq(criticalBatteryTelemetry), any());
    }

    @Test
    @DisplayName("evaluateFlightConformance - when battery is low under 20% marks NON_CONFORMING")
    void evaluateFlightConformance_whenBatteryLow_marksNonConforming() {
        testConformance.setStatus(ConformanceStatus.CONFORMANT);
        TelemetryBriefVm lowBatteryTelemetry = new TelemetryBriefVm(
                10.7769, 106.7009, 100.0, 15.0, 45.0, 18.0, ZonedDateTime.now()
        );

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(lowBatteryTelemetry));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.NON_CONFORMING);
        verify(flightEventPublisher).publishConformanceEmergencyBreach(eq(testFlight), eq("battery_low"), eq("warning"), anyString(), eq(lowBatteryTelemetry), any());
    }

    @Test
    @DisplayName("checkActiveFlightsConformance - when no active flights exists does nothing")
    void checkActiveFlightsConformance_whenNoActiveFlights_doesNothing() {
        when(flightRepository.findByStatusIn(List.of(FlightStatus.ACTIVE, FlightStatus.DIVERTED))).thenReturn(List.of());

        conformanceService.checkActiveFlightsConformance();

        verify(telemetryClientService, never()).getLatestFlightTelemetry(any());
    }

    @Test
    @DisplayName("checkActiveFlightsConformance - when active flights exist triggers evaluation for each")
    void checkActiveFlightsConformance_whenActiveFlightsExist_evaluatesEachFlight() {
        testFlight.setOperationalIntentState(OperationalIntentState.ACTIVATED);
        testConformance.setLastTelemetryTime(ZonedDateTime.now());
        when(flightRepository.findByStatusIn(List.of(FlightStatus.ACTIVE, FlightStatus.DIVERTED)))
                .thenReturn(List.of(testFlight));
        when(conformanceRepository.findByFlightIdIn(anyCollection())).thenReturn(List.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.empty());
        when(conformanceRepository.saveAll(anyCollection())).thenReturn(List.of(testConformance));

        conformanceService.checkActiveFlightsConformance();

        verify(telemetryClientService).getLatestFlightTelemetry(FLIGHT_ID);
        verify(conformanceRepository).saveAll(List.of(testConformance));
        verify(flightRepository, never()).findByIdForUpdate(anyString());
    }

    @Test
    @DisplayName("checkActiveFlightsConformance - uses batch active telemetry map without per-flight HTTP fallback when present")
    void checkActiveFlightsConformance_whenBatchActiveTelemetryPresent_skipsPerFlightCalls() {
        testFlight.setOperationalIntentState(OperationalIntentState.ACTIVATED);
        TelemetryBriefVm batchTelemetry = new TelemetryBriefVm(
                10.76615, 106.68035, 100.0, 15.0, 45.0, 85.0, ZonedDateTime.now());
        when(flightRepository.findByStatusIn(List.of(FlightStatus.ACTIVE, FlightStatus.DIVERTED)))
                .thenReturn(List.of(testFlight));
        when(telemetryClientService.getActiveTelemetryByFlight()).thenReturn(java.util.Map.of(FLIGHT_ID, batchTelemetry));
        when(conformanceRepository.findByFlightIdIn(anyCollection())).thenReturn(List.of(testConformance));
        when(conformanceRepository.saveAll(anyCollection())).thenReturn(List.of(testConformance));

        conformanceService.checkActiveFlightsConformance();

        verify(telemetryClientService).getActiveTelemetryByFlight();
        verify(telemetryClientService, never()).getLatestFlightTelemetry(FLIGHT_ID);
        verify(conformanceRepository).saveAll(List.of(testConformance));
        verify(flightRepository, never()).findByIdForUpdate(anyString());
    }

    @Test
    @DisplayName("evaluateFlightConformance - when drone is behind segment start computes distance to start waypoint accurately")
    void evaluateFlightConformance_whenBehindSegmentStart_computesDistanceToStartWaypoint() {
        TelemetryBriefVm behindStartTelemetry = new TelemetryBriefVm(
                10.7779, 106.7019, 100.0, 10.0, 225.0, 85.0, ZonedDateTime.now()
        );

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(behindStartTelemetry));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getCrossTrackErrorM()).isGreaterThan(100.0);
        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONTINGENT);
    }

    @Test
    @DisplayName("evaluateFlightConformance - when telemetry coordinates are null skips spatial calculation safely")
    void evaluateFlightConformance_whenTelemetryCoordinatesNull_doesNotThrowNullPointerException() {
        TelemetryBriefVm nullCoordTelemetry = new TelemetryBriefVm(
                null, null, null, 0.0, 0.0, 85.0, ZonedDateTime.now()
        );

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(nullCoordTelemetry));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        FlightConformanceVm result = conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(result).isNotNull();
        verify(conformanceRepository).save(testConformance);
    }

    @Test
    @DisplayName("evaluateFlightConformance - reports distinct emergency types even when flight is already CONTINGENT")
    void evaluateFlightConformance_consecutiveDistinctEmergencies_reportsBoth() {
        TelemetryBriefVm deviatedTelemetry = new TelemetryBriefVm(
                10.7790, 106.7040, 100.0, 15.0, 45.0, 80.0, ZonedDateTime.now()
        );

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(deviatedTelemetry));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);
        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONTINGENT);

        testConformance.setCurrentAltitude(100.0);
        testConformance.setLastTelemetryTime(ZonedDateTime.now().minusSeconds(2));
        TelemetryBriefVm fallingTelemetry = new TelemetryBriefVm(
                10.7790, 106.7040, 70.0, 10.0, 45.0, 75.0, ZonedDateTime.now()
        );
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(fallingTelemetry));

        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        verify(flightEventPublisher).publishConformanceEmergencyBreach(eq(testFlight), eq("geofence_breach"), eq("critical"),
                anyString(), eq(deviatedTelemetry), any());
        verify(flightEventPublisher).publishConformanceEmergencyBreach(eq(testFlight), eq("motor_failure"), eq("critical"),
                anyString(), eq(fallingTelemetry), any());
    }

    @Test
    @DisplayName("violationsToJson - supports both structured object maps and plain string violation entries")
    void violationsToJson_supportsStructuredObjectsAndStrings() {
        FlightConformanceMapper realMapper = org.mapstruct.factory.Mappers.getMapper(FlightConformanceMapper.class);
        List<Object> mixed = List.of(
                java.util.Map.of("type", "CORRIDOR_BREACH", "axis", "LATERAL", "deviationM", 22.5),
                "Vertical deviation 14.0m exceeds altitude buffer 10.0m"
        );
        String json = realMapper.violationsToJson(mixed);
        assertThat(json).contains("CORRIDOR_BREACH").contains("Vertical deviation 14.0m");
    }

    @Test
    @DisplayName("evaluateFlightConformance - honors commanded SET_ALTITUDE override until cleared by RESUME")
    void evaluateFlightConformance_whenCommandedAltitudeOverrideActive_marksConformantUntilCleared() {
        TelemetryBriefVm acasShiftedTelemetry = new TelemetryBriefVm(
                10.7769, 106.7009, 130.0, 15.0, 45.0, 85.0, ZonedDateTime.now()
        );

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(acasShiftedTelemetry));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.recordCommandedAltitudeOverride(FLIGHT_ID, 130.0);
        TelemetryBriefVm midClimbTelemetry = new TelemetryBriefVm(
                10.7769, 106.7009, 118.0, 15.0, 45.0, 85.0, ZonedDateTime.now()
        );
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(midClimbTelemetry));
        conformanceService.evaluateFlightConformance(FLIGHT_ID);
        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONFORMANT);
        assertThat(testConformance.getVerticalErrorM()).isEqualTo(0.0);

        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(acasShiftedTelemetry));
        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONFORMANT);
        assertThat(testConformance.getVerticalErrorM()).isEqualTo(0.0);
        verify(flightEventPublisher, never()).publishConformanceConflictBreach(any(), any(), any(), anyString(), any(), any());

        conformanceService.releaseCommandedAltitudeOverrideWithGrace(FLIGHT_ID, 25L);
        conformanceService.evaluateFlightConformance(FLIGHT_ID);
        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONFORMANT);

        conformanceService.clearCommandedAltitudeOverride(FLIGHT_ID);
        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.NON_CONFORMING);
        verify(flightEventPublisher).publishConformanceConflictBreach(
                eq(testFlight), eq(testConformance), eq(acasShiftedTelemetry), anyString(),
                eq("geofence_violation"), eq("VERTICAL_ALTITUDE_BREACH"));
    }

    @Test
    @DisplayName("evaluateFlightConformance - enforces minimum safe altitude floor even when SET_ALTITUDE override commands 10m")
    void evaluateFlightConformance_whenAltitudeDropsBelowMinSafeFloorDespiteOverride_escalatesToContingentAndEmergency() {
        testConformance.setLastTelemetryTime(ZonedDateTime.now().minusSeconds(60));
        TelemetryBriefVm lowAltTelemetry = new TelemetryBriefVm(
                10.7769, 106.7009, 10.0, 15.0, 45.0, 85.0, ZonedDateTime.now()
        );

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(lowAltTelemetry));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.recordCommandedAltitudeOverride(FLIGHT_ID, 10.0);
        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONTINGENT);
        verify(flightEventPublisher).publishConformanceConflictBreach(
                eq(testFlight), eq(testConformance), eq(lowAltTelemetry),
                org.mockito.ArgumentMatchers.contains("minimum safe altitude"),
                eq("geofence_violation"), eq("VERTICAL_ALTITUDE_BREACH"));
        verify(flightEventPublisher).publishConformanceEmergencyBreach(
                eq(testFlight), eq("geofence_breach"), eq("critical"),
                anyString(), eq(lowAltTelemetry), any());
    }

    @Test
    @DisplayName("evaluateFlightConformance - escalates pure vertical drift >35m to CONTINGENT and >50m to Emergency")
    void evaluateFlightConformance_whenPureVerticalDropExceedsContingentThresholdWithoutOverride_escalatesToContingent() {
        testConformance.setLastTelemetryTime(ZonedDateTime.now().minusSeconds(60));
        TelemetryBriefVm droppedTelemetry = new TelemetryBriefVm(
                10.7769, 106.7009, 60.0, 15.0, 45.0, 85.0, ZonedDateTime.now()
        );
        TelemetryBriefVm severeDropTelemetry = new TelemetryBriefVm(
                10.7769, 106.7009, 45.0, 15.0, 45.0, 85.0, ZonedDateTime.now().plusSeconds(60)
        );

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID))
                .thenReturn(Optional.of(droppedTelemetry))
                .thenReturn(Optional.of(severeDropTelemetry));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONTINGENT);
        verify(flightEventPublisher).publishConformanceConflictBreach(
                eq(testFlight), eq(testConformance), eq(droppedTelemetry), anyString(),
                eq("geofence_violation"), eq("VERTICAL_ALTITUDE_BREACH"));
        verify(flightEventPublisher, never()).publishConformanceEmergencyBreach(any(), anyString(), anyString(), anyString(), any(), any());

        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONTINGENT);
        verify(flightEventPublisher).publishConformanceEmergencyBreach(
                eq(testFlight), eq("geofence_breach"), eq("critical"),
                anyString(), eq(severeDropTelemetry), any());
    }

    @Test
    @DisplayName("evaluateFlightConformance - allows tactical SET_ALTITUDE within [25m, maxAltitudeM] and blocks above maxAltitudeM")
    void evaluateFlightConformance_whenTacticalAltitudeWithinSafeBoundsVsExceedsMaxAltitude_enforcesCeiling() {
        testFlight.setMaxAltitudeM(110.0);
        testConformance.setLastTelemetryTime(ZonedDateTime.now().minusSeconds(60));
        TelemetryBriefVm safeTacticalTelemetry = new TelemetryBriefVm(
                10.7769, 106.7009, 50.0, 15.0, 45.0, 85.0, ZonedDateTime.now()
        );
        TelemetryBriefVm ceilingBreachTelemetry = new TelemetryBriefVm(
                10.7769, 106.7009, 130.0, 15.0, 45.0, 85.0, ZonedDateTime.now().plusSeconds(10)
        );

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID))
                .thenReturn(Optional.of(safeTacticalTelemetry))
                .thenReturn(Optional.of(ceilingBreachTelemetry));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.recordCommandedAltitudeOverride(FLIGHT_ID, 50.0);
        conformanceService.evaluateFlightConformance(FLIGHT_ID);
        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONFORMANT);
        verify(flightEventPublisher, never()).publishConformanceConflictBreach(any(), any(), any(), anyString(), any(), any());

        conformanceService.recordCommandedAltitudeOverride(FLIGHT_ID, 130.0);
        conformanceService.evaluateFlightConformance(FLIGHT_ID);
        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONTINGENT);
        verify(flightEventPublisher).publishConformanceConflictBreach(
                eq(testFlight), eq(testConformance), eq(ceilingBreachTelemetry), anyString(),
                eq("geofence_violation"), eq("VERTICAL_ALTITUDE_BREACH"));
        verify(flightEventPublisher, never()).publishConformanceEmergencyBreach(any(), anyString(), anyString(), anyString(), any(), any());
    }

    @Test
    @DisplayName("evaluateFlightConformance - reports new corridor conflict even when flight is already NON_CONFORMING due to low battery")
    void evaluateFlightConformance_whenAlreadyNonConformingFromLowBatteryAndDeviates_stillReportsNewConflict() {
        TelemetryBriefVm lowBatteryOnRoute = new TelemetryBriefVm(
                10.7769, 106.7009, 100.0, 15.0, 45.0, 18.0, ZonedDateTime.now()
        );
        TelemetryBriefVm lowBatteryDeviated = new TelemetryBriefVm(
                10.7790, 106.7040, 100.0, 15.0, 45.0, 18.0, ZonedDateTime.now().plusSeconds(10)
        );

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID))
                .thenReturn(Optional.of(lowBatteryOnRoute))
                .thenReturn(Optional.of(lowBatteryDeviated));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);
        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.NON_CONFORMING);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);
        verify(flightEventPublisher).publishConformanceConflictBreach(
                eq(testFlight), eq(testConformance), eq(lowBatteryDeviated), anyString(),
                eq("geofence_violation"), anyString());
    }

    @Test
    @DisplayName("evaluateFlightConformance - evaluates MAVLink altitudeAgl against AGL plannedRoute rather than MSL altitude")
    void evaluateFlightConformance_whenMavlinkHasMslAndAgl_usesAltitudeAgl() {
        testFlight.setCruisingAltitudeM(60.0);
        testFlight.setPlannedRoute(GeoJsonLineString.of(List.of(
                List.of(106.7009, 10.7769, 60.0),
                List.of(106.7350, 10.7850, 60.0)
        )));
        TelemetryBriefVm mavlinkCruise = new TelemetryBriefVm(
                10.7769, 106.7009, 72.5, 15.0, 76.0, 95.0, ZonedDateTime.now(),
                "AUTO_MISSION", 0.0, 60.0
        );

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(mavlinkCruise));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONFORMANT);
        assertThat(testConformance.getVerticalErrorM()).isEqualTo(0.0);
        verify(flightEventPublisher, never()).publishConformanceConflictBreach(any(), any(), any(), anyString(), any(), any());
        verify(flightEventPublisher, never()).publishConformanceEmergencyBreach(any(), anyString(), anyString(), anyString(), any(), any());
    }

    @Test
    @DisplayName("evaluateFlightConformance - allows PX4 AUTO_MISSION climb below 25m on planned terminal ramp without floor breach")
    void evaluateFlightConformance_whenAutoMissionOnPlannedDepartureRampBelow25m_staysConformant() {
        testFlight.setCruisingAltitudeM(60.0);
        testFlight.setPlannedRoute(GeoJsonLineString.of(List.of(
                List.of(106.7009, 10.7769, 0.0),
                List.of(106.7009, 10.7769, 20.0),
                List.of(106.7021, 10.7772, 60.0),
                List.of(106.7350, 10.7850, 0.0)
        )));
        TelemetryBriefVm rampClimb = new TelemetryBriefVm(
                10.7769, 106.7009, 27.5, 1.0, 88.0, 99.0, ZonedDateTime.now(),
                "AUTO_MISSION", 2.0, 15.0
        );

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(rampClimb));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONFORMANT);
        verify(flightEventPublisher, never()).publishConformanceConflictBreach(any(), any(), any(), anyString(), any(), any());
        verify(flightEventPublisher, never()).publishConformanceEmergencyBreach(any(), anyString(), anyString(), anyString(), any(), any());
    }

    @Test
    @DisplayName("evaluateFlightConformance - triggers CONTINGENT floor breach when dropping to 10m AGL mid-cruise")
    void evaluateFlightConformance_whenMidCruiseDropsBelowSafeAltitudeAgl_reportsGeofenceBreach() {
        testFlight.setCruisingAltitudeM(60.0);
        testFlight.setPlannedRoute(GeoJsonLineString.of(List.of(
                List.of(106.7009, 10.7769, 60.0),
                List.of(106.7350, 10.7850, 60.0)
        )));
        TelemetryBriefVm midCruiseDrop = new TelemetryBriefVm(
                10.78095, 106.71795, 22.5, 15.0, 76.0, 90.0, ZonedDateTime.now(),
                "AUTO_MISSION", 0.0, 10.0
        );

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(midCruiseDrop));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONTINGENT);
        verify(flightEventPublisher).publishConformanceEmergencyBreach(
                eq(testFlight), eq("geofence_breach"), eq("critical"),
                anyString(), eq(midCruiseDrop), any());
    }

    @Test
    @DisplayName("evaluateFlightConformance - allows vertical climb and early cruise level-off within departure climb envelope")
    void evaluateFlightConformance_whenPx4ClimbsVerticallyInsideDepartureEnvelope_staysConformant() {
        testFlight.setCruisingAltitudeM(60.0);
        testFlight.setPlannedRoute(GeoJsonLineString.of(List.of(
                List.of(106.7009, 10.7769, 0.0),
                List.of(106.7009, 10.7769, 20.0),
                List.of(106.7021, 10.7772, 60.0),
                List.of(106.7338, 10.7847, 60.0),
                List.of(106.7350, 10.7850, 0.0)
        )));
        TelemetryBriefVm verticalClimb = new TelemetryBriefVm(
                10.7769, 106.7009, 57.5, 0.1, 76.0, 99.0, ZonedDateTime.now(),
                "AUTO_MISSION", 3.5, 45.0
        );
        TelemetryBriefVm earlyCruiseOnRamp = new TelemetryBriefVm(
                10.77705, 106.7015, 72.5, 14.5, 76.0, 99.0, ZonedDateTime.now().plusSeconds(10),
                "AUTO_MISSION", 0.0, 60.0
        );

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID))
                .thenReturn(Optional.of(verticalClimb))
                .thenReturn(Optional.of(earlyCruiseOnRamp));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);
        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONFORMANT);
        assertThat(testConformance.getVerticalErrorM()).isEqualTo(0.0);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);
        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONFORMANT);
        assertThat(testConformance.getVerticalErrorM()).isEqualTo(0.0);
        verify(flightEventPublisher, never()).publishConformanceConflictBreach(any(), any(), any(), anyString(), any(), any());
        verify(flightEventPublisher, never()).publishConformanceEmergencyBreach(any(), anyString(), anyString(), anyString(), any(), any());
    }

    @Test
    @DisplayName("evaluateFlightConformance - still flags below-floor drop during climb and vertical breach past TOC")
    void evaluateFlightConformance_whenDroppingBelowSlantFloorOrPastTocCruise_reportsBreach() {
        testFlight.setCruisingAltitudeM(60.0);
        testFlight.setPlannedRoute(GeoJsonLineString.of(List.of(
                List.of(106.7009, 10.7769, 0.0),
                List.of(106.7009, 10.7769, 20.0),
                List.of(106.7021, 10.7772, 60.0),
                List.of(106.7338, 10.7847, 60.0),
                List.of(106.7350, 10.7850, 0.0)
        )));
        TelemetryBriefVm dropBelowClimbFloor = new TelemetryBriefVm(
                10.77705, 106.7015, 22.5, 8.0, 76.0, 99.0, ZonedDateTime.now(),
                "AUTO_MISSION", -2.0, 10.0
        );
        TelemetryBriefVm dropPastTocCruise = new TelemetryBriefVm(
                10.77721, 106.70215, 42.5, 15.0, 76.0, 99.0, ZonedDateTime.now().plusSeconds(10),
                "AUTO_MISSION", 0.0, 30.0
        );

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID))
                .thenReturn(Optional.of(dropBelowClimbFloor))
                .thenReturn(Optional.of(dropPastTocCruise));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);
        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONTINGENT);
        verify(flightEventPublisher).publishConformanceEmergencyBreach(
                eq(testFlight), eq("geofence_breach"), eq("critical"),
                anyString(), eq(dropBelowClimbFloor), any());

        conformanceService.evaluateFlightConformance(FLIGHT_ID);
        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.NON_CONFORMING);
        verify(flightEventPublisher).publishConformanceConflictBreach(
                eq(testFlight), eq(testConformance), eq(dropPastTocCruise), anyString(),
                eq("geofence_violation"), eq("VERTICAL_ALTITUDE_BREACH"));
    }

    @Test
    @DisplayName("evaluateFlightConformance - uses contingency corridor when DIVERTED without false breach and restores plannedRoute after clear")
    void evaluateFlightConformance_whenDivertedWithContingencyCorridor_evaluatesAgainstContingencyUntilCleared() {
        testFlight.setStatus(com.utm.flightops.flight.domain.model.FlightStatus.DIVERTED);
        testFlight.setCruisingAltitudeM(120.0);
        testFlight.setPlannedRoute(GeoJsonLineString.of(List.of(
                List.of(106.7350, 10.7850, 120.0),
                List.of(106.6588, 10.8185, 120.0)
        )));

        TelemetryBriefVm rthTelemetry = new TelemetryBriefVm(
                10.7750, 106.7385, 132.5, 15.0, 170.0, 95.0, ZonedDateTime.now(),
                "AUTO_MISSION", 0.0, 120.0
        );

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(rthTelemetry));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.recordContingencyCorridor(FLIGHT_ID, List.of(
                List.of(106.7420, 10.7650, 120.0),
                List.of(106.7350, 10.7850, 120.0),
                List.of(106.7350, 10.7850, 20.0),
                List.of(106.7350, 10.7850, 0.0)
        ));

        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONFORMANT);
        verify(flightEventPublisher, never()).publishConformanceConflictBreach(any(), any(), any(), anyString(), any(), any());

        conformanceService.clearContingencyCorridor(FLIGHT_ID);
        testFlight.setStatus(com.utm.flightops.flight.domain.model.FlightStatus.ACTIVE);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONTINGENT);
        verify(flightEventPublisher).publishConformanceConflictBreach(
                eq(testFlight), eq(testConformance), eq(rthTelemetry), anyString(),
                eq("geofence_violation"), eq("LATERAL_CORRIDOR_BREACH"));
    }

    @Test
    @DisplayName("evaluateFlightConformance - syncs and evaluates against per-flight custom deviation thresholds")
    void evaluateFlightConformance_whenCustomDeviationThresholdsConfigured_usesPerFlightThresholds() {
        testFlight.setCorridorRadiusM(25.0);
        testFlight.setAltitudeBufferM(15.0);

        TelemetryBriefVm telemetry = new TelemetryBriefVm(
                10.7769, 106.7009, 112.0, 15.0, 45.0, 85.0, ZonedDateTime.now()
        );

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(telemetry));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getCorridorRadiusM()).isEqualTo(25.0);
        assertThat(testConformance.getAltitudeBufferM()).isEqualTo(15.0);
        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONFORMANT);
    }

    @Test
    @DisplayName("evaluateFlightConformance - marks CONTINGENT and reports rid_emergency when operationalStatus is EMERGENCY")
    void evaluateFlightConformance_whenOperationalStatusEmergency_marksContingentAndReportsEmergency() {
        TelemetryBriefVm emergencyTelemetry = new TelemetryBriefVm(
                10.7769, 106.7009, 100.0, 15.0, 45.0, 85.0, ZonedDateTime.now(),
                "AUTONOMOUS", 0.0, 100.0, "mavlink", "EMERGENCY",
                "HA3m", "VA10m", "SA1mps", "ground_level", 0.1
        );

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(emergencyTelemetry));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONTINGENT);
        assertThat(testConformance.getOperationalStatus()).isEqualTo("EMERGENCY");
        assertThat(testConformance.getExcursionCount()).isEqualTo(1);
        verify(flightEventPublisher).publishConformanceEmergencyBreach(
                eq(testFlight), eq("rid_emergency"), eq("critical"), anyString(), eq(emergencyTelemetry), any());
    }

    @Test
    @DisplayName("evaluateFlightConformance - marks NON_CONFORMING when RemoteIDSystemFailure reported")
    void evaluateFlightConformance_whenRemoteIdSystemFailure_marksNonConforming() {
        TelemetryBriefVm ridFailureTelemetry = new TelemetryBriefVm(
                10.7769, 106.7009, 100.0, 15.0, 45.0, 85.0, ZonedDateTime.now(),
                "AUTONOMOUS", 0.0, 100.0, "mavlink", "RemoteIDSystemFailure",
                "HA3m", "VA10m", "SA1mps", "ground_level", 0.1
        );

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(ridFailureTelemetry));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.NON_CONFORMING);
        assertThat(testConformance.getOperationalStatus()).isEqualTo("REMOTE_ID_SYSTEM_FAILURE");
        assertThat(testConformance.getViolations()).anySatisfy(v -> assertThat(v.toString()).contains("Remote ID"));
        verify(flightEventPublisher, never()).publishConformanceConflictBreach(any(), any(), any(), anyString(), any(), any());
    }

    @Test
    @DisplayName("evaluateFlightConformance - marks NON_CONFORMING when external telemetry drift exceeds 5 seconds")
    void evaluateFlightConformance_whenExternalTimeSyncDriftExceedsFiveSeconds_marksNonConforming() {
        TelemetryBriefVm driftedTelemetry = new TelemetryBriefVm(
                10.7769, 106.7009, 100.0, 15.0, 45.0, 85.0, ZonedDateTime.now().plusSeconds(8),
                "AUTONOMOUS", 0.0, 100.0, "mavlink", "AIRBORNE",
                "HA3m", "VA10m", "SA1mps", "ground_level", 0.1
        );

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(driftedTelemetry));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.NON_CONFORMING);
        assertThat(testConformance.getLastTimeSyncDriftS()).isGreaterThan(5.0);
        assertThat(testConformance.getViolations()).anySatisfy(v -> assertThat(v.toString()).contains("time-sync drift"));
    }

    @Test
    @DisplayName("evaluateFlightConformance - marks NON_CONFORMING when airborne beyond scheduledArrival")
    void evaluateFlightConformance_whenAirbornePastScheduledArrival_marksNonConforming() {
        testFlight.setScheduledArrival(ZonedDateTime.now().minusMinutes(5));
        TelemetryBriefVm overrunTelemetry = new TelemetryBriefVm(
                10.7769, 106.7009, 100.0, 15.0, 45.0, 85.0, ZonedDateTime.now(),
                "AUTONOMOUS", 0.0, 100.0, "mavlink", "AIRBORNE",
                "HA3m", "VA10m", "SA1mps", "ground_level", 0.1
        );

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(overrunTelemetry));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.NON_CONFORMING);
        assertThat(testConformance.getViolations()).anySatisfy(v -> assertThat(v.toString()).contains("scheduled arrival"));
    }

    @Test
    @DisplayName("evaluateFlightConformance - logs duration violation when continuous excursion exceeds 10 seconds without double incrementing excursionCount")
    void evaluateFlightConformance_whenContinuousExcursionExceedsTenSeconds_logsViolationWithoutDoubleCounting() {
        testConformance.setCurrentExcursionStartedAt(ZonedDateTime.now().minusSeconds(13));
        testConformance.setExcursionCount(1);
        testConformance.setNonConformingSince(ZonedDateTime.now().minusSeconds(13));

        TelemetryBriefVm offAltTelemetry = new TelemetryBriefVm(
                10.7769, 106.7009, 115.0, 15.0, 45.0, 85.0, ZonedDateTime.now()
        );

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(offAltTelemetry));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.NON_CONFORMING);
        assertThat(testConformance.getExcursionCount()).isEqualTo(1);
        assertThat(testConformance.getViolations()).anySatisfy(v -> assertThat(v.toString()).contains("Excursion duration"));
    }

    @Test
    @DisplayName("evaluateFlightConformance - marks NON_CONFORMING when excursion count exceeds 18 per hour budget")
    void evaluateFlightConformance_whenExcursionBudgetExceeded_marksNonConforming() {
        testConformance.setExcursionCount(19);
        TelemetryBriefVm nominalTelemetry = new TelemetryBriefVm(
                10.7769, 106.7009, 100.0, 15.0, 45.0, 85.0, ZonedDateTime.now()
        );

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(nominalTelemetry));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.NON_CONFORMING);
        assertThat(testConformance.getViolations()).anySatisfy(v -> assertThat(v.toString()).contains("Excursion rate"));
    }

    @Test
    @DisplayName("evaluateFlightConformance - marks NON_CONFORMING when conformance rate drops below 95% after minimum window")
    void evaluateFlightConformance_whenConformanceRateBelow95Percent_marksNonConforming() {
        testConformance.setTotalEvaluatedSeconds(90L);
        testConformance.setTotalNonConformingSeconds(10L);
        testConformance.setLastEvaluatedAt(ZonedDateTime.now().minusSeconds(10));

        TelemetryBriefVm nominalTelemetry = new TelemetryBriefVm(
                10.7769, 106.7009, 100.0, 15.0, 45.0, 85.0, ZonedDateTime.now()
        );

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(nominalTelemetry));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getTotalEvaluatedSeconds()).isGreaterThanOrEqualTo(99L);
        assertThat(testConformance.getConformanceRatePct()).isLessThan(95.0);
        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.NON_CONFORMING);
        assertThat(testConformance.getViolations()).anySatisfy(v -> assertThat(v.toString()).contains("Conformance rate"));
    }

    @Test
    @DisplayName("evaluateFlightConformance - escalates unrecovered NON_CONFORMING beyond 60s to CONTINGENT and resets timestamps on recovery")
    void evaluateFlightConformance_whenUnrecoveredNonConformingExceedsSixtySeconds_escalatesAndResetsOnRecovery() {
        testConformance.setStatus(ConformanceStatus.NON_CONFORMING);
        testConformance.setNonConformingSince(ZonedDateTime.now().minusSeconds(65));
        testConformance.setCurrentExcursionStartedAt(ZonedDateTime.now().minusSeconds(65));
        testConformance.setExcursionCount(1);

        TelemetryBriefVm offAltTelemetry = new TelemetryBriefVm(
                10.7769, 106.7009, 115.0, 15.0, 45.0, 85.0, ZonedDateTime.now()
        );

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(offAltTelemetry));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONTINGENT);
        verify(flightEventPublisher).publishConformanceEmergencyBreach(
                eq(testFlight), eq("conformance_timeout"), eq("critical"), anyString(), eq(offAltTelemetry), any());

        TelemetryBriefVm recoveredTelemetry = new TelemetryBriefVm(
                10.7769, 106.7009, 100.0, 15.0, 45.0, 85.0, ZonedDateTime.now()
        );
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(recoveredTelemetry));

        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONFORMANT);
        assertThat(testConformance.getNonConformingSince()).isNull();
        assertThat(testConformance.getCurrentExcursionStartedAt()).isNull();
        verify(flightEventPublisher).publishConformanceResolved(eq(testFlight), anyString());
    }

    @Test
    @DisplayName("evaluateFlightConformance - loads DB contingencyRoute fallback when diverted and ignores low battery")
    void evaluateFlightConformance_divertedDbContingencyRoute_remainsConformantUnderLowBattery() {
        testFlight.setStatus(FlightStatus.DIVERTED);
        testFlight.setOperationalIntentState(com.utm.flightops.flight.domain.model.OperationalIntentState.CONTINGENT);
        testFlight.setScheduledArrival(ZonedDateTime.now().minusMinutes(5));
        testFlight.setContingencyRoute(GeoJsonLineString.of(List.of(
                List.of(106.8000, 10.8500, 100.0),
                List.of(106.8200, 10.8500, 100.0))));

        TelemetryBriefVm divertTel = new TelemetryBriefVm(
                10.8500, 106.8100, 100.0, 15.0, 90.0, 12.0, ZonedDateTime.now()
        );
        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(divertTel));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONFORMANT);
        assertThat(testFlight.getOperationalIntentState())
                .isEqualTo(com.utm.flightops.flight.domain.model.OperationalIntentState.CONTINGENT);
        verify(flightRepository, never()).save(testFlight);
    }

    @Test
    @DisplayName("evaluateFlightConformance - diverted flight with low battery over repeated ticks never oscillates into battery_low")
    void evaluateFlightConformance_divertedLowBatteryRepeatedTicks_zeroOscillation() {
        testFlight.setStatus(FlightStatus.DIVERTED);
        testFlight.setOperationalIntentState(com.utm.flightops.flight.domain.model.OperationalIntentState.CONTINGENT);
        testFlight.setContingencyRoute(GeoJsonLineString.of(List.of(
                List.of(106.8000, 10.8500, 100.0),
                List.of(106.8200, 10.8500, 100.0))));

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        for (int tick = 0; tick < 3; tick++) {
            double lon = 106.8040 + tick * 0.0050;
            TelemetryBriefVm lowBatTel = new TelemetryBriefVm(
                    10.8500, lon, 100.0, 14.0, 90.0, 15.0 - tick, ZonedDateTime.now());
            when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(lowBatTel));

            conformanceService.evaluateFlightConformance(FLIGHT_ID);

            assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONFORMANT);
        }

        verify(flightEventPublisher, never()).publishConformanceEmergencyBreach(any(), eq("battery_low"), any(), any(), any(), any());
        verify(flightEventPublisher, never()).publishConformanceConflictBreach(any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("evaluateFlightConformance - ENU route cursor advances along multi-segment route and detects mid-route slanted altitude error")
    void evaluateFlightConformance_multiSegmentEnuCursorAndSlantedAltitude_advancesAndDetectsVerticalError() {
        testFlight.setPlannedRoute(GeoJsonLineString.of(List.of(
                List.of(106.7000, 10.7000, 100.0),
                List.of(106.7000, 10.7100, 100.0),
                List.of(106.7000, 10.7200, 200.0),
                List.of(106.7000, 10.7300, 200.0))));

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        TelemetryBriefVm seg0Tel = new TelemetryBriefVm(10.7050, 106.7000, 100.0, 15.0, 0.0, 90.0, ZonedDateTime.now());
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(seg0Tel));
        conformanceService.evaluateFlightConformance(FLIGHT_ID);
        assertThat(conformanceService.getLastMatchedSegmentIndex(FLIGHT_ID)).isEqualTo(0);
        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONFORMANT);

        TelemetryBriefVm seg1BadAltTel = new TelemetryBriefVm(10.7150, 106.7000, 100.0, 15.0, 0.0, 88.0, ZonedDateTime.now());
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(seg1BadAltTel));
        conformanceService.evaluateFlightConformance(FLIGHT_ID);
        assertThat(conformanceService.getLastMatchedSegmentIndex(FLIGHT_ID)).isEqualTo(1);
        assertThat(testConformance.getVerticalErrorM()).isGreaterThan(35.0);
        assertThat(testConformance.getStatus()).isIn(ConformanceStatus.NON_CONFORMING, ConformanceStatus.CONTINGENT);

        TelemetryBriefVm seg2Tel = new TelemetryBriefVm(10.7250, 106.7000, 200.0, 15.0, 0.0, 86.0, ZonedDateTime.now());
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(seg2Tel));
        conformanceService.evaluateFlightConformance(FLIGHT_ID);
        assertThat(conformanceService.getLastMatchedSegmentIndex(FLIGHT_ID)).isEqualTo(2);
        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONFORMANT);
    }

    @Test
    @DisplayName("evaluateFlightConformance - scales escalation thresholds proportionally to custom per-flight corridorRadiusM")
    void evaluateFlightConformance_customCorridorRadius50m_scalesEscalationProportionally() {
        testFlight.setCorridorRadiusM(50.0);
        testFlight.setPlannedRoute(GeoJsonLineString.of(List.of(
                List.of(106.7000, 10.7000, 100.0),
                List.of(106.7000, 10.7200, 100.0))));

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        TelemetryBriefVm withinCustomCorridor = new TelemetryBriefVm(
                10.7100, 106.70036, 100.0, 15.0, 0.0, 85.0, ZonedDateTime.now());
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(withinCustomCorridor));
        conformanceService.evaluateFlightConformance(FLIGHT_ID);
        assertThat(testConformance.getCrossTrackErrorM()).isBetween(30.0, 49.0);
        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONFORMANT);

        TelemetryBriefVm beyondProportionalContingent = new TelemetryBriefVm(
                10.7100, 106.70105, 100.0, 15.0, 0.0, 84.0, ZonedDateTime.now());
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(beyondProportionalContingent));
        conformanceService.evaluateFlightConformance(FLIGHT_ID);
        assertThat(testConformance.getCrossTrackErrorM()).isGreaterThan(100.0);
        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONTINGENT);
    }

    @Test
    @DisplayName("evaluateFlightConformance - does not deadlock an on-corridor drone into CONTINGENT when early-flight conformance ratio is below 95 percent")
    void evaluateFlightConformance_onCorridorLowCumulativeRatioPast60s_doesNotDeadlockIntoContingent() {
        testConformance.setStatus(ConformanceStatus.NON_CONFORMING);
        testConformance.setNonConformingSince(ZonedDateTime.now().minusSeconds(65));
        testConformance.setTotalEvaluatedSeconds(95L);
        testConformance.setTotalNonConformingSeconds(10L);
        testConformance.setLastEvaluatedAt(ZonedDateTime.now().minusSeconds(5));

        TelemetryBriefVm onCorridorTel = new TelemetryBriefVm(
                10.7769, 106.7009, 100.0, 15.0, 45.0, 85.0, ZonedDateTime.now());

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(onCorridorTel));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.NON_CONFORMING);
        verify(flightEventPublisher, never()).publishConformanceEmergencyBreach(
                any(), eq("conformance_timeout"), any(), any(), any(), any());
    }

    @Test
    @DisplayName("evaluateFlightConformance - diverted RTH braking overshoot along plannedRoute stays CONFORMANT during transition grace")
    void evaluateFlightConformance_divertedRthBrakingOvershootDuringGrace_staysConformantWithoutFalseBreach() {
        List<List<Double>> plannedCoords = List.of(
                List.of(106.7009, 10.7769, 120.0),
                List.of(106.6660, 10.7900, 120.0));
        List<List<Double>> contingencyCoords = List.of(
                List.of(106.6900, 10.7810, 120.0),
                List.of(106.7009, 10.7769, 120.0),
                List.of(106.7009, 10.7769, 0.0));
        testFlight.setStatus(FlightStatus.DIVERTED);
        testFlight.setOperationalIntentState(com.utm.flightops.flight.domain.model.OperationalIntentState.CONTINGENT);
        testFlight.setCruisingAltitudeM(120.0);
        testFlight.setPlannedRoute(GeoJsonLineString.of(plannedCoords));
        testFlight.setContingencyRoute(GeoJsonLineString.of(contingencyCoords));
        conformanceService.recordContingencyCorridor(FLIGHT_ID, contingencyCoords);

        TelemetryBriefVm brakingOvershootTel = new TelemetryBriefVm(
                10.78117, 106.68955, 133.0, 12.0, 290.0, 95.0, ZonedDateTime.now(),
                "AUTO_RTL", 0.0, 120.0, "mavlink", "airborne", null, null, null, "ground_level", 0.1);

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(brakingOvershootTel));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONFORMANT);
        assertThat(testConformance.getCrossTrackErrorM()).isLessThan(15.0);
        verify(flightEventPublisher, never()).publishConformanceConflictBreach(any(), any(), any(), any(), any(), any());
        verify(flightEventPublisher, never()).publishConformanceEmergencyBreach(any(), eq("geofence_breach"), any(), any(), any(), any());
    }

    @Test
    @DisplayName("evaluateFlightConformance - diverted flight off corridor after transition grace expires triggers geofence_breach")
    void evaluateFlightConformance_divertedOffCorridorAfterGraceExpires_triggersGeofenceBreach() {
        List<List<Double>> contingencyCoords = List.of(
                List.of(106.6900, 10.7810, 120.0),
                List.of(106.7009, 10.7769, 120.0));
        testFlight.setStatus(FlightStatus.DIVERTED);
        testFlight.setOperationalIntentState(com.utm.flightops.flight.domain.model.OperationalIntentState.CONTINGENT);
        testFlight.setCruisingAltitudeM(120.0);
        testFlight.setContingencyRoute(GeoJsonLineString.of(contingencyCoords));
        conformanceService = FlightServiceTestAssembler.conformanceBuilder(
                        flightRepository, conformanceRepository, telemetryClientService, conformanceMapper)
                .eventPublisher(flightEventPublisher)
                .contingencyTransitionGraceSec(0L)
                .build();
        conformanceService.recordContingencyCorridor(FLIGHT_ID, contingencyCoords);

        TelemetryBriefVm flyawayTel = new TelemetryBriefVm(
                10.7825, 106.6950, 133.0, 15.0, 45.0, 92.0, ZonedDateTime.now(),
                "AUTO_RTL", 0.0, 120.0, "mavlink", "airborne", null, null, null, "ground_level", 0.1);

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(flyawayTel));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONTINGENT);
        verify(flightEventPublisher).publishConformanceEmergencyBreach(
                eq(testFlight), eq("geofence_breach"), eq("critical"), anyString(), any(), any());
    }

    @Test
    @DisplayName("evaluateFlightConformance - external MAVLink RTH touchdown at departure hub auto-completes flight without floor breach")
    void evaluateFlightConformance_externalMavlinkRthTouchdownAtDepartureHub_autoCompletesFlight() {
        FlightService mockFlightService = org.mockito.Mockito.mock(FlightService.class);
        com.utm.flightops.flight.infrastructure.client.HubClientService mockHubClient =
                org.mockito.Mockito.mock(com.utm.flightops.flight.infrastructure.client.HubClientService.class);
        conformanceService = FlightServiceTestAssembler.conformanceBuilder(
                        flightRepository, conformanceRepository, telemetryClientService, conformanceMapper)
                .eventPublisher(flightEventPublisher)
                .flightService(mockFlightService)
                .hubClient(mockHubClient)
                .touchdownConfirmSec(0L)
                .build();

        testFlight.setStatus(FlightStatus.DIVERTED);
        testFlight.setOperationalIntentState(com.utm.flightops.flight.domain.model.OperationalIntentState.CONTINGENT);
        testFlight.setDepartureHubId("hub-dep");
        testFlight.setArrivalHubId("hub-arr");
        testFlight.setCruisingAltitudeM(120.0);
        testFlight.setPlannedRoute(GeoJsonLineString.of(List.of(
                List.of(106.7009, 10.7769, 0.0),
                List.of(106.6598, 10.7554, 0.0))));
        testFlight.setContingencyRoute(GeoJsonLineString.of(List.of(
                List.of(106.6900, 10.7810, 120.0),
                List.of(106.7009, 10.7769, 0.0))));

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);
        when(mockHubClient.getHubById("hub-dep")).thenReturn(Optional.of(new com.utm.flightops.flight.api.viewmodel.client.HubBriefVm(
                "hub-dep", "HUB-SGN-D1", "Hub D1",
                new com.utm.flightops.flight.api.viewmodel.flight.LocationVm(10.7769, 106.7009), 12.0)));
        when(mockHubClient.getHubById("hub-arr")).thenReturn(Optional.of(new com.utm.flightops.flight.api.viewmodel.client.HubBriefVm(
                "hub-arr", "HUB-SGN-TSN", "Hub TSN",
                new com.utm.flightops.flight.api.viewmodel.flight.LocationVm(10.7554, 106.6598), 10.0)));

        TelemetryBriefVm airborneTel = new TelemetryBriefVm(
                10.7810, 106.6900, 132.0, 14.0, 140.0, 96.0, ZonedDateTime.now(),
                "AUTO_RTL", 0.0, 120.0, "mavlink", "airborne", null, null, null, "ground_level", 0.1);
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(airborneTel));
        conformanceService.evaluateFlightConformance(FLIGHT_ID);
        verify(mockFlightService, never()).completeFlight(any(), any());

        TelemetryBriefVm landedTel = new TelemetryBriefVm(
                10.7769, 106.7009, 12.0, 0.0, 166.0, 95.0, ZonedDateTime.now(),
                "AUTO_MISSION", 0.0, -0.03, "mavlink", "ground", null, null, null, "ground_level", 0.1);
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(landedTel));
        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        assertThat(testConformance.getStatus()).isEqualTo(ConformanceStatus.CONFORMANT);
        verify(mockFlightService).completeFlight(FLIGHT_ID, "hub-dep");
        verify(mockFlightService, never()).abortFlight(any(), any());
    }

    @Test
    @DisplayName("evaluateFlightConformance - external MAVLink drone waiting on departure pad before liftoff does not prematurely complete")
    void evaluateFlightConformance_externalMavlinkPreLiftoffOnPad_doesNotPrematurelyComplete() {
        FlightService mockFlightService = org.mockito.Mockito.mock(FlightService.class);
        conformanceService = FlightServiceTestAssembler.conformanceBuilder(
                        flightRepository, conformanceRepository, telemetryClientService, conformanceMapper)
                .eventPublisher(flightEventPublisher)
                .flightService(mockFlightService)
                .touchdownConfirmSec(0L)
                .build();

        testFlight.setStatus(FlightStatus.ACTIVE);
        testFlight.setDepartureHubId("hub-dep");
        testFlight.setArrivalHubId("hub-arr");
        testFlight.setActualDeparture(ZonedDateTime.now().minusSeconds(30));
        testFlight.setPlannedRoute(GeoJsonLineString.of(List.of(
                List.of(106.7009, 10.7769, 0.0),
                List.of(106.6598, 10.7554, 0.0))));

        TelemetryBriefVm preLiftoffTel = new TelemetryBriefVm(
                10.7769, 106.7009, 12.0, 0.0, 0.0, 100.0, ZonedDateTime.now(),
                "STANDBY", 0.0, 0.0, "mavlink", "ground", null, null, null, "ground_level", 0.1);

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(preLiftoffTel));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);

        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        verify(mockFlightService, never()).completeFlight(any(), any());
        verify(mockFlightService, never()).abortFlight(any(), any());
    }

    @Test
    @DisplayName("evaluateFlightConformance - external MAVLink off-hub touchdown transitions flight to EMERGENCY_LANDING")
    void evaluateFlightConformance_externalMavlinkOffHubTouchdown_transitionsToEmergencyLanding() {
        FlightService mockFlightService = org.mockito.Mockito.mock(FlightService.class);
        com.utm.flightops.flight.infrastructure.client.HubClientService mockHubClient =
                org.mockito.Mockito.mock(com.utm.flightops.flight.infrastructure.client.HubClientService.class);
        conformanceService = FlightServiceTestAssembler.conformanceBuilder(
                        flightRepository, conformanceRepository, telemetryClientService, conformanceMapper)
                .eventPublisher(flightEventPublisher)
                .flightService(mockFlightService)
                .hubClient(mockHubClient)
                .touchdownConfirmSec(0L)
                .build();

        testFlight.setStatus(FlightStatus.ACTIVE);
        testFlight.setDepartureHubId("hub-dep");
        testFlight.setArrivalHubId("hub-arr");

        when(flightRepository.findById(FLIGHT_ID)).thenReturn(Optional.of(testFlight));
        when(conformanceRepository.findByFlightId(FLIGHT_ID)).thenReturn(Optional.of(testConformance));
        when(conformanceRepository.save(testConformance)).thenReturn(testConformance);
        when(conformanceMapper.toVm(testConformance)).thenReturn(testConformanceVm);
        when(mockHubClient.getHubById("hub-dep")).thenReturn(Optional.of(new com.utm.flightops.flight.api.viewmodel.client.HubBriefVm(
                "hub-dep", "HUB-SGN-D1", "Hub D1",
                new com.utm.flightops.flight.api.viewmodel.flight.LocationVm(10.7769, 106.7009), 12.0)));
        when(mockHubClient.getHubById("hub-arr")).thenReturn(Optional.of(new com.utm.flightops.flight.api.viewmodel.client.HubBriefVm(
                "hub-arr", "HUB-SGN-TSN", "Hub TSN",
                new com.utm.flightops.flight.api.viewmodel.flight.LocationVm(10.7554, 106.6598), 10.0)));

        TelemetryBriefVm airborneTel = new TelemetryBriefVm(
                10.7700, 106.6900, 112.0, 12.0, 225.0, 60.0, ZonedDateTime.now(),
                "AUTO_MISSION", 0.0, 100.0, "mavlink", "airborne", null, null, null, "ground_level", 0.1);
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(airborneTel));
        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        TelemetryBriefVm offHubLandedTel = new TelemetryBriefVm(
                10.7680, 106.6850, 12.0, 0.0, 225.0, 58.0, ZonedDateTime.now(),
                "AUTO_LAND", 0.0, 0.02, "mavlink", "ground", null, null, null, "ground_level", 0.1);
        when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.of(offHubLandedTel));
        conformanceService.evaluateFlightConformance(FLIGHT_ID);

        verify(mockFlightService).abortFlight(eq(FLIGHT_ID), any());
        verify(mockFlightService, never()).completeFlight(any(), any());
    }
}
