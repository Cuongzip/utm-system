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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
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

        when(flightRepository.findStrategic4dCandidates(
                anyCollection(), any(), any(), anyDouble(), anyDouble(), any(), any(), anyDouble(), eq("flight-a")))
                .thenReturn(List.of(candidate, peer));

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

        when(flightRepository.findStrategic4dCandidates(
                anyCollection(), any(), any(), anyDouble(), anyDouble(), any(), any(), anyDouble(), eq("flight-a")))
                .thenReturn(List.of(peer));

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

        when(flightRepository.findStrategic4dCandidates(
                anyCollection(), any(), any(), anyDouble(), anyDouble(), any(), any(), anyDouble(), eq("flight-emg")))
                .thenReturn(List.of(commercialPeer));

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

        when(flightRepository.findStrategic4dCandidates(
                anyCollection(), any(), any(), anyDouble(), anyDouble(), any(), any(), anyDouble(), eq("flight-a")))
                .thenReturn(List.of(divertedPeer));

        Optional<TrajectoryDeconflictionResult> resultOpt = checker.checkTrajectory4D(candidate);

        assertThat(resultOpt).isPresent();
        assertThat(resultOpt.get().clear()).isFalse();
        assertThat(resultOpt.get().conflicts().getFirst().get("otherFlightId")).isEqualTo("flight-div");
    }

    @Test
    @DisplayName("Should bypass longitude SQL filter near polar latitudes and antimeridian")
    void checkTrajectory4D_polarAndAntimeridian_bypassesLongitudeFilter() {
        ZonedDateTime start = ZonedDateTime.parse("2026-12-13T10:00:00Z");
        ZonedDateTime end = start.plusMinutes(10);
        Flight polar = Flight.builder()
                .id("flight-polar")
                .scheduledDeparture(start)
                .scheduledArrival(end)
                .plannedRoute(GeoJsonLineString.of(List.of(
                        List.of(10.0, 89.2, 80.0), List.of(10.5, 89.3, 80.0))))
                .build();
        Flight antimeridian = Flight.builder()
                .id("flight-am")
                .scheduledDeparture(start)
                .scheduledArrival(end)
                .plannedRoute(GeoJsonLineString.of(List.of(
                        List.of(179.999, 10.0, 80.0), List.of(-179.999, 10.0, 80.0))))
                .build();
        when(flightRepository.findStrategic4dCandidates(
                anyCollection(), any(), any(), anyDouble(), anyDouble(), any(), any(), anyDouble(), any()))
                .thenReturn(List.of());

        checker.checkTrajectory4D(polar);
        checker.checkTrajectory4D(antimeridian);

        verify(flightRepository).findStrategic4dCandidates(
                anyCollection(), eq(start.minusMinutes(15)), eq(end.plusMinutes(30)),
                anyDouble(), anyDouble(), isNull(), isNull(),
                eq(Trajectory4DCheckSupport.MAX_INDEXED_PEER_CORRIDOR_M), eq("flight-polar"));
        verify(flightRepository).findStrategic4dCandidates(
                anyCollection(), eq(start.minusMinutes(15)), eq(end.plusMinutes(30)),
                anyDouble(), anyDouble(), isNull(), isNull(),
                eq(Trajectory4DCheckSupport.MAX_INDEXED_PEER_CORRIDOR_M), eq("flight-am"));
    }

    @Test
    @DisplayName("Should maintain Flight route bounding box across planned and contingency route updates")
    void flightRouteBounds_tracksPlannedAndContingencyUnionAndClearsWhenEmpty() {
        Flight flight = new Flight();
        flight.setPlannedRoute(GeoJsonLineString.of(List.of(
                List.of(106.70, 10.77, 60.0), List.of(106.72, 10.79, 60.0))));
        assertThat(flight.getRouteMinLat()).isEqualTo(10.77);
        assertThat(flight.getRouteMaxLat()).isEqualTo(10.79);
        assertThat(flight.getRouteMinLon()).isEqualTo(106.70);
        assertThat(flight.getRouteMaxLon()).isEqualTo(106.72);

        flight.setContingencyRoute(GeoJsonLineString.of(List.of(
                List.of(106.65, 10.75, 50.0), List.of(106.75, 10.82, 50.0))));
        assertThat(flight.getRouteMinLat()).isEqualTo(10.75);
        assertThat(flight.getRouteMaxLat()).isEqualTo(10.82);
        assertThat(flight.getRouteMinLon()).isEqualTo(106.65);
        assertThat(flight.getRouteMaxLon()).isEqualTo(106.75);

        flight.setPlannedRoute(GeoJsonLineString.empty());
        flight.setContingencyRoute(null);
        assertThat(flight.getRouteMinLat()).isNull();
        assertThat(flight.getRouteMaxLat()).isNull();
        assertThat(flight.getRouteMinLon()).isNull();
        assertThat(flight.getRouteMaxLon()).isNull();
    }
}
