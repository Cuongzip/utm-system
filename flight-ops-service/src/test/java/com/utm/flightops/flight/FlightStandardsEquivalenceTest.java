package com.utm.flightops.flight;

import com.utm.contracts.exception.BadRequestException;
import com.utm.flightops.flight.api.viewmodel.client.AirspacePathCheckResultVm;
import com.utm.flightops.flight.api.viewmodel.client.AirspacePathCheckResultVm.AirspacePathViolationVm;
import com.utm.flightops.flight.application.FlightAuthorizationUseCase;
import com.utm.flightops.flight.application.LocalTrajectory4DChecker;
import com.utm.flightops.flight.application.TrajectoryDeconflictionResult;
import com.utm.flightops.flight.domain.engine.ConformanceHysteresisPolicy;
import com.utm.flightops.flight.domain.engine.ConformanceHysteresisPolicy.EnvelopeThresholds;
import com.utm.flightops.flight.domain.engine.FlightStateMachine;
import com.utm.flightops.flight.domain.engine.RouteGeometryCompiler;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.BreachHysteresisState;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.CompiledRoute;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.ConformanceTuningConfig;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.CrossTrackResult;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.EnuSegment;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.ExcursionWindowState;
import com.utm.flightops.flight.domain.model.ConformanceStatus;
import com.utm.flightops.flight.domain.model.FlightAuthorizationStatus;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.domain.model.GeoJsonLineString;
import com.utm.flightops.flight.domain.model.IdentificationTechnology;
import com.utm.flightops.flight.domain.model.LostC2LinkProcedure;
import com.utm.flightops.flight.domain.model.OperationCategory;
import com.utm.flightops.flight.domain.model.Verdict;
import com.utm.flightops.flight.infrastructure.client.AirspaceClientService;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("Standards Equivalence: ASTM F3548-21 Conformance, Hysteresis & EU 2021/664 Annex IV")
class FlightStandardsEquivalenceTest {

    private static final int SAMPLES = Integer.getInteger("equivalence.samples", 1000);
    private static final ZonedDateTime BASE_ZDT = ZonedDateTime.of(2026, 12, 16, 8, 0, 0, 0, ZoneOffset.UTC);

    private final RouteGeometryCompiler compiler = new RouteGeometryCompiler();
    private final ConformanceHysteresisPolicy hysteresis = new ConformanceHysteresisPolicy();
    private final FlightStateMachine stateMachine = new FlightStateMachine();

    @Test
    @DisplayName("Cross-track evaluator matches independent brute-force all-segments oracle without AABB skipping")
    void evaluateCrossTrackError_randomizedPoints_matchesBruteForceAllSegments() {
        Random rng = new Random(20261216L);
        List<List<Double>> coords = new ArrayList<>();
        double lat = 10.75, lon = 106.68, alt = 60.0;
        for (int i = 0; i < 60; i++) {
            lat += 0.0012;
            lon += ((i % 2 == 0) ? 1 : -1) * 0.0005;
            alt = 50.0 + (i % 5) * 10.0;
            coords.add(List.of(lon, lat, alt));
        }
        CompiledRoute compiled = compiler.compileRoute(coords, 60.0);

        for (int i = 0; i < SAMPLES; i++) {
            double pLat = 10.745 + rng.nextDouble() * 0.08;
            double pLon = 106.675 + rng.nextDouble() * 0.015;
            double pAlt = 30.0 + rng.nextDouble() * 80.0;
            double corridor = 15.0;
            double altBuf = 10.0;

            CrossTrackResult noCursor = compiler.evaluateCrossTrackError(compiled, null, pLat, pLon, pAlt, corridor, altBuf);
            double[] oracle = bruteForceCrossTrack(compiled, pLat, pLon, pAlt, corridor);
            assertThat(noCursor.crossTrackDistanceM()).as("sample %d d2", i).isCloseTo(oracle[0], within(1e-6));
            assertThat(noCursor.verticalErrorM()).as("sample %d dv", i).isCloseTo(oracle[1], within(1e-6));
            assertThat(noCursor.matchedSegmentIndex()).as("sample %d seg", i).isEqualTo((int) oracle[2]);

            int cursor = rng.nextInt(compiled.segments().length);
            CrossTrackResult withCursor = compiler.evaluateCrossTrackError(compiled, cursor, pLat, pLon, pAlt, corridor, altBuf);
            if (withCursor.crossTrackDistanceM() > corridor || withCursor.verticalErrorM() > altBuf) {
                assertThat(withCursor.crossTrackDistanceM()).isCloseTo(oracle[0], within(1e-6));
                assertThat(withCursor.verticalErrorM()).isCloseTo(oracle[1], within(1e-6));
            }
        }
    }

    @Test
    @DisplayName("ConformanceHysteresisPolicy and tuning defaults lock ASTM F3548-21 constants")
    void hysteresisPolicy_constantsAndTransitions_matchAstmF3548() {
        assertThat(ConformanceHysteresisPolicy.HYSTERESIS_CLEAR_RATIO).isEqualTo(0.85);
        assertThat(ConformanceHysteresisPolicy.OI_MIN_CONFORMANCE_PERCENT).isEqualTo(95.0);
        assertThat(ConformanceHysteresisPolicy.OI_MAX_DURATION_PER_EXCURSION_SEC).isEqualTo(10L);
        assertThat(ConformanceHysteresisPolicy.OI_MAX_EXCURSIONS_PER_FLIGHT_HOUR).isEqualTo(18);
        assertThat(ConformanceHysteresisPolicy.MAX_RECOVERABLE_NON_CONFORMING_SEC).isEqualTo(60L);
        ConformanceTuningConfig defaults = ConformanceTuningConfig.defaults();
        assertThat(defaults.telemetryTimeoutNonConformingSec()).isEqualTo(10L);
        assertThat(defaults.telemetryTimeoutContingentSec()).isEqualTo(25L);

        EnvelopeThresholds clear = hysteresis.computeThresholds(20.0, 10.0, null, false);
        assertThat(clear.lateralLimitM()).isEqualTo(20.0);
        assertThat(clear.verticalLimitM()).isEqualTo(10.0);

        EnvelopeThresholds breached = hysteresis.computeThresholds(20.0, 10.0, new BreachHysteresisState(true, true), false);
        assertThat(breached.lateralLimitM()).isCloseTo(17.0, within(1e-9));
        assertThat(breached.verticalLimitM()).isCloseTo(8.5, within(1e-9));

        assertThat(hysteresis.isRecoverableTimeoutExceeded(
                ConformanceStatus.NON_CONFORMING, true, false, BASE_ZDT, BASE_ZDT.plusSeconds(60))).isFalse();
        assertThat(hysteresis.isRecoverableTimeoutExceeded(
                ConformanceStatus.NON_CONFORMING, true, false, BASE_ZDT, BASE_ZDT.plusSeconds(61))).isTrue();
        assertThat(hysteresis.isExcursionRateExceeded(18.0)).isFalse();
        assertThat(hysteresis.isExcursionRateExceeded(18.1)).isTrue();
        assertThat(hysteresis.isRateBelowMinimum(100, 95.0)).isFalse();
        assertThat(hysteresis.isRateBelowMinimum(100, 94.9)).isTrue();

        ExcursionWindowState win = ExcursionWindowState.empty();
        Instant now = BASE_ZDT.toInstant();
        for (int i = 0; i < 19; i++) {
            win = win.record(now.minusSeconds(i * 100L));
        }
        assertThat(hysteresis.computeRollingExcursionsPerHour(win, now, 19, 3600).ratePerHour()).isEqualTo(19.0);
    }

    @Test
    @DisplayName("FlightStateMachine.findMissingAnnexIvFields flags every omitted or invalid mandatory subset")
    void annexIvFields_all32Subsets_flagsExactMissingFields() {
        for (int mask = 0; mask < 32; mask++) {
            boolean hasCat = (mask & 1) != 0;
            boolean hasC2 = (mask & 2) != 0;
            boolean hasId = (mask & 4) != 0;
            boolean hasCor = (mask & 8) != 0;
            boolean hasAlt = (mask & 16) != 0;
            List<String> missing = stateMachine.findMissingAnnexIvFields(
                    hasCat ? OperationCategory.SPECIFIC : null,
                    hasC2 ? LostC2LinkProcedure.RETURN_TO_HOME : null,
                    hasId ? IdentificationTechnology.NETWORK_REMOTE_ID : null,
                    hasCor ? 15.0 : 0.5,
                    hasAlt ? 10.0 : null);
            List<String> expected = new ArrayList<>();
            if (!hasCat) expected.add("operationCategory");
            if (!hasC2) expected.add("lostC2LinkProcedure");
            if (!hasId) expected.add("identificationTechnology");
            if (!hasCor) expected.add("corridorRadiusM");
            if (!hasAlt) expected.add("altitudeBufferM");
            assertThat(missing).containsExactlyInAnyOrderElementsOf(expected);
        }
        assertThat(FlightStateMachine.OI_MAX_PLAN_HORIZON_DAYS).isEqualTo(30L);
        assertThat(FlightStateMachine.OI_MAX_VERTICES).isEqualTo(10_000);
    }

    @Test
    @DisplayName("FlightAuthorizationUseCase still runs airspace and 4D checks even when feasibilityOverride is set")
    void authorizeFlight_withOverride_stillRunsAirspaceAnd4dChecks() {
        Flight flight = Flight.builder()
                .id("fl-ovr")
                .flightNumber("FL-OVR-1")
                .droneId("d-1")
                .departureHubId("h-1")
                .arrivalHubId("h-2")
                .scheduledDeparture(BASE_ZDT)
                .scheduledArrival(BASE_ZDT.plusMinutes(20))
                .cruisingAltitudeM(60.0)
                .plannedRoute(GeoJsonLineString.of(List.of(
                        List.of(106.70, 10.77, 60.0), List.of(106.71, 10.78, 60.0))))
                .status(FlightStatus.PLANNED)
                .authorizationStatus(FlightAuthorizationStatus.PENDING)
                .feasibilityVerdict(Verdict.NO_GO)
                .feasibilityOverride("supervisor-override")
                .operationCategory(OperationCategory.SPECIFIC)
                .lostC2LinkProcedure(LostC2LinkProcedure.RETURN_TO_HOME)
                .identificationTechnology(IdentificationTechnology.NETWORK_REMOTE_ID)
                .corridorRadiusM(15.0)
                .altitudeBufferM(10.0)
                .build();
        FlightRepository repo = mock(FlightRepository.class);
        when(repo.findById("fl-ovr")).thenReturn(Optional.of(flight));
        AirspaceClientService airspace = mock(AirspaceClientService.class);
        when(airspace.checkPath(any(), any(), any(), any())).thenReturn(new AirspacePathCheckResultVm(
                false, List.of(new AirspacePathViolationVm("z-1", "NFZ", "no_fly_zone", "prohibited", "prohibited", null, null, "critical"))));
        LocalTrajectory4DChecker checker = mock(LocalTrajectory4DChecker.class);
        when(checker.checkTrajectory4D(flight)).thenReturn(
                Optional.of(new TrajectoryDeconflictionResult(true, 1, List.of(), "Clear")));

        StaticListableBeanFactory bf = new StaticListableBeanFactory();
        bf.addBean("airspace", airspace);
        bf.addBean("checker", checker);
        FlightAuthorizationUseCase useCase = new FlightAuthorizationUseCase(
                repo, null, null, null, stateMachine,
                bf.getBeanProvider(AirspaceClientService.class), null,
                bf.getBeanProvider(LocalTrajectory4DChecker.class), null, null, null);

        assertThatThrownBy(() -> useCase.authorizeFlight("fl-ovr")).isInstanceOf(BadRequestException.class);
        verify(airspace).checkPath(any(), any(), any(), any());
        verify(checker).checkTrajectory4D(flight);
    }

    private static double[] bruteForceCrossTrack(CompiledRoute c, double pLat, double pLon, double pAlt, double corridorM) {
        double px = (pLon - c.refLon()) * c.metersPerDegLon();
        double py = (pLat - c.refLat()) * RouteGeometryCompiler.METERS_PER_DEG_LAT;
        double best3d = Double.MAX_VALUE, best2d = Double.MAX_VALUE, bestV = 0.0;
        int bestIdx = 0;
        EnuSegment[] segs = c.segments();
        for (int i = 0; i < segs.length; i++) {
            EnuSegment s = segs[i];
            double t = Math.max(0.0, Math.min(1.0, ((px - s.x1()) * s.dx() + (py - s.y1()) * s.dy()) * s.invLen2dSq()));
            double d2 = Math.hypot(px - (s.x1() + t * s.dx()), py - (s.y1() + t * s.dy()));
            double nomAlt = s.z1() + t * s.dz();
            double slope = Math.abs(s.dz()) > 1e-3 ? Math.min(corridorM, 15.0) * (Math.abs(s.dz()) / s.len2d()) : 0.0;
            double dv = Math.max(0.0, Math.abs(pAlt - nomAlt) - slope);
            double d3 = Math.hypot(d2, dv);
            if (d3 + 1e-6 < best3d || (Math.abs(d3 - best3d) <= 1e-6 && d2 < best2d)) {
                best3d = d3;
                best2d = d2;
                bestV = dv;
                bestIdx = i;
            }
        }
        return new double[]{best2d, bestV, bestIdx};
    }
}
