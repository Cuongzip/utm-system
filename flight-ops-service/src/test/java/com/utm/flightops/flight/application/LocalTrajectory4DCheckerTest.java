package com.utm.flightops.flight.application;

import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.domain.model.GeoJsonLineString;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightRepository;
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
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: LocalTrajectory4DChecker")
class LocalTrajectory4DCheckerTest {

    @Mock
    private FlightRepository flightRepository;

    @InjectMocks
    private LocalTrajectory4DChecker checker;

    @Test
    @DisplayName("Should detect blocking 4D separation conflict when two flights cross at same altitude and time")
    void checkTrajectory4D_headOnSameAltitudeAndWindow_returnsBlockingConflict() {
        ZonedDateTime start = ZonedDateTime.parse("2026-12-13T10:00:00Z");
        ZonedDateTime end = start.plusMinutes(10);

        Flight candidate = Flight.builder()
                .id("flight-a")
                .flightNumber("FL-A")
                .status(FlightStatus.SCHEDULED)
                .priority(10)
                .scheduledDeparture(start)
                .scheduledArrival(end)
                .cruisingAltitudeM(100.0)
                .plannedRoute(GeoJsonLineString.of(List.of(
                        List.of(106.7000, 10.7700, 100.0),
                        List.of(106.7100, 10.7700, 100.0))))
                .build();

        Flight peer = Flight.builder()
                .id("flight-b")
                .flightNumber("FL-B")
                .status(FlightStatus.AUTHORIZED)
                .priority(10)
                .scheduledDeparture(start)
                .scheduledArrival(end)
                .cruisingAltitudeM(100.0)
                .plannedRoute(GeoJsonLineString.of(List.of(
                        List.of(106.7100, 10.7700, 100.0),
                        List.of(106.7000, 10.7700, 100.0))))
                .build();

        when(flightRepository.findByStatusIn(anyCollection())).thenReturn(List.of(candidate, peer));

        Optional<TrajectoryDeconflictionResult> resultOpt = checker.checkTrajectory4D(candidate);

        assertThat(resultOpt).isPresent();
        TrajectoryDeconflictionResult result = resultOpt.get();
        assertThat(result.clear()).isFalse();
        assertThat(result.evaluatedFlightsCount()).isEqualTo(1);
        assertThat(result.conflicts()).hasSize(1);
        assertThat(result.conflicts().getFirst().get("otherFlightId")).isEqualTo("flight-b");
        assertThat(result.recommendation()).contains("FL-B");
    }

    @Test
    @DisplayName("Should return clear when vertical separation exceeds threshold")
    void checkTrajectory4D_separatedVerticallyBy50m_returnsClear() {
        ZonedDateTime start = ZonedDateTime.parse("2026-12-13T10:00:00Z");
        ZonedDateTime end = start.plusMinutes(10);

        Flight candidate = Flight.builder()
                .id("flight-a")
                .flightNumber("FL-A")
                .status(FlightStatus.SCHEDULED)
                .scheduledDeparture(start)
                .scheduledArrival(end)
                .cruisingAltitudeM(150.0)
                .plannedRoute(GeoJsonLineString.of(List.of(
                        List.of(106.7000, 10.7700, 150.0),
                        List.of(106.7100, 10.7700, 150.0))))
                .build();

        Flight peer = Flight.builder()
                .id("flight-b")
                .flightNumber("FL-B")
                .status(FlightStatus.ACTIVE)
                .scheduledDeparture(start)
                .scheduledArrival(end)
                .cruisingAltitudeM(100.0)
                .plannedRoute(GeoJsonLineString.of(List.of(
                        List.of(106.7100, 10.7700, 100.0),
                        List.of(106.7000, 10.7700, 100.0))))
                .build();

        when(flightRepository.findByStatusIn(anyCollection())).thenReturn(List.of(peer));

        Optional<TrajectoryDeconflictionResult> resultOpt = checker.checkTrajectory4D(candidate);

        assertThat(resultOpt).isPresent();
        assertThat(resultOpt.get().clear()).isTrue();
        assertThat(resultOpt.get().conflicts()).isEmpty();
    }

    @Test
    @DisplayName("Should preempt lower-priority peer when candidate is a special operation")
    void checkTrajectory4D_specialOperationPreemptsLowerPriority_returnsPreemptedIds() {
        ZonedDateTime start = ZonedDateTime.parse("2026-12-13T10:00:00Z");
        ZonedDateTime end = start.plusMinutes(10);

        Flight emergencyCandidate = Flight.builder()
                .id("flight-emg")
                .flightNumber("FL-EMG")
                .status(FlightStatus.SCHEDULED)
                .specialOperation(true)
                .priority(100)
                .scheduledDeparture(start)
                .scheduledArrival(end)
                .cruisingAltitudeM(100.0)
                .plannedRoute(GeoJsonLineString.of(List.of(
                        List.of(106.7000, 10.7700, 100.0),
                        List.of(106.7100, 10.7700, 100.0))))
                .build();

        Flight commercialPeer = Flight.builder()
                .id("flight-com")
                .flightNumber("FL-COM")
                .status(FlightStatus.SCHEDULED)
                .specialOperation(false)
                .priority(10)
                .scheduledDeparture(start)
                .scheduledArrival(end)
                .cruisingAltitudeM(100.0)
                .plannedRoute(GeoJsonLineString.of(List.of(
                        List.of(106.7100, 10.7700, 100.0),
                        List.of(106.7000, 10.7700, 100.0))))
                .build();

        when(flightRepository.findByStatusIn(anyCollection())).thenReturn(List.of(commercialPeer));

        Optional<TrajectoryDeconflictionResult> resultOpt = checker.checkTrajectory4D(emergencyCandidate);

        assertThat(resultOpt).isPresent();
        assertThat(resultOpt.get().clear()).isTrue();
        assertThat(resultOpt.get().preemptedFlightIds()).containsExactly("flight-com");
    }

    @Test
    @DisplayName("Should evaluate diverted peer against its contingencyRoute instead of plannedRoute")
    void checkTrajectory4D_divertedPeerUsesContingencyRoute_detectsConflictOnContingency() {
        ZonedDateTime start = ZonedDateTime.parse("2026-12-13T10:00:00Z");
        ZonedDateTime end = start.plusMinutes(10);

        Flight candidate = Flight.builder()
                .id("flight-a")
                .flightNumber("FL-A")
                .status(FlightStatus.SCHEDULED)
                .scheduledDeparture(start)
                .scheduledArrival(end)
                .cruisingAltitudeM(90.0)
                .plannedRoute(GeoJsonLineString.of(List.of(
                        List.of(106.7500, 10.8000, 90.0),
                        List.of(106.7600, 10.8000, 90.0))))
                .build();

        Flight divertedPeer = Flight.builder()
                .id("flight-div")
                .flightNumber("FL-DIV")
                .status(FlightStatus.DIVERTED)
                .scheduledDeparture(start)
                .scheduledArrival(end)
                .cruisingAltitudeM(90.0)
                .plannedRoute(GeoJsonLineString.of(List.of(
                        List.of(106.6000, 10.6000, 90.0),
                        List.of(106.6100, 10.6000, 90.0))))
                .contingencyRoute(GeoJsonLineString.of(List.of(
                        List.of(106.7600, 10.8000, 90.0),
                        List.of(106.7500, 10.8000, 90.0))))
                .build();

        when(flightRepository.findByStatusIn(anyCollection())).thenReturn(List.of(divertedPeer));

        Optional<TrajectoryDeconflictionResult> resultOpt = checker.checkTrajectory4D(candidate);

        assertThat(resultOpt).isPresent();
        assertThat(resultOpt.get().clear()).isFalse();
        assertThat(resultOpt.get().conflicts().getFirst().get("otherFlightId")).isEqualTo("flight-div");
    }
}
