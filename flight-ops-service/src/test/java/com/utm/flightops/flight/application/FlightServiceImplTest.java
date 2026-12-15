package com.utm.flightops.flight.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.DuplicatedException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.flightops.flight.domain.engine.FlightContingencyCalculator;
import com.utm.flightops.flight.infrastructure.mapper.FlightMapper;
import com.utm.flightops.flight.infrastructure.redis.WeatherFeedReader;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.domain.model.AirspaceEncounterCategory;
import com.utm.flightops.flight.domain.model.FlightAuthorizationStatus;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.domain.model.FlightType;
import com.utm.flightops.flight.domain.model.LostC2LinkProcedure;
import com.utm.flightops.flight.domain.model.OperationCategory;
import com.utm.flightops.flight.domain.model.OperationalIntentState;
import com.utm.flightops.flight.domain.model.PopulationDensityClass;
import com.utm.flightops.flight.domain.model.SailLevel;
import com.utm.flightops.flight.domain.model.Verdict;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightRepository;
import com.utm.contracts.ais.WeatherGoNoGoSnapshot;
import com.utm.contracts.common.DegradedData;
import com.utm.flightops.flight.infrastructure.client.AirspaceClientService;
import com.utm.flightops.flight.infrastructure.client.DroneClientService;
import com.utm.flightops.flight.infrastructure.client.HubClientService;
import com.utm.flightops.flight.api.viewmodel.client.AirspacePathCheckResultVm;
import com.utm.flightops.flight.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.flight.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightAbortVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightListVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightPostVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightPutVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightRejectVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightVm;
import com.utm.flightops.flight.api.viewmodel.flight.GeoJsonLineStringVm;
import com.utm.flightops.flight.api.viewmodel.flight.LocationVm;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import org.mockito.ArgumentCaptor;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings("unchecked")
@DisplayName("Unit Tests: FlightServiceImpl (Specification-Driven)")
class FlightServiceImplTest {

    @Mock
    private FlightRepository flightRepository;

    @Mock
    private FlightMapper flightMapper;

    @Mock
    private DroneClientService droneClientService;

    @Mock
    private HubClientService hubClientService;

    private FlightServiceImpl flightService;

    private Flight testFlight;

    @BeforeEach
    void setUp() {
        flightService = FlightServiceTestAssembler.flightBuilder(
                flightRepository, flightMapper, droneClientService, hubClientService).build();
        testFlight = Flight.builder()
                .id("flight-123")
                .flightNumber("FL-001")
                .droneId("drone-123")
                .departureHubId("hub-dep")
                .arrivalHubId("hub-arr")
                .scheduledDeparture(ZonedDateTime.now().plusHours(1))
                .scheduledArrival(ZonedDateTime.now().plusHours(2))
                .status(FlightStatus.SCHEDULED)
                .authorizationStatus(FlightAuthorizationStatus.PENDING)
                .feasibilityVerdict(Verdict.GO)
                .build();
    }

    @Nested
    @DisplayName("authorizeFlight")
    class AuthorizeFlightTests {

        @Test
        @DisplayName("Should successfully authorize flight in SCHEDULED status with PENDING authorization")
        void authorizeFlight_success() {
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));
            when(flightRepository.saveAndFlush(any(Flight.class))).thenAnswer(invocation -> invocation.getArgument(0));

            flightService.authorizeFlight("flight-123");

            assertThat(testFlight.getStatus()).isEqualTo(FlightStatus.AUTHORIZED);
            assertThat(testFlight.getAuthorizationStatus()).isEqualTo(FlightAuthorizationStatus.APPROVED);
            verify(flightRepository).saveAndFlush(testFlight);
        }

        @Test
        @DisplayName("Should throw when flight is not in PLANNED or SCHEDULED status")
        void authorizeFlight_invalidStatus_throws() {
            testFlight.setStatus(FlightStatus.ACTIVE);
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));

            assertThatThrownBy(() -> flightService.authorizeFlight("flight-123"))
                    .isInstanceOf(BadRequestException.class)
                    .satisfies(ex -> assertThat(((BadRequestException) ex).getErrorCode())
                            .isEqualTo(MessageCode.INVALID_FLIGHT_STATE));
        }

        @Test
        @DisplayName("Should throw when flight authorization is not PENDING")
        void authorizeFlight_notPendingAuthorization_throws() {
            testFlight.setAuthorizationStatus(FlightAuthorizationStatus.APPROVED);
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));

            assertThatThrownBy(() -> flightService.authorizeFlight("flight-123"))
                    .isInstanceOf(BadRequestException.class)
                    .satisfies(ex -> assertThat(((BadRequestException) ex).getErrorCode())
                            .isEqualTo(MessageCode.INVALID_FLIGHT_STATE));
        }

        @Test
        @DisplayName("Should throw when feasibility is NO_GO and no override provided")
        void authorizeFlight_noGoWithoutOverride_throws() {
            testFlight.setFeasibilityVerdict(Verdict.NO_GO);
            testFlight.setFeasibilityOverride(null);
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));

            assertThatThrownBy(() -> flightService.authorizeFlight("flight-123"))
                    .isInstanceOf(BadRequestException.class)
                    .satisfies(ex -> {
                        BadRequestException bre = (BadRequestException) ex;
                        assertThat(bre.getErrorCode()).isEqualTo(MessageCode.FLIGHT_FEASIBILITY_OVERRIDE_REQUIRED);
                        assertThat(bre.getParams()).containsEntry("verdict", Verdict.NO_GO.getValue());
                    });
        }

        @Test
        @DisplayName("Should succeed when feasibility is NO_GO but approved override is present")
        void authorizeFlight_noGoWithOverride_success() {
            testFlight.setFeasibilityVerdict(Verdict.NO_GO);
            testFlight.setFeasibilityOverride("Override by ATC Admin: Safe conditions verified");
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));
            when(flightRepository.saveAndFlush(any(Flight.class))).thenAnswer(invocation -> invocation.getArgument(0));

            flightService.authorizeFlight("flight-123");

            assertThat(testFlight.getStatus()).isEqualTo(FlightStatus.AUTHORIZED);
            assertThat(testFlight.getAuthorizationStatus()).isEqualTo(FlightAuthorizationStatus.APPROVED);
            verify(flightRepository).saveAndFlush(testFlight);
        }
    }

    @Nested
    @DisplayName("rejectFlight")
    class RejectFlightTests {

        @Test
        @DisplayName("Should successfully reject flight and update notes")
        void rejectFlight_success() {
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));
            when(flightRepository.saveAndFlush(any(Flight.class))).thenAnswer(invocation -> invocation.getArgument(0));

            FlightRejectVm rejectVm = new FlightRejectVm("Airspace closed due to storm");
            flightService.rejectFlight("flight-123", rejectVm);

            assertThat(testFlight.getStatus()).isEqualTo(FlightStatus.CANCELLED);
            assertThat(testFlight.getAuthorizationStatus()).isEqualTo(FlightAuthorizationStatus.REJECTED);
            assertThat(testFlight.getNotes()).contains("Rejected reason: Airspace closed due to storm");
            verify(flightRepository).saveAndFlush(testFlight);
        }

        @Test
        @DisplayName("Should throw when rejecting an active flight")
        void rejectFlight_active_throws() {
            testFlight.setStatus(FlightStatus.ACTIVE);
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));

            FlightRejectVm rejectVm = new FlightRejectVm("Reason");
            assertThatThrownBy(() -> flightService.rejectFlight("flight-123", rejectVm))
                    .isInstanceOf(BadRequestException.class);
        }

        @Test
        @DisplayName("Should throw when rejecting an already completed flight")
        void rejectFlight_completed_throws() {
            testFlight.setStatus(FlightStatus.COMPLETED);
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));

            FlightRejectVm rejectVm = new FlightRejectVm("Reason");
            assertThatThrownBy(() -> flightService.rejectFlight("flight-123", rejectVm))
                    .isInstanceOf(BadRequestException.class);
        }

        @Test
        @DisplayName("Should throw when rejecting an already cancelled flight")
        void rejectFlight_alreadyCancelled_throws() {
            testFlight.setStatus(FlightStatus.CANCELLED);
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));

            FlightRejectVm rejectVm = new FlightRejectVm("Reason");
            assertThatThrownBy(() -> flightService.rejectFlight("flight-123", rejectVm))
                    .isInstanceOf(BadRequestException.class);
        }

        @Test
        @DisplayName("Should throw when rejecting a flight that was already rejected")
        void rejectFlight_alreadyRejected_throws() {
            testFlight.setAuthorizationStatus(FlightAuthorizationStatus.REJECTED);
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));

            FlightRejectVm rejectVm = new FlightRejectVm("Reason");
            assertThatThrownBy(() -> flightService.rejectFlight("flight-123", rejectVm))
                    .isInstanceOf(BadRequestException.class);
        }
    }

    @Nested
    @DisplayName("startFlight")
    class StartFlightTests {

        @Test
        @DisplayName("Should start flight successfully when AUTHORIZED and APPROVED")
        void startFlight_success() {
            testFlight.setStatus(FlightStatus.AUTHORIZED);
            testFlight.setAuthorizationStatus(FlightAuthorizationStatus.APPROVED);
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));
            when(flightRepository.saveAndFlush(any(Flight.class))).thenAnswer(invocation -> invocation.getArgument(0));

            flightService.startFlight("flight-123");

            assertThat(testFlight.getStatus()).isEqualTo(FlightStatus.ACTIVE);
            assertThat(testFlight.getActualDeparture()).isNotNull();
            verify(flightRepository).saveAndFlush(testFlight);
        }

        @Test
        @DisplayName("Should throw when flight is not in AUTHORIZED status")
        void startFlight_notAuthorized_throws() {
            testFlight.setStatus(FlightStatus.SCHEDULED);
            testFlight.setAuthorizationStatus(FlightAuthorizationStatus.APPROVED);
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));

            assertThatThrownBy(() -> flightService.startFlight("flight-123"))
                    .isInstanceOf(BadRequestException.class);
        }

        @Test
        @DisplayName("Should throw when authorization status is not APPROVED")
        void startFlight_notApproved_throws() {
            testFlight.setStatus(FlightStatus.AUTHORIZED);
            testFlight.setAuthorizationStatus(FlightAuthorizationStatus.PENDING);
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));

            assertThatThrownBy(() -> flightService.startFlight("flight-123"))
                    .isInstanceOf(BadRequestException.class);
        }

        @Test
        @DisplayName("Should throw when flight is COMPLETED")
        void startFlight_alreadyCompleted_throws() {
            testFlight.setStatus(FlightStatus.COMPLETED);
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));

            assertThatThrownBy(() -> flightService.startFlight("flight-123"))
                    .isInstanceOf(BadRequestException.class);
        }

        @Test
        @DisplayName("Should throw when flight is CANCELLED")
        void startFlight_alreadyCancelled_throws() {
            testFlight.setStatus(FlightStatus.CANCELLED);
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));

            assertThatThrownBy(() -> flightService.startFlight("flight-123"))
                    .isInstanceOf(BadRequestException.class);
        }
    }

    @Nested
    @DisplayName("completeFlight")
    class CompleteFlightTests {

        @Test
        @DisplayName("Should complete active flight successfully")
        void completeFlight_success() {
            testFlight.setStatus(FlightStatus.ACTIVE);
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));
            when(flightRepository.saveAndFlush(any(Flight.class))).thenAnswer(invocation -> invocation.getArgument(0));

            flightService.completeFlight("flight-123");

            assertThat(testFlight.getStatus()).isEqualTo(FlightStatus.COMPLETED);
            assertThat(testFlight.getActualArrival()).isNotNull();
            verify(flightRepository).saveAndFlush(testFlight);
        }

        @Test
        @DisplayName("Should throw when flight is not active")
        void completeFlight_notActive_throws() {
            testFlight.setStatus(FlightStatus.SCHEDULED);
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));

            assertThatThrownBy(() -> flightService.completeFlight("flight-123"))
                    .isInstanceOf(BadRequestException.class);
        }
    }

    @Nested
    @DisplayName("abortFlight")
    class AbortFlightTests {

        @Test
        @DisplayName("Should transition ACTIVE flight to EMERGENCY_LANDING on abort")
        void abortFlight_active_transitionsToEmergencyLanding() {
            testFlight.setStatus(FlightStatus.ACTIVE);
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));
            when(flightRepository.saveAndFlush(any(Flight.class))).thenAnswer(invocation -> invocation.getArgument(0));

            FlightAbortVm abortVm = new FlightAbortVm("Critical battery degradation");
            flightService.abortFlight("flight-123", abortVm);

            assertThat(testFlight.getStatus()).isEqualTo(FlightStatus.EMERGENCY_LANDING);
            assertThat(testFlight.getNotes()).contains("Aborted reason: Critical battery degradation");
            verify(flightRepository).saveAndFlush(testFlight);
        }

        @Test
        @DisplayName("Should transition DIVERTED flight to EMERGENCY_LANDING on abort")
        void abortFlight_diverted_transitionsToEmergencyLanding() {
            testFlight.setStatus(FlightStatus.DIVERTED);
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));
            when(flightRepository.saveAndFlush(any(Flight.class))).thenAnswer(invocation -> invocation.getArgument(0));

            FlightAbortVm abortVm = new FlightAbortVm("Diverted flight emergency landing");
            flightService.abortFlight("flight-123", abortVm);

            assertThat(testFlight.getStatus()).isEqualTo(FlightStatus.EMERGENCY_LANDING);
            assertThat(testFlight.getNotes()).contains("Aborted reason: Diverted flight emergency landing");
            verify(flightRepository).saveAndFlush(testFlight);
        }

        @Test
        @DisplayName("Should transition pre-flight (SCHEDULED) flight to CANCELLED on abort")
        void abortFlight_scheduled_transitionsToCancelled() {
            testFlight.setStatus(FlightStatus.SCHEDULED);
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));
            when(flightRepository.saveAndFlush(any(Flight.class))).thenAnswer(invocation -> invocation.getArgument(0));

            FlightAbortVm abortVm = new FlightAbortVm("Mission cancelled before takeoff");
            flightService.abortFlight("flight-123", abortVm);

            assertThat(testFlight.getStatus()).isEqualTo(FlightStatus.CANCELLED);
            assertThat(testFlight.getNotes()).contains("Aborted reason: Mission cancelled before takeoff");
            verify(flightRepository).saveAndFlush(testFlight);
        }

        @Test
        @DisplayName("Should throw when aborting a COMPLETED flight")
        void abortFlight_completed_throws() {
            testFlight.setStatus(FlightStatus.COMPLETED);
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));

            FlightAbortVm abortVm = new FlightAbortVm("Reason");
            assertThatThrownBy(() -> flightService.abortFlight("flight-123", abortVm))
                    .isInstanceOf(BadRequestException.class);
        }

        @Test
        @DisplayName("Should throw when aborting a CANCELLED flight")
        void abortFlight_cancelled_throws() {
            testFlight.setStatus(FlightStatus.CANCELLED);
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));

            FlightAbortVm abortVm = new FlightAbortVm("Reason");
            assertThatThrownBy(() -> flightService.abortFlight("flight-123", abortVm))
                    .isInstanceOf(BadRequestException.class);
        }

        @Test
        @DisplayName("Should throw when aborting an already EMERGENCY_LANDING flight")
        void abortFlight_emergencyLanding_throws() {
            testFlight.setStatus(FlightStatus.EMERGENCY_LANDING);
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));

            FlightAbortVm abortVm = new FlightAbortVm("Reason");
            assertThatThrownBy(() -> flightService.abortFlight("flight-123", abortVm))
                    .isInstanceOf(BadRequestException.class);
        }
    }

    @Nested
    @DisplayName("updateFlight")
    class UpdateFlightTests {

        @Test
        @DisplayName("Should throw when modifying an ACTIVE flight")
        void updateFlight_active_throws() {
            testFlight.setStatus(FlightStatus.ACTIVE);
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));

            FlightPutVm putVm = new FlightPutVm(null, null, null, null, null, null, null, null, null, null);
            assertThatThrownBy(() -> flightService.updateFlight("flight-123", putVm))
                    .isInstanceOf(BadRequestException.class);
        }

        @Test
        @DisplayName("Should throw when modifying a COMPLETED flight")
        void updateFlight_completed_throws() {
            testFlight.setStatus(FlightStatus.COMPLETED);
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));

            FlightPutVm putVm = new FlightPutVm(null, null, null, null, null, null, null, null, null, null);
            assertThatThrownBy(() -> flightService.updateFlight("flight-123", putVm))
                    .isInstanceOf(BadRequestException.class);
        }

        @Test
        @DisplayName("Should throw when modifying a CANCELLED flight")
        void updateFlight_cancelled_throws() {
            testFlight.setStatus(FlightStatus.CANCELLED);
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));

            FlightPutVm putVm = new FlightPutVm(null, null, null, null, null, null, null, null, null, null);
            assertThatThrownBy(() -> flightService.updateFlight("flight-123", putVm))
                    .isInstanceOf(BadRequestException.class);
        }

        @Test
        @DisplayName("Should throw when modifying an EMERGENCY_LANDING flight")
        void updateFlight_emergencyLanding_throws() {
            testFlight.setStatus(FlightStatus.EMERGENCY_LANDING);
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));

            FlightPutVm putVm = new FlightPutVm(null, null, null, null, null, null, null, null, null, null);
            assertThatThrownBy(() -> flightService.updateFlight("flight-123", putVm))
                    .isInstanceOf(BadRequestException.class);
        }

        @Test
        @DisplayName("Should throw when modifying a DIVERTED flight")
        void updateFlight_diverted_throws() {
            testFlight.setStatus(FlightStatus.DIVERTED);
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));

            FlightPutVm putVm = new FlightPutVm(null, null, null, null, null, null, null, null, null, null);
            assertThatThrownBy(() -> flightService.updateFlight("flight-123", putVm))
                    .isInstanceOf(BadRequestException.class);
        }

        @Test
        @DisplayName("Should reset status to SCHEDULED and authorization to PENDING when AUTHORIZED flight is modified")
        void updateFlight_authorized_resetsToScheduledAndPending() {
            testFlight.setStatus(FlightStatus.AUTHORIZED);
            testFlight.setAuthorizationStatus(FlightAuthorizationStatus.APPROVED);

            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));
            when(flightRepository.saveAndFlush(any(Flight.class))).thenAnswer(invocation -> invocation.getArgument(0));

            FlightPutVm putVm = new FlightPutVm(null, null, null, null, null, null, 150.0, "Updated altitude", null,
                    null);
            flightService.updateFlight("flight-123", putVm);

            assertThat(testFlight.getStatus()).isEqualTo(FlightStatus.SCHEDULED);
            assertThat(testFlight.getAuthorizationStatus()).isEqualTo(FlightAuthorizationStatus.PENDING);
            verify(flightRepository).saveAndFlush(testFlight);
        }

        @Test
        @DisplayName("Should rebuild plannedRoute when waypoints are updated without explicit plannedRoute")
        void updateFlight_withWaypointsWithoutPlannedRoute_rebuildsPlannedRoute() {
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));
            when(flightRepository.saveAndFlush(any(Flight.class))).thenAnswer(invocation -> invocation.getArgument(0));
            when(flightMapper.toVm(testFlight)).thenReturn(createTestFlightVm(testFlight));

            List<com.utm.flightops.flight.api.viewmodel.flight.FlightWaypointVm> updatedWaypoints = List.of(
                    new com.utm.flightops.flight.api.viewmodel.flight.FlightWaypointVm(1, "WP-1", 10.77, 106.70, 60.0, null, null),
                    new com.utm.flightops.flight.api.viewmodel.flight.FlightWaypointVm(2, "WP-2", 10.78, 106.71, 70.0, null, null));
            FlightPutVm putVm = new FlightPutVm(null, null, null, null, null, null, null, null, null, null,
                    updatedWaypoints);

            flightService.updateFlight("flight-123", putVm);

            assertThat(testFlight.getPlannedRoute()).isNotNull();
            assertThat(testFlight.getPlannedRoute().coordinates())
                    .containsExactly(List.of(106.7, 10.77, 60.0), List.of(106.71, 10.78, 70.0));
            verify(flightRepository).saveAndFlush(testFlight);
        }

        @Test
        @DisplayName("Should clear existing feasibilityOverride when feasibility-impacting fields change")
        void updateFlight_feasibilityImpactingChange_clearsExistingOverride() {
            testFlight.setFeasibilityOverride("Override by atc_hanoi: Urgent");
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));
            when(droneClientService.getDroneById("drone-456")).thenReturn(Optional.of(new com.utm.flightops.flight.api.viewmodel.client.DroneBriefVm("drone-456", "VN-TEST", "available", 500.0, 5.0, 250.0, 200.0, 15.0, 100.0, 12.0, 40.0)));
            when(flightRepository.saveAndFlush(any(Flight.class))).thenAnswer(invocation -> invocation.getArgument(0));

            FlightPutVm putVm = new FlightPutVm("drone-456", null, null, null, null, null, null, null, null, null);
            flightService.updateFlight("flight-123", putVm);

            assertThat(testFlight.getFeasibilityOverride()).isNull();
            verify(flightRepository).saveAndFlush(testFlight);
        }

        @Test
        @DisplayName("Should preserve existing feasibilityOverride when only non-feasibility fields change")
        void updateFlight_nonFeasibilityChange_preservesExistingOverride() {
            testFlight.setCruisingAltitudeM(100.0);
            testFlight.setFeasibilityOverride("Override by atc_hanoi: Urgent");
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));
            when(droneClientService.getDroneById("drone-123")).thenReturn(Optional.of(new com.utm.flightops.flight.api.viewmodel.client.DroneBriefVm("drone-123", "VN-TEST", "available", 500.0, 5.0, 250.0, 200.0, 15.0, 100.0, 12.0, 40.0)));
            when(flightRepository.saveAndFlush(any(Flight.class))).thenAnswer(invocation -> invocation.getArgument(0));

            FlightPutVm putVm = new FlightPutVm("drone-123", null, null, null, null, null, 100.0, "Updated notes",
                    null, null);
            flightService.updateFlight("flight-123", putVm);

            assertThat(testFlight.getFeasibilityOverride()).isEqualTo("Override by atc_hanoi: Urgent");
            verify(flightRepository).saveAndFlush(testFlight);
        }

        @Test
        @DisplayName("Should throw NotFoundException when updated drone does not exist")
        void updateFlight_droneNotFound_throwsNotFoundException() {
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));
            when(droneClientService.getDroneById("unknown-drone")).thenReturn(Optional.empty());

            FlightPutVm putVm = new FlightPutVm("unknown-drone", null, null, null, null, null, null, null, null, null);
            assertThatThrownBy(() -> flightService.updateFlight("flight-123", putVm))
                    .isInstanceOf(NotFoundException.class);
        }

        @Test
        @DisplayName("Should throw NotFoundException when updated departure hub does not exist")
        void updateFlight_depHubNotFound_throwsNotFoundException() {
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));
            when(hubClientService.getHubById("unknown-dep-hub")).thenReturn(Optional.empty());

            FlightPutVm putVm = new FlightPutVm(null, "unknown-dep-hub", null, null, null, null, null, null, null,
                    null);
            assertThatThrownBy(() -> flightService.updateFlight("flight-123", putVm))
                    .isInstanceOf(NotFoundException.class);
        }

        @Test
        @DisplayName("Should throw NotFoundException when updated arrival hub does not exist")
        void updateFlight_arrHubNotFound_throwsNotFoundException() {
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));
            when(hubClientService.getHubById("unknown-arr-hub")).thenReturn(Optional.empty());

            FlightPutVm putVm = new FlightPutVm(null, null, "unknown-arr-hub", null, null, null, null, null, null,
                    null);
            assertThatThrownBy(() -> flightService.updateFlight("flight-123", putVm))
                    .isInstanceOf(NotFoundException.class);
        }
    }

    @Nested
    @DisplayName("createFlight")
    class CreateFlightTests {

        private HubBriefVm depHub;
        private HubBriefVm arrHub;

        @BeforeEach
        void initHubs() {
            depHub = new HubBriefVm("hub-dep", "H-DEP", "Dep Hub",
                    new com.utm.flightops.flight.api.viewmodel.flight.LocationVm(10.7769, 106.7009), 20.0);
            arrHub = new HubBriefVm("hub-arr", "H-ARR", "Arr Hub",
                    new com.utm.flightops.flight.api.viewmodel.flight.LocationVm(10.7554, 106.6598), 25.0);
        }

        @Test
        @DisplayName("Should throw DuplicatedException when flight number already exists")
        void createFlight_duplicatedFlightNumber_throwsDuplicatedException() {
            FlightPostVm postVm = new FlightPostVm(
                    "FL-001", "drone-123", "hub-dep", "hub-arr", "PILOT-1",
                    ZonedDateTime.now().plusHours(1), ZonedDateTime.now().plusHours(2),
                    100.0, "Notes", null, null);
            when(flightRepository.existsByFlightNumber("FL-001")).thenReturn(true);

            assertThatThrownBy(() -> flightService.createFlight(postVm))
                    .isInstanceOf(DuplicatedException.class);

            verify(flightRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("Should throw NotFoundException when assigned drone does not exist")
        void createFlight_droneNotFound_throwsNotFoundException() {
            FlightPostVm postVm = new FlightPostVm(
                    "FL-NEW", "drone-unknown", "hub-dep", "hub-arr", "PILOT-1",
                    ZonedDateTime.now().plusHours(1), ZonedDateTime.now().plusHours(2),
                    100.0, "Notes", null, null);
            when(flightRepository.existsByFlightNumber("FL-NEW")).thenReturn(false);
            when(droneClientService.getDroneById("drone-unknown")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> flightService.createFlight(postVm))
                    .isInstanceOf(NotFoundException.class);
        }

        @Test
        @DisplayName("Should throw NotFoundException when departure hub does not exist")
        void createFlight_departureHubNotFound_throwsNotFoundException() {
            FlightPostVm postVm = new FlightPostVm(
                    "FL-NEW", "drone-123", "hub-unknown", "hub-arr", "PILOT-1",
                    ZonedDateTime.now().plusHours(1), ZonedDateTime.now().plusHours(2),
                    100.0, "Notes", null, null);
            when(flightRepository.existsByFlightNumber("FL-NEW")).thenReturn(false);
            when(droneClientService.getDroneById("drone-123")).thenReturn(Optional.of(new com.utm.flightops.flight.api.viewmodel.client.DroneBriefVm("drone-123", "VN-TEST", "available", 500.0, 5.0, 250.0, 200.0, 15.0, 100.0, 12.0, 40.0)));
            when(hubClientService.getHubById("hub-unknown")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> flightService.createFlight(postVm))
                    .isInstanceOf(NotFoundException.class);
        }

        @Test
        @DisplayName("Should throw NotFoundException when arrival hub does not exist")
        void createFlight_arrivalHubNotFound_throwsNotFoundException() {
            FlightPostVm postVm = new FlightPostVm(
                    "FL-NEW", "drone-123", "hub-dep", "hub-unknown", "PILOT-1",
                    ZonedDateTime.now().plusHours(1), ZonedDateTime.now().plusHours(2),
                    100.0, "Notes", null, null);
            when(flightRepository.existsByFlightNumber("FL-NEW")).thenReturn(false);
            when(droneClientService.getDroneById("drone-123")).thenReturn(Optional.of(new com.utm.flightops.flight.api.viewmodel.client.DroneBriefVm("drone-123", "VN-TEST", "available", 500.0, 5.0, 250.0, 200.0, 15.0, 100.0, 12.0, 40.0)));
            when(hubClientService.getHubById("hub-dep")).thenReturn(Optional.of(depHub));
            when(hubClientService.getHubById("hub-unknown")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> flightService.createFlight(postVm))
                    .isInstanceOf(NotFoundException.class);
        }

        @Test
        @DisplayName("Should create flight plan successfully with custom plannedRoute and executionId")
        void createFlight_withCustomPlannedRoute_success() {
            GeoJsonLineStringVm route = GeoJsonLineStringVm.of(List.of(
                    List.of(106.7009, 10.7769, 50.0),
                    List.of(106.6598, 10.7554, 30.0)));
            FlightPostVm postVm = new FlightPostVm(
                    "FL-NEW", "drone-123", "hub-dep", "hub-arr", "PILOT-1",
                    ZonedDateTime.now().plusHours(1), ZonedDateTime.now().plusHours(2),
                    100.0, "Notes", "exec-uuid-999", route);

            when(flightRepository.existsByFlightNumber("FL-NEW")).thenReturn(false);
            when(droneClientService.getDroneById("drone-123")).thenReturn(Optional.of(new com.utm.flightops.flight.api.viewmodel.client.DroneBriefVm("drone-123", "VN-TEST", "available", 500.0, 5.0, 250.0, 200.0, 15.0, 100.0, 12.0, 40.0)));
            when(hubClientService.getHubById("hub-dep")).thenReturn(Optional.of(depHub));
            when(hubClientService.getHubById("hub-arr")).thenReturn(Optional.of(arrHub));
            when(flightMapper.toEntity(postVm)).thenAnswer(inv -> {
                testFlight.setExecutionId("exec-uuid-999");
                return testFlight;
            });
            when(flightRepository.saveAndFlush(any(Flight.class))).thenReturn(testFlight);

            FlightVm vm = createTestFlightVm(testFlight);
            when(flightMapper.toVm(testFlight)).thenReturn(vm);

            FlightVm result = flightService.createFlight(postVm);

            assertThat(result).isNotNull();
            assertThat(result.flightNumber()).isEqualTo("FL-001");
            assertThat(testFlight.getExecutionId()).isEqualTo("exec-uuid-999");
            assertThat(testFlight.getStatus()).isEqualTo(FlightStatus.SCHEDULED);
            assertThat(testFlight.getAuthorizationStatus()).isEqualTo(FlightAuthorizationStatus.PENDING);
            verify(flightRepository).saveAndFlush(testFlight);
        }

        @Test
        @DisplayName("Should auto-generate flight number when flightNumber is null or blank")
        void createFlight_nullOrBlankFlightNumber_autoGeneratesFlightNumber() {
            FlightPostVm postVm = new FlightPostVm(
                    null,
                    "drone-123", "hub-dep", "hub-arr", "PILOT-1",
                    ZonedDateTime.now().plusHours(1), ZonedDateTime.now().plusHours(2),
                    100.0, "Notes", null, null);

            when(flightRepository.existsByFlightNumber(anyString())).thenReturn(false);
            when(droneClientService.getDroneById("drone-123")).thenReturn(Optional.of(new com.utm.flightops.flight.api.viewmodel.client.DroneBriefVm("drone-123", "VN-TEST", "available", 500.0, 5.0, 250.0, 200.0, 15.0, 100.0, 12.0, 40.0)));
            when(hubClientService.getHubById("hub-dep")).thenReturn(Optional.of(depHub));
            when(hubClientService.getHubById("hub-arr")).thenReturn(Optional.of(arrHub));
            when(flightMapper.toEntity(postVm)).thenAnswer(inv -> {
                testFlight.setExecutionId("exec-uuid-999");
                return testFlight;
            });
            when(flightRepository.saveAndFlush(testFlight)).thenReturn(testFlight);
            FlightVm vm = createTestFlightVm(testFlight);
            when(flightMapper.toVm(testFlight)).thenReturn(vm);

            FlightVm result = flightService.createFlight(postVm);

            assertThat(result).isNotNull();
            ArgumentCaptor<Flight> flightCaptor = ArgumentCaptor.forClass(Flight.class);
            verify(flightRepository).saveAndFlush(flightCaptor.capture());
            assertThat(flightCaptor.getValue().getFlightNumber()).startsWith("FLT-");
        }

        @Test
        @DisplayName("Should build 2-phase takeoff (0m -> 20m -> TOC) and landing (TOD -> 20m -> 0m) plannedRoute")
        void createFlight_buildsTwoPhaseTakeoffAndLandingPlannedRoute() {
            List<com.utm.flightops.flight.api.viewmodel.flight.FlightWaypointVm> wps = List.of(
                    new com.utm.flightops.flight.api.viewmodel.flight.FlightWaypointVm(
                            1, "WP-1", 10.7680, 106.6820, 100.0, null, null));
            FlightPostVm postVm = new FlightPostVm(
                    "FL-2PHASE", "drone-123", "hub-dep", "hub-arr", "PILOT-1",
                    ZonedDateTime.now().plusHours(1), ZonedDateTime.now().plusHours(2),
                    100.0, "Two-phase route", null, null, wps);

            when(flightRepository.existsByFlightNumber("FL-2PHASE")).thenReturn(false);
            when(droneClientService.getDroneById("drone-123")).thenReturn(Optional.of(new com.utm.flightops.flight.api.viewmodel.client.DroneBriefVm("drone-123", "VN-TEST", "available", 500.0, 5.0, 250.0, 200.0, 15.0, 100.0, 12.0, 40.0)));
            when(hubClientService.getHubById("hub-dep")).thenReturn(Optional.of(depHub));
            when(hubClientService.getHubById("hub-arr")).thenReturn(Optional.of(arrHub));
            when(flightMapper.toEntity(postVm)).thenAnswer(inv -> {
                testFlight.setExecutionId("exec-uuid-999");
                return testFlight;
            });
            when(flightRepository.saveAndFlush(any(Flight.class))).thenAnswer(inv -> inv.getArgument(0));
            when(flightMapper.toVm(testFlight)).thenReturn(createTestFlightVm(testFlight));

            flightService.createFlight(postVm);

            List<List<Double>> coords = testFlight.getPlannedRoute().coordinates();
            assertThat(coords).hasSize(7);
            assertThat(coords.get(0)).containsExactly(106.7009, 10.7769, 0.0);
            assertThat(coords.get(1)).containsExactly(106.7009, 10.7769, 20.0);
            assertThat(coords.get(2).get(2)).isEqualTo(100.0);
            assertThat(coords.get(2).get(0)).isBetween(106.6820, 106.7009);
            assertThat(coords.get(2).get(1)).isBetween(10.7680, 10.7769);
            assertThat(coords.get(3)).containsExactly(106.6820, 10.7680, 100.0);
            assertThat(coords.get(4).get(2)).isEqualTo(100.0);
            assertThat(coords.get(4).get(0)).isBetween(106.6598, 106.6820);
            assertThat(coords.get(5)).containsExactly(106.6598, 10.7554, 20.0);
            assertThat(coords.get(6)).containsExactly(106.6598, 10.7554, 0.0);
        }
    }

    @Nested
    @DisplayName("getFlightById")
    class GetFlightByIdTests {

        @Test
        @DisplayName("Should return FlightVm when flight exists")
        void getFlightById_found_returnsVm() {
            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));
            FlightVm expectedVm = createTestFlightVm(testFlight);
            when(flightMapper.toVm(testFlight)).thenReturn(expectedVm);

            FlightVm result = flightService.getFlightById("flight-123");

            assertThat(result).isNotNull();
            assertThat(result.id()).isEqualTo("flight-123");
            assertThat(result.flightNumber()).isEqualTo("FL-001");
        }

        @Test
        @DisplayName("Should throw NotFoundException when flight does not exist")
        void getFlightById_notFound_throwsNotFoundException() {
            when(flightRepository.findById("unknown-id")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> flightService.getFlightById("unknown-id"))
                    .isInstanceOf(NotFoundException.class);
        }
    }

    @Nested
    @DisplayName("getFlights")
    class GetFlightsTests {

        @Test
        @DisplayName("Should return paginated FlightListVm matching filters")
        void getFlights_paginated_returnsFlightListVm() {
            Page<Flight> page = new PageImpl<>(List.of(testFlight));
            when(flightRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(page);
            FlightVm expectedVm = createTestFlightVm(testFlight);
            when(flightMapper.toVmList(List.of(testFlight))).thenReturn(List.of(expectedVm));

            FlightListVm result = flightService.getFlights("scheduled", "pending", "pilot-1", "drone-123", 10, 0);

            assertThat(result).isNotNull();
            assertThat(result.total()).isEqualTo(1L);
            assertThat(result.items()).hasSize(1);
            assertThat(result.items().get(0).id()).isEqualTo("flight-123");
        }

        @Test
        @DisplayName("Should return unpaged list when limit is zero or negative")
        void getFlights_unpaged_returnsAll() {
            when(flightRepository.findAll(any(Specification.class), any(Sort.class))).thenReturn(List.of(testFlight));
            FlightVm expectedVm = createTestFlightVm(testFlight);
            when(flightMapper.toVmList(List.of(testFlight))).thenReturn(List.of(expectedVm));

            FlightListVm result = flightService.getFlights("scheduled", null, null, null, 0, 0);

            assertThat(result).isNotNull();
            assertThat(result.total()).isEqualTo(1L);
            assertThat(result.items()).hasSize(1);
        }

        @Test
        @DisplayName("getAllFlights - returns unpaged list of FlightVm")
        void getAllFlights_returnsList() {
            when(flightRepository.findAll(any(Specification.class), any(Sort.class))).thenReturn(List.of(testFlight));
            FlightVm expectedVm = createTestFlightVm(testFlight);
            when(flightMapper.toVmList(List.of(testFlight))).thenReturn(List.of(expectedVm));

            List<FlightVm> result = flightService.getAllFlights("scheduled", null, "drone-123");

            assertThat(result).hasSize(1);
            assertThat(result.get(0).id()).isEqualTo("flight-123");
        }
    }

    @Nested
    @DisplayName("Wave 3 Compliance, SORA & Activation Gates")
    class Wave3ComplianceTests {

        private AirspaceClientService airspaceClientService;
        private LocalTrajectory4DChecker trajectory4DChecker;
        private WeatherFeedReader weatherFeedReader;
        private SoraAssessmentServiceImpl soraAssessmentService;
        private FlightServiceImpl wave3Service;

        @BeforeEach
        void setUpWave3() {
            airspaceClientService = org.mockito.Mockito.mock(AirspaceClientService.class);
            trajectory4DChecker = org.mockito.Mockito.mock(LocalTrajectory4DChecker.class);
            weatherFeedReader = org.mockito.Mockito.mock(WeatherFeedReader.class);
            soraAssessmentService = SoraAssessmentServiceImpl.createForTest(flightRepository, droneClientService);
            wave3Service = FlightServiceTestAssembler.flightBuilder(
                            flightRepository, flightMapper, droneClientService, hubClientService)
                    .airspaceClient(airspaceClientService)
                    .weatherFeedReader(weatherFeedReader)
                    .trajectoryChecker(trajectory4DChecker)
                    .soraService(soraAssessmentService)
                    .build();
        }

        @Test
        @DisplayName("Rejects flight creation when scheduled window exceeds 30-day ASTM F3548 horizon")
        void createFlight_planHorizonExceeds30Days_throwsBadRequestException() {
            ZonedDateTime dep = ZonedDateTime.now().plusDays(31);
            ZonedDateTime arr = dep.plusHours(1);
            FlightPostVm postVm = new FlightPostVm(
                    "FL-HORIZON-01", "drone-123", "hub-dep", "hub-arr", "pilot-1",
                    dep, arr, 80.0, null, null, null);

            assertThatThrownBy(() -> wave3Service.createFlight(postVm))
                    .isInstanceOf(BadRequestException.class)
                    .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                    .isEqualTo(MessageCode.FLIGHT_PLAN_HORIZON_EXCEEDED);

            verify(flightRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("Forces specialOperation=true, priority=100, and SORA snapshot for EMERGENCY flight")
        void createFlight_emergencyFlight_enforcesPriority100AndComputesSora() {
            ZonedDateTime dep = ZonedDateTime.now().plusHours(2);
            ZonedDateTime arr = dep.plusHours(1);
            Flight mapped = Flight.builder()
                    .flightNumber("FL-EMG-01")
                    .droneId("drone-123")
                    .departureHubId("hub-dep")
                    .arrivalHubId("hub-arr")
                    .scheduledDeparture(dep)
                    .scheduledArrival(arr)
                    .flightType(FlightType.EMERGENCY)
                    .priority(10)
                    .specialOperation(false)
                    .populationDensityClass(PopulationDensityClass.SUBURBAN_UNDER_500)
                    .groundMitigationScore(2)
                    .airspaceEncounterCategory(AirspaceEncounterCategory.AEC_10)
                    .cruisingAltitudeM(100.0)
                    .build();
            DroneBriefVm droneBrief = new DroneBriefVm(
                    "drone-123", "VN-EMG-01", "available", 500.0, 2.0,
                    320.0, 250.0, 18.0, 99.0, 12.0, 45.0,
                    "hub-dep", "hub-dep", 98.0, 22000.0,
                    "SN-EMG-01", 22.0, 150.0, 5.5);

            when(flightRepository.existsByFlightNumber("FL-EMG-01")).thenReturn(false);
            when(droneClientService.getDroneById("drone-123")).thenReturn(Optional.of(droneBrief));
            when(flightRepository.findOverlappingFlights(anyString(), any(), any(), any(), any()))
                    .thenReturn(List.of());
            when(hubClientService.getHubById("hub-dep"))
                    .thenReturn(Optional
                            .of(new HubBriefVm("hub-dep", "H1", "Dep", new LocationVm(10.77, 106.70), 50.0, 10)));
            when(hubClientService.getHubById("hub-arr"))
                    .thenReturn(Optional
                            .of(new HubBriefVm("hub-arr", "H2", "Arr", new LocationVm(10.78, 106.73), 50.0, 10)));
            when(flightMapper.toEntity(any(FlightPostVm.class))).thenReturn(mapped);
            when(flightRepository.saveAndFlush(any(Flight.class))).thenAnswer(inv -> inv.getArgument(0));
            when(flightMapper.toVm(any(Flight.class))).thenAnswer(inv -> createTestFlightVm(inv.getArgument(0)));

            wave3Service.createFlight(new FlightPostVm(
                    "FL-EMG-01", "drone-123", "hub-dep", "hub-arr", "pilot-1",
                    dep, arr, 100.0, null, null, null));

            assertThat(mapped.getSpecialOperation()).isTrue();
            assertThat(mapped.getPriority()).isEqualTo(100);
            assertThat(mapped.getOperationalIntentState()).isEqualTo(OperationalIntentState.PLANNED);
            assertThat(mapped.getAircraftSerialNumber()).isEqualTo("SN-EMG-01");
            assertThat(mapped.getEnduranceMinutes()).isEqualTo(45);
            assertThat(mapped.getSailLevel()).isEqualTo(SailLevel.SAIL_II);
        }

        @Test
        @DisplayName("Blocks authorization when EU 2021/664 Annex IV mandatory fields or buffers are missing")
        void authorizeFlight_missingAnnexIvFields_throwsBadRequestException() {
            testFlight.setLostC2LinkProcedure(null);
            testFlight.setCorridorRadiusM(0.5);

            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));

            assertThatThrownBy(() -> wave3Service.authorizeFlight("flight-123"))
                    .isInstanceOf(BadRequestException.class)
                    .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                    .isEqualTo(MessageCode.FLIGHT_ANNEX_IV_INCOMPLETE);

            verify(flightRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("Blocks authorization when SORA Final GRC exceeds 7 and requires CERTIFIED category")
        void authorizeFlight_certifiedSoraRequired_throwsBadRequestException() {
            testFlight.setOperationCategory(OperationCategory.SPECIFIC);
            testFlight.setLostC2LinkProcedure(LostC2LinkProcedure.RETURN_TO_HOME);
            testFlight.setIdentificationTechnology(
                    com.utm.flightops.flight.domain.model.IdentificationTechnology.NETWORK_REMOTE_ID);
            testFlight.setPopulationDensityClass(PopulationDensityClass.GATHERING_OVER_50000);
            testFlight.setAirspaceEncounterCategory(AirspaceEncounterCategory.AEC_8);
            testFlight.setCorridorRadiusM(15.0);
            testFlight.setAltitudeBufferM(10.0);

            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));
            when(droneClientService.getDroneById("drone-123")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> wave3Service.authorizeFlight("flight-123"))
                    .isInstanceOf(BadRequestException.class)
                    .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                    .isEqualTo(MessageCode.FLIGHT_SORA_CERTIFIED_REQUIRED);

            verify(flightRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("Sets ACCEPTED state, UUID v4 authorizationUuid, and activationDeadline on authorizeFlight")
        void authorizeFlight_validFlight_setsAcceptedAndActivationDeadline() {
            testFlight.setPopulationDensityClass(PopulationDensityClass.SUBURBAN_UNDER_500);
            testFlight.setGroundMitigationScore(2);
            testFlight.setAirspaceEncounterCategory(AirspaceEncounterCategory.AEC_10);
            testFlight.setCorridorRadiusM(15.0);
            testFlight.setAltitudeBufferM(10.0);
            testFlight.setPlannedRoute(com.utm.flightops.flight.domain.model.GeoJsonLineString.of(
                    List.of(List.of(106.70, 10.77, 80.0), List.of(106.73, 10.78, 80.0))));

            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));
            when(droneClientService.getDroneById("drone-123")).thenReturn(Optional.empty());
            when(airspaceClientService.checkPath(any(), any(), any(), any()))
                    .thenReturn(new AirspacePathCheckResultVm(true, List.of()));
            when(trajectory4DChecker.checkTrajectory4D(any()))
                    .thenReturn(Optional.of(new TrajectoryDeconflictionResult(true, 0, List.of(), "Clear")));
            when(weatherFeedReader.getWeatherGoNoGo("hub-dep"))
                    .thenReturn(DegradedData.unavailable("weather-ais-redis"));
            when(flightRepository.saveAndFlush(any(Flight.class))).thenAnswer(inv -> inv.getArgument(0));
            when(flightMapper.toVm(any(Flight.class))).thenAnswer(inv -> createTestFlightVm(inv.getArgument(0)));

            wave3Service.authorizeFlight("flight-123");

            assertThat(testFlight.getStatus()).isEqualTo(FlightStatus.AUTHORIZED);
            assertThat(testFlight.getOperationalIntentState()).isEqualTo(OperationalIntentState.ACCEPTED);
            assertThat(testFlight.getAuthorizationUuid())
                    .matches("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$");
            assertThat(testFlight.getActivationDeadline()).isNotNull();
        }

        @Test
        @DisplayName("Rejects takeoff activation when authorization deadline has expired")
        void startFlight_expiredActivationDeadline_throwsBadRequestException() {
            testFlight.setStatus(FlightStatus.AUTHORIZED);
            testFlight.setAuthorizationStatus(FlightAuthorizationStatus.APPROVED);
            testFlight.setOperationalIntentState(OperationalIntentState.ACCEPTED);
            testFlight.setActivationDeadline(ZonedDateTime.now().minusMinutes(5));

            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));

            assertThatThrownBy(() -> wave3Service.startFlight("flight-123"))
                    .isInstanceOf(BadRequestException.class)
                    .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                    .isEqualTo(MessageCode.FLIGHT_AUTHORIZATION_EXPIRED);
        }

        @Test
        @DisplayName("Blocks takeoff activation when live departure weather is NO_GO without override")
        void startFlight_liveWeatherNoGo_throwsBadRequestException() {
            testFlight.setStatus(FlightStatus.AUTHORIZED);
            testFlight.setAuthorizationStatus(FlightAuthorizationStatus.APPROVED);
            testFlight.setOperationalIntentState(OperationalIntentState.ACCEPTED);
            testFlight.setActivationDeadline(ZonedDateTime.now().plusMinutes(15));
            testFlight.setSpecialOperation(false);
            testFlight.setFeasibilityOverride(null);

            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));
            when(weatherFeedReader.getWeatherGoNoGo("hub-dep"))
                    .thenReturn(DegradedData.live(new WeatherGoNoGoSnapshot(
                            "hub-dep", "Dep Hub", "NO_GO", 18.0, 24.0, 90, 2000.0, "IFR", "VVTS", "METAR",
                            List.of("High wind"))));

            assertThatThrownBy(() -> wave3Service.startFlight("flight-123"))
                    .isInstanceOf(BadRequestException.class)
                    .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                    .isEqualTo(MessageCode.FLIGHT_ACTIVATION_WEATHER_BLOCKED);
        }

        @Test
        @DisplayName("Confirms activation on startFlight and records ACTIVATED state and audit timestamp")
        void startFlight_validAcceptedFlight_setsActivatedAndConfirmationAudit() {
            testFlight.setStatus(FlightStatus.AUTHORIZED);
            testFlight.setAuthorizationStatus(FlightAuthorizationStatus.APPROVED);
            testFlight.setOperationalIntentState(OperationalIntentState.ACCEPTED);
            testFlight.setActivationDeadline(ZonedDateTime.now().plusMinutes(15));
            testFlight.setPlannedRoute(com.utm.flightops.flight.domain.model.GeoJsonLineString.of(
                    List.of(List.of(106.70, 10.77, 80.0), List.of(106.73, 10.78, 80.0))));

            when(flightRepository.findById("flight-123")).thenReturn(Optional.of(testFlight));
            when(airspaceClientService.checkPath(any(), any(), any(), any()))
                    .thenReturn(new AirspacePathCheckResultVm(true, List.of()));
            when(trajectory4DChecker.checkTrajectory4D(any()))
                    .thenReturn(Optional.of(new TrajectoryDeconflictionResult(true, 0, List.of(), "Clear")));
            when(weatherFeedReader.getWeatherGoNoGo("hub-dep"))
                    .thenReturn(DegradedData.unavailable("weather-ais-redis"));
            when(droneClientService.getDroneById("drone-123")).thenReturn(Optional.empty());
            when(flightRepository.saveAndFlush(any(Flight.class))).thenAnswer(inv -> inv.getArgument(0));
            when(flightMapper.toVm(any(Flight.class))).thenAnswer(inv -> createTestFlightVm(inv.getArgument(0)));

            wave3Service.startFlight("flight-123");

            assertThat(testFlight.getStatus()).isEqualTo(FlightStatus.ACTIVE);
            assertThat(testFlight.getOperationalIntentState()).isEqualTo(OperationalIntentState.ACTIVATED);
            assertThat(testFlight.getActivationConfirmedAt()).isNotNull();
            assertThat(testFlight.getActivationConfirmedBy()).isNotBlank();
        }

        @Test
        @DisplayName("Supports comma-separated status query active,diverted and blocks SAIL_CERTIFIED takeoff")
        void getFlightsCommaStatusAndCertifiedSailGate() {
            when(flightRepository.findAll(any(Specification.class), any(Pageable.class)))
                    .thenReturn(new PageImpl<>(List.of(testFlight)));
            when(flightMapper.toVmList(List.of(testFlight))).thenReturn(List.of(createTestFlightVm(testFlight)));

            FlightListVm list = flightService.getFlights("active,diverted", null, null, null, 10, 0);

            assertThat(list.total()).isEqualTo(1);

            Flight certifiedFlight = Flight.builder()
                    .id("flt-cert-gate")
                    .droneId("drone-cert")
                    .departureHubId("hub-dep")
                    .arrivalHubId("hub-arr")
                    .status(FlightStatus.AUTHORIZED)
                    .authorizationStatus(FlightAuthorizationStatus.APPROVED)
                    .operationalIntentState(OperationalIntentState.ACCEPTED)
                    .activationDeadline(ZonedDateTime.now().plusMinutes(15))
                    .sailLevel(SailLevel.CERTIFIED)
                    .operationCategory(OperationCategory.CERTIFIED)
                    .finalGrc(8)
                    .build();

            when(flightRepository.findById("flt-cert-gate")).thenReturn(Optional.of(certifiedFlight));

            assertThatThrownBy(() -> flightService.startFlight("flt-cert-gate"))
                    .isInstanceOf(BadRequestException.class)
                    .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                    .isEqualTo(MessageCode.FLIGHT_SORA_CERTIFIED_REQUIRED);
        }

        @Test
        @DisplayName("returnToHome with explicit backtrack corridor inserts two-phase TOD slant descent before final pad drop")
        void returnToHome_explicitBacktrackCorridor_insertsTodSlantDescent() {
            Flight activeFlight = Flight.builder()
                    .id("flt-rth-tod")
                    .flightNumber("FL-RTH-TOD")
                    .droneId("drone-1")
                    .departureHubId("hub-dep")
                    .arrivalHubId("hub-arr")
                    .cruisingAltitudeM(100.0)
                    .status(FlightStatus.ACTIVE)
                    .build();
            when(flightRepository.findById("flt-rth-tod")).thenReturn(Optional.of(activeFlight));
            when(flightRepository.saveAndFlush(any(Flight.class))).thenAnswer(inv -> inv.getArgument(0));
            when(flightMapper.toVm(any(Flight.class))).thenAnswer(inv -> createTestFlightVm(inv.getArgument(0)));

            List<List<Double>> backtrackCorridor = List.of(
                    List.of(106.7120, 10.7700, 100.0),
                    List.of(106.7000, 10.7700, 100.0));

            flightService.returnToHome("flt-rth-tod", "Backtrack RTH", backtrackCorridor);

            assertThat(activeFlight.getContingencyRoute()).isNotNull();
            List<List<Double>> coords = activeFlight.getContingencyRoute().coordinates();
            assertThat(coords).hasSize(4);
            // Point 0: start at 100m, Point 1: TOD strictly between start and home at 100m,
            // Point 2: 20m clearance over home pad, Point 3: 0m touchdown over home pad.
            assertThat(coords.get(1).get(0)).isGreaterThan(106.7005).isLessThan(106.7115);
            assertThat(coords.get(1).get(2)).isEqualTo(100.0);
            assertThat(coords.get(2).get(0)).isEqualTo(106.7000);
            assertThat(coords.get(2).get(2)).isEqualTo(20.0);
            assertThat(coords.get(3).get(2)).isEqualTo(0.0);
        }

        @Test
        @DisplayName("returnToHome without explicit corridor backtracks along multi-waypoint plannedRoute and descends along TOC slant")
        void returnToHome_withoutExplicitCorridor_backtracksPlannedRoute() {
            var telemetryClient = org.mockito.Mockito.mock(com.utm.flightops.flight.infrastructure.client.TelemetryClientService.class);
            FlightServiceImpl rthService = FlightServiceTestAssembler.flightBuilder(
                            flightRepository, flightMapper, droneClientService, hubClientService)
                    .telemetryClient(telemetryClient)
                    .build();

            // L-shaped detour route around a central no-fly zone:
            // Dep (106.700, 10.770) -> TOC (106.703, 10.770, 120m) -> WP2 (106.712, 10.770, 120m) -> Arr (106.712, 10.782)
            Flight activeFlight = Flight.builder()
                    .id("flt-rth-backtrack")
                    .flightNumber("FL-RTH-BT")
                    .droneId("drone-1")
                    .departureHubId("hub-dep")
                    .arrivalHubId("hub-arr")
                    .cruisingAltitudeM(120.0)
                    .status(FlightStatus.ACTIVE)
                    .plannedRoute(com.utm.flightops.flight.domain.model.GeoJsonLineString.of(List.of(
                            List.of(106.7000, 10.7700, 0.0),
                            List.of(106.7000, 10.7700, 20.0),
                            List.of(106.7030, 10.7700, 120.0),
                            List.of(106.7120, 10.7700, 120.0),
                            List.of(106.7120, 10.7790, 120.0),
                            List.of(106.7120, 10.7820, 20.0),
                            List.of(106.7120, 10.7820, 0.0))))
                    .build();
            when(flightRepository.findById("flt-rth-backtrack")).thenReturn(Optional.of(activeFlight));
            when(hubClientService.getHubById("hub-dep")).thenReturn(Optional.of(
                    new HubBriefVm("hub-dep", "HUB-DEP", "Departure",
                            new com.utm.flightops.flight.api.viewmodel.flight.LocationVm(10.7700, 106.7000), 10.0, 10)));
            when(telemetryClient.getLatestFlightTelemetry("flt-rth-backtrack")).thenReturn(Optional.of(
                    new com.utm.flightops.flight.api.viewmodel.client.TelemetryBriefVm(
                            10.7760, 106.7120, 120.0, 20.0, 0.0, 85.0, ZonedDateTime.now(),
                            "AUTONOMOUS", 0.0, 120.0, "simulation")));
            when(flightRepository.saveAndFlush(any(Flight.class))).thenAnswer(inv -> inv.getArgument(0));
            when(flightMapper.toVm(any(Flight.class))).thenAnswer(inv -> createTestFlightVm(inv.getArgument(0)));

            rthService.returnToHome("flt-rth-backtrack", "Operator RTL", null);

            assertThat(activeFlight.getContingencyRoute()).isNotNull();
            List<List<Double>> coords = activeFlight.getContingencyRoute().coordinates();
            // Expected backtrack corridor: cur -> WP2 (detour corner) -> TOC -> Dep(20m) -> Dep(0m)
            assertThat(coords).hasSize(5);
            assertThat(coords.get(0)).containsExactly(106.7120, 10.7760, 120.0);
            assertThat(coords.get(1)).containsExactly(106.7120, 10.7700, 120.0);
            assertThat(coords.get(2)).containsExactly(106.7030, 10.7700, 120.0);
            assertThat(coords.get(3)).containsExactly(106.7000, 10.7700, 20.0);
            assertThat(coords.get(4)).containsExactly(106.7000, 10.7700, 0.0);
        }

        @Test
        @DisplayName("buildBacktrackRthCorridor right past TOC descends directly from TOC along plannedRoute slant without 0.38 overshoot")
        void buildBacktrackRthCorridor_justPastToc_descendsDirectlyAlongPlannedTocSlant() {
            List<List<Double>> planned = List.of(
                    List.of(106.7009, 10.7769, 0.0),
                    List.of(106.7009, 10.7769, 20.0),
                    List.of(106.7032159, 10.7761416, 100.0),
                    List.of(106.720529, 10.770472, 100.0),
                    List.of(106.771, 10.849, 20.0),
                    List.of(106.771, 10.849, 0.0));

            var result = new FlightContingencyCalculator().buildBacktrackRthCorridor(
                    planned, 10.7760925, 106.7033512, 100.0, 100.0, 10.7769, 106.7009);

            assertThat(result.backtracked()).isTrue();
            List<List<Double>> coords = result.coordinates();
            assertThat(coords).hasSize(4);
            assertThat(coords.get(0)).containsExactly(106.7033512, 10.7760925, 100.0);
            assertThat(coords.get(1)).containsExactly(106.7032159, 10.7761416, 100.0);
            assertThat(coords.get(2)).containsExactly(106.7009, 10.7769, 20.0);
            assertThat(coords.get(3)).containsExactly(106.7009, 10.7769, 0.0);
        }

        @Test
        @DisplayName("executeReturnToHome validates dynamic airspace, physics battery, and 4D separation, then dispatches exact backtrack waypoints")
        void executeReturnToHome_clearBacktrack_validatesAndDispatchesWaypoints() {
            var airspaceClient = org.mockito.Mockito.mock(com.utm.flightops.flight.infrastructure.client.AirspaceClientService.class);
            var telemetryClient = org.mockito.Mockito.mock(com.utm.flightops.flight.infrastructure.client.TelemetryClientService.class);
            var trajectoryChecker = org.mockito.Mockito.mock(LocalTrajectory4DChecker.class);
            FlightServiceImpl rthService = FlightServiceTestAssembler.flightBuilder(
                            flightRepository, flightMapper, droneClientService, hubClientService)
                    .airspaceClient(airspaceClient)
                    .telemetryClient(telemetryClient)
                    .trajectoryChecker(trajectoryChecker)
                    .build();

            Flight activeFlight = Flight.builder()
                    .id("flt-orch-rth")
                    .flightNumber("FL-ORCH-RTH")
                    .droneId("drone-orch-1")
                    .departureHubId("hub-dep")
                    .arrivalHubId("hub-arr")
                    .cruisingAltitudeM(120.0)
                    .lostC2LinkProcedure(com.utm.flightops.flight.domain.model.LostC2LinkProcedure.RETURN_TO_HOME)
                    .status(FlightStatus.ACTIVE)
                    .plannedRoute(com.utm.flightops.flight.domain.model.GeoJsonLineString.of(List.of(
                            List.of(106.7000, 10.7700, 0.0),
                            List.of(106.7000, 10.7700, 20.0),
                            List.of(106.7030, 10.7700, 120.0),
                            List.of(106.7120, 10.7700, 120.0),
                            List.of(106.7120, 10.7820, 20.0),
                            List.of(106.7120, 10.7820, 0.0))))
                    .build();
            when(flightRepository.findById("flt-orch-rth")).thenReturn(Optional.of(activeFlight));
            when(hubClientService.getHubById("hub-dep")).thenReturn(Optional.of(
                    new HubBriefVm("hub-dep", "HUB-DEP", "Departure Hub",
                            new com.utm.flightops.flight.api.viewmodel.flight.LocationVm(10.7700, 106.7000), 10.0, 10)));
            when(telemetryClient.getLatestFlightTelemetry("flt-orch-rth")).thenReturn(Optional.of(
                    new com.utm.flightops.flight.api.viewmodel.client.TelemetryBriefVm(
                            10.7760, 106.7120, 120.0, 15.0, 0.0, 82.0, ZonedDateTime.now(),
                            "AUTONOMOUS", 0.0, 120.0, "simulation")));
            when(airspaceClient.checkPath(any(), any(), any(), any()))
                    .thenReturn(new com.utm.flightops.flight.api.viewmodel.client.AirspacePathCheckResultVm(true, List.of()));
            when(trajectoryChecker.checkCorridor4D(eq(activeFlight), any(), any(), any(), any()))
                    .thenReturn(Optional.of(new TrajectoryDeconflictionResult(
                            true, 1, List.of(), "Clear")));
            when(droneClientService.dispatchDroneCommand(eq("drone-orch-1"), eq("rtl"), eq("flt-orch-rth"), any()))
                    .thenReturn(true);
            when(flightRepository.saveAndFlush(any(Flight.class))).thenAnswer(inv -> inv.getArgument(0));
            when(flightMapper.toVm(any(Flight.class))).thenAnswer(inv -> createTestFlightVm(inv.getArgument(0)));

            var result = rthService.executeReturnToHome("flt-orch-rth",
                    new com.utm.flightops.flight.api.viewmodel.flight.FlightRthPostVm("Operator requested return", true));

            assertThat(result.executedAction()).isEqualTo("rth");
            assertThat(result.routeMode()).isEqualTo("backtrack");
            assertThat(result.airspaceVerified()).isTrue();
            assertThat(result.trajectoryDeconflicted()).isTrue();
            assertThat(result.altitudeOffsetM()).isEqualTo(0.0);
            assertThat(result.energyMarginPct()).isGreaterThan(50.0);
            assertThat(result.commandDispatched()).isTrue();
            assertThat(result.summaryMessage().code()).isEqualTo("CONTINGENCY_RTH_BACKTRACK");

            var payloadCaptor = org.mockito.ArgumentCaptor.forClass(String.class);
            verify(droneClientService).dispatchDroneCommand(
                    eq("drone-orch-1"), eq("rtl"), eq("flt-orch-rth"), payloadCaptor.capture());
            assertThat(payloadCaptor.getValue())
                    .contains("\"source\":\"flight-rth\"")
                    .contains("\"rthMode\":\"BACKTRACK\"")
                    .contains("\"waypoints\":[");
        }

        @Test
        @DisplayName("executeReturnToHome applies +20m vertical offset when head-on 4D conflict exists on backtrack corridor")
        void executeReturnToHome_headOn4DConflict_appliesVerticalSeparationOffset() {
            var airspaceClient = org.mockito.Mockito.mock(com.utm.flightops.flight.infrastructure.client.AirspaceClientService.class);
            var telemetryClient = org.mockito.Mockito.mock(com.utm.flightops.flight.infrastructure.client.TelemetryClientService.class);
            var trajectoryChecker = org.mockito.Mockito.mock(LocalTrajectory4DChecker.class);
            FlightServiceImpl rthService = FlightServiceTestAssembler.flightBuilder(
                            flightRepository, flightMapper, droneClientService, hubClientService)
                    .airspaceClient(airspaceClient)
                    .telemetryClient(telemetryClient)
                    .trajectoryChecker(trajectoryChecker)
                    .build();

            Flight activeFlight = Flight.builder()
                    .id("flt-orch-sep")
                    .flightNumber("FL-ORCH-SEP")
                    .droneId("drone-orch-2")
                    .departureHubId("hub-dep")
                    .arrivalHubId("hub-arr")
                    .cruisingAltitudeM(100.0)
                    .status(FlightStatus.ACTIVE)
                    .plannedRoute(com.utm.flightops.flight.domain.model.GeoJsonLineString.of(List.of(
                            List.of(106.7000, 10.7700, 0.0),
                            List.of(106.7000, 10.7700, 20.0),
                            List.of(106.7030, 10.7700, 100.0),
                            List.of(106.7120, 10.7700, 100.0),
                            List.of(106.7120, 10.7800, 0.0))))
                    .build();
            when(flightRepository.findById("flt-orch-sep")).thenReturn(Optional.of(activeFlight));
            when(hubClientService.getHubById("hub-dep")).thenReturn(Optional.of(
                    new HubBriefVm("hub-dep", "HUB-DEP", "Departure Hub",
                            new com.utm.flightops.flight.api.viewmodel.flight.LocationVm(10.7700, 106.7000), 10.0, 10)));
            when(telemetryClient.getLatestFlightTelemetry("flt-orch-sep")).thenReturn(Optional.of(
                    new com.utm.flightops.flight.api.viewmodel.client.TelemetryBriefVm(
                            10.7750, 106.7120, 100.0, 15.0, 0.0, 85.0, ZonedDateTime.now(),
                            "AUTONOMOUS", 0.0, 100.0, "simulation")));
            when(airspaceClient.checkPath(any(), any(), any(), any()))
                    .thenReturn(new com.utm.flightops.flight.api.viewmodel.client.AirspacePathCheckResultVm(true, List.of()));
            when(trajectoryChecker.checkCorridor4D(eq(activeFlight), any(), any(), any(), any()))
                    .thenReturn(Optional.of(new TrajectoryDeconflictionResult(
                            false, 1, List.of(java.util.Map.of("conflictFlightId", "flt-other")), "Head-on conflict")))
                    .thenReturn(Optional.of(new TrajectoryDeconflictionResult(
                            true, 1, List.of(), "Clear at +20m")));
            when(droneClientService.dispatchDroneCommand(eq("drone-orch-2"), eq("rtl"), eq("flt-orch-sep"), any()))
                    .thenReturn(true);
            when(flightRepository.saveAndFlush(any(Flight.class))).thenAnswer(inv -> inv.getArgument(0));
            when(flightMapper.toVm(any(Flight.class))).thenAnswer(inv -> createTestFlightVm(inv.getArgument(0)));

            var result = rthService.executeReturnToHome("flt-orch-sep",
                    new com.utm.flightops.flight.api.viewmodel.flight.FlightRthPostVm("Traffic return", true));

            assertThat(result.executedAction()).isEqualTo("rth");
            assertThat(result.trajectoryDeconflicted()).isTrue();
            assertThat(result.altitudeOffsetM()).isEqualTo(20.0);
            assertThat(result.summaryMessage().code()).isEqualTo("CONTINGENCY_RTH_BACKTRACK_DECONFLICTED");
            assertThat(activeFlight.getContingencyRoute().coordinates().get(1).get(2)).isEqualTo(120.0);
            assertThat(activeFlight.getContingencyRoute().coordinates().getLast().get(2)).isEqualTo(0.0);
        }

        @Test
        @DisplayName("executeReturnToHome falls back to safe alternate vertiport DIVERT when dynamic airspace blocks RTH")
        void executeReturnToHome_dynamicAirspaceBlocksRth_fallsBackToSafeDivert() {
            var airspaceClient = org.mockito.Mockito.mock(com.utm.flightops.flight.infrastructure.client.AirspaceClientService.class);
            var telemetryClient = org.mockito.Mockito.mock(com.utm.flightops.flight.infrastructure.client.TelemetryClientService.class);
            var trajectoryChecker = org.mockito.Mockito.mock(LocalTrajectory4DChecker.class);
            FlightServiceImpl rthService = FlightServiceTestAssembler.flightBuilder(
                            flightRepository, flightMapper, droneClientService, hubClientService)
                    .airspaceClient(airspaceClient)
                    .telemetryClient(telemetryClient)
                    .trajectoryChecker(trajectoryChecker)
                    .build();

            Flight activeFlight = Flight.builder()
                    .id("flt-orch-divert")
                    .flightNumber("FL-ORCH-DIV")
                    .droneId("drone-orch-3")
                    .departureHubId("hub-dep")
                    .arrivalHubId("hub-arr")
                    .cruisingAltitudeM(100.0)
                    .status(FlightStatus.ACTIVE)
                    .plannedRoute(com.utm.flightops.flight.domain.model.GeoJsonLineString.of(List.of(
                            List.of(106.7000, 10.7700, 0.0),
                            List.of(106.7000, 10.7700, 20.0),
                            List.of(106.7030, 10.7700, 100.0),
                            List.of(106.7120, 10.7700, 100.0),
                            List.of(106.7120, 10.7800, 0.0))))
                    .build();
            HubBriefVm depHub = new HubBriefVm("hub-dep", "HUB-DEP", "Departure Hub",
                    new com.utm.flightops.flight.api.viewmodel.flight.LocationVm(10.7700, 106.7000), 10.0, 10, "active", false, true);
            HubBriefVm altHub = new HubBriefVm("hub-alt", "HUB-ALT", "Alternate Vertiport",
                    new com.utm.flightops.flight.api.viewmodel.flight.LocationVm(10.7760, 106.7180), 12.0, 10, "active", false, true);

            var blockedAirspace = new com.utm.flightops.flight.api.viewmodel.client.AirspacePathCheckResultVm(
                    false,
                    List.of(new com.utm.flightops.flight.api.viewmodel.client.AirspacePathCheckResultVm.AirspacePathViolationVm(
                            "z-dyn", "Dynamic Rescue Zone", "emergency_exclusion", "Active heli rescue",
                            "prohibited", "emergency", "AGL", "critical")));
            var clearAirspace = new com.utm.flightops.flight.api.viewmodel.client.AirspacePathCheckResultVm(true, List.of());

            when(flightRepository.findById("flt-orch-divert")).thenReturn(Optional.of(activeFlight));
            when(hubClientService.getHubById("hub-dep")).thenReturn(Optional.of(depHub));
            when(hubClientService.getActiveHubs()).thenReturn(List.of(depHub, altHub));
            when(flightRepository.countByArrivalHubIdAndStatusIn(eq("hub-alt"), any())).thenReturn(1L);
            when(telemetryClient.getLatestFlightTelemetry("flt-orch-divert")).thenReturn(Optional.of(
                    new com.utm.flightops.flight.api.viewmodel.client.TelemetryBriefVm(
                            10.7750, 106.7120, 100.0, 15.0, 0.0, 75.0, ZonedDateTime.now(),
                            "AUTONOMOUS", 0.0, 100.0, "simulation")));
            when(airspaceClient.checkPath(any(), any(), any(), any()))
                    .thenReturn(blockedAirspace)
                    .thenReturn(blockedAirspace)
                    .thenReturn(clearAirspace);
            when(trajectoryChecker.checkCorridor4D(eq(activeFlight), any(), any(), any(), any()))
                    .thenReturn(Optional.of(new TrajectoryDeconflictionResult(
                            true, 0, List.of(), "Clear")));
            when(droneClientService.dispatchDroneCommand(eq("drone-orch-3"), eq("goto"), eq("flt-orch-divert"), any()))
                    .thenReturn(true);
            when(flightRepository.saveAndFlush(any(Flight.class))).thenAnswer(inv -> inv.getArgument(0));
            when(flightMapper.toVm(any(Flight.class))).thenAnswer(inv -> createTestFlightVm(inv.getArgument(0)));

            var result = rthService.executeReturnToHome("flt-orch-divert",
                    new com.utm.flightops.flight.api.viewmodel.flight.FlightRthPostVm("Dynamic airspace closure", true));

            assertThat(result.executedAction()).isEqualTo("divert");
            assertThat(result.targetHubId()).isEqualTo("hub-alt");
            assertThat(result.targetHubCode()).isEqualTo("HUB-ALT");
            assertThat(result.airspaceVerified()).isTrue();
            assertThat(result.summaryMessage().code()).isEqualTo("CONTINGENCY_RTH_FALLBACK_DIVERT_AIRSPACE");
            assertThat(activeFlight.getArrivalHubId()).isEqualTo("hub-alt");
            verify(droneClientService).dispatchDroneCommand(eq("drone-orch-3"), eq("goto"), eq("flt-orch-divert"), any());
        }

        @Test
        @DisplayName("executeReturnToHome falls back to controlled LAND when battery is too low for departure or alternate hubs")
        void executeReturnToHome_lowBatteryNoReachableHub_fallsBackToImmediateLand() {
            var airspaceClient = org.mockito.Mockito.mock(AirspaceClientService.class);
            var telemetryClient = org.mockito.Mockito.mock(com.utm.flightops.flight.infrastructure.client.TelemetryClientService.class);
            FlightServiceImpl rthService = FlightServiceTestAssembler.flightBuilder(
                            flightRepository, flightMapper, droneClientService, hubClientService)
                    .airspaceClient(airspaceClient)
                    .telemetryClient(telemetryClient)
                    .build();

            Flight activeFlight = Flight.builder()
                    .id("flt-orch-land")
                    .flightNumber("FL-ORCH-LAND")
                    .droneId("drone-orch-4")
                    .departureHubId("hub-dep")
                    .arrivalHubId("hub-arr")
                    .cruisingAltitudeM(100.0)
                    .status(FlightStatus.ACTIVE)
                    .plannedRoute(com.utm.flightops.flight.domain.model.GeoJsonLineString.of(List.of(
                            List.of(106.7000, 10.7700, 0.0),
                            List.of(106.7000, 10.7700, 20.0),
                            List.of(106.7500, 10.8200, 100.0),
                            List.of(106.8500, 10.9200, 0.0))))
                    .build();
            HubBriefVm depHub = new HubBriefVm("hub-dep", "HUB-DEP", "Departure Hub",
                    new LocationVm(10.7700, 106.7000), 10.0, 10, "active", false, true);

            when(flightRepository.findById("flt-orch-land")).thenReturn(Optional.of(activeFlight));
            when(hubClientService.getHubById("hub-dep")).thenReturn(Optional.of(depHub));
            when(hubClientService.getActiveHubs()).thenReturn(List.of(depHub));
            when(telemetryClient.getLatestFlightTelemetry("flt-orch-land")).thenReturn(Optional.of(
                    new com.utm.flightops.flight.api.viewmodel.client.TelemetryBriefVm(
                            10.8800, 106.8200, 100.0, 15.0, 0.0, 11.0, ZonedDateTime.now(),
                            "AUTONOMOUS", 0.0, 100.0, "simulation")));
            when(airspaceClient.checkPath(any(), any(), any(), any()))
                    .thenReturn(new AirspacePathCheckResultVm(true, List.of()));
            when(droneClientService.dispatchDroneCommand(eq("drone-orch-4"), eq("land"), eq("flt-orch-land"), any()))
                    .thenReturn(true);
            when(flightRepository.saveAndFlush(any(Flight.class))).thenAnswer(inv -> inv.getArgument(0));
            when(flightMapper.toVm(any(Flight.class))).thenAnswer(inv -> createTestFlightVm(inv.getArgument(0)));

            var result = rthService.executeReturnToHome("flt-orch-land",
                    new com.utm.flightops.flight.api.viewmodel.flight.FlightRthPostVm("Low battery", true));

            assertThat(result.executedAction()).isEqualTo("land");
            assertThat(result.routeMode()).isEqualTo("land");
            assertThat(result.summaryMessage().code()).isEqualTo("CONTINGENCY_RTH_FALLBACK_LAND");
            verify(droneClientService).dispatchDroneCommand(eq("drone-orch-4"), eq("land"), eq("flt-orch-land"), any());
        }

        @Test
        @DisplayName("executeDivert rejects diversion corridor blocked by prohibited airspace")
        void executeDivert_airspaceViolation_throwsBadRequestException() {
            var airspaceClient = org.mockito.Mockito.mock(AirspaceClientService.class);
            var telemetryClient = org.mockito.Mockito.mock(com.utm.flightops.flight.infrastructure.client.TelemetryClientService.class);
            FlightServiceImpl divertService = FlightServiceTestAssembler.flightBuilder(
                            flightRepository, flightMapper, droneClientService, hubClientService)
                    .airspaceClient(airspaceClient)
                    .telemetryClient(telemetryClient)
                    .build();

            Flight activeFlight = Flight.builder()
                    .id("flt-div-nfz")
                    .flightNumber("FL-DIV-NFZ")
                    .droneId("drone-orch-5")
                    .departureHubId("hub-dep")
                    .arrivalHubId("hub-arr")
                    .cruisingAltitudeM(100.0)
                    .status(FlightStatus.ACTIVE)
                    .build();
            HubBriefVm targetHub = new HubBriefVm("hub-nfz", "HUB-NFZ", "Blocked Hub",
                    new LocationVm(10.7800, 106.7200), 10.0, 10, "active", false, true);

            when(flightRepository.findById("flt-div-nfz")).thenReturn(Optional.of(activeFlight));
            when(hubClientService.getHubById("hub-nfz")).thenReturn(Optional.of(targetHub));
            when(telemetryClient.getLatestFlightTelemetry("flt-div-nfz")).thenReturn(Optional.of(
                    new com.utm.flightops.flight.api.viewmodel.client.TelemetryBriefVm(
                            10.7700, 106.7000, 100.0, 15.0, 0.0, 80.0, ZonedDateTime.now(),
                            "AUTONOMOUS", 0.0, 100.0, "simulation")));
            when(airspaceClient.checkPath(any(), any(), any(), any()))
                    .thenReturn(new AirspacePathCheckResultVm(false, List.of(
                            new AirspacePathCheckResultVm.AirspacePathViolationVm(
                                    "z-1", "Independence Palace NFZ", "prohibited", "Prohibited zone",
                                    "prohibited", "sensitive", "AGL", "critical"))));

            assertThatThrownBy(() -> divertService.executeDivert(
                    "flt-div-nfz",
                    new com.utm.flightops.flight.api.viewmodel.flight.FlightDivertPostVm("hub-nfz", "Weather avoid")))
                    .isInstanceOf(BadRequestException.class);
            verify(droneClientService, never()).dispatchDroneCommand(any(), any(), any(), any());
        }
    }

    private FlightVm createTestFlightVm(Flight flight) {
        return new FlightVm(
                flight.getId(),
                flight.getFlightNumber(),
                flight.getDroneId(),
                flight.getDepartureHubId(),
                flight.getArrivalHubId(),
                flight.getPilotId(),
                flight.getScheduledDeparture(),
                flight.getScheduledArrival(),
                flight.getActualDeparture(),
                flight.getActualArrival(),
                flight.getCruisingAltitudeM(),
                flight.getExecutionId(),
                null,
                null,
                flight.getAuthorizationStatus(),
                flight.getConformanceStatus(),
                flight.getStatus(),
                flight.getFeasibilityVerdict(),
                flight.getFeasibilityOverride(),
                flight.getNotes(),
                flight.getCreatedOn(),
                flight.getCreatedBy(),
                flight.getLastModifiedOn(),
                flight.getLastModifiedBy());
    }
}
