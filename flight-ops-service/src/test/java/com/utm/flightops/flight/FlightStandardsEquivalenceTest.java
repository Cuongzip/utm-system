package com.utm.flightops.flight;

import com.utm.contracts.exception.BadRequestException;
import com.utm.flightops.flight.api.viewmodel.client.AirspacePathCheckResultVm;
import com.utm.flightops.flight.api.viewmodel.client.AirspacePathCheckResultVm.AirspacePathViolationVm;
import com.utm.flightops.flight.api.viewmodel.client.TelemetryBriefVm;
import com.utm.flightops.flight.application.ConformanceEvaluationUseCase;
import com.utm.flightops.flight.application.ConformanceNotificationDispatcher;
import com.utm.flightops.flight.application.ConformanceSampleEvaluator;
import com.utm.flightops.flight.application.ConformanceSlaCoordinator;
import com.utm.flightops.flight.application.ConformanceTrackingHelper;
import com.utm.flightops.flight.application.FlightAuthorizationUseCase;
import com.utm.flightops.flight.application.LocalTrajectory4DChecker;
import com.utm.flightops.flight.application.TrajectoryDeconflictionResult;
import com.utm.flightops.flight.domain.engine.ConformanceEnvelopeEvaluator;
import com.utm.flightops.flight.domain.engine.ConformanceHysteresisPolicy;
import com.utm.flightops.flight.domain.engine.ConformanceHysteresisPolicy.EnvelopeThresholds;
import com.utm.flightops.flight.domain.engine.FlightStateMachine;
import com.utm.flightops.flight.domain.engine.RouteGeometryCompiler;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.BreachHysteresisState;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.CompiledRoute;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.ConformanceFlightState;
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
import com.utm.flightops.flight.domain.model.OperationalIntentState;
import com.utm.flightops.flight.domain.model.Verdict;
import com.utm.flightops.flight.infrastructure.client.AirspaceClientService;
import com.utm.flightops.flight.infrastructure.client.TelemetryClientService;
import com.utm.flightops.flight.infrastructure.config.OptionalBeanProvider;
import com.utm.flightops.flight.infrastructure.kafka.FlightEventPublisher;
import com.utm.flightops.flight.infrastructure.mapper.FlightConformanceMapper;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.entity.FlightConformance;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightConformanceRepository;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightRepository;
import com.utm.flightops.flight.infrastructure.redis.RedisConformanceStateStore;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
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

    @Test
    @DisplayName("Batched lock-on-transition watchdog matches per-flight evaluation across 1,000 randomized multi-tick traces")
    void conformanceWatchdog_randomizedMultiTickTraces_matchesPerFlightEvaluation() {
        Random rng = new Random(20261216L + 777L);
        int totalTraces = 1000;
        int batchSize = 10;
        int batches = totalTraces / batchSize;
        double degPerMeterLat = 1.0 / RouteGeometryCompiler.METERS_PER_DEG_LAT;
        int steadyStateTicksChecked = 0;

        for (int b = 0; b < batches; b++) {
            TraceHarness batched = new TraceHarness();
            TraceHarness single = new TraceHarness();
            List<String> ids = new ArrayList<>(batchSize);
            int[] profiles = new int[batchSize];
            boolean allSteadyBatch = (b % 20 == 0);
            for (int f = 0; f < batchSize; f++) {
                String id = "tr-" + b + "-" + f;
                ids.add(id);
                profiles[f] = allSteadyBatch ? 0 : (b * batchSize + f) % 8;
                batched.addFlight(buildTraceFlight(id));
                single.addFlight(buildTraceFlight(id));
                if (profiles[f] == 5) {
                    batched.seedExcursions(id, BASE_ZDT.toInstant(), 17);
                    single.seedExcursions(id, BASE_ZDT.toInstant(), 17);
                }
            }

            ZonedDateTime tickTime = BASE_ZDT;
            int ticks = 16;
            for (int t = 0; t < ticks; t++) {
                int stepSec = (b % 5 == 0) ? 15 : (3 + rng.nextInt(8));
                tickTime = tickTime.plusSeconds(stepSec);
                Map<String, TelemetryBriefVm> telMap = new LinkedHashMap<>();
                for (int f = 0; f < batchSize; f++) {
                    String id = ids.get(f);
                    TelemetryBriefVm sample = buildTraceSample(rng, profiles[f], t, tickTime, degPerMeterLat);
                    if (sample != null) {
                        telMap.put(id, sample);
                    }
                }
                batched.setTelemetry(telMap);
                single.setTelemetry(telMap);

                int locksBefore = batched.forUpdateCount.get();
                boolean allSteadyBefore = batched.allConformantActivated();
                batched.useCase.checkActiveFlightsConformanceAt(tickTime);
                for (String id : ids) {
                    single.useCase.evaluateFlightConformanceAt(id, tickTime);
                }
                if (allSteadyBefore && batched.allConformantActivated() && batched.events.size() == single.events.size()
                        && batched.lastTickEventsEmpty()) {
                    assertThat(batched.forUpdateCount.get() - locksBefore)
                            .as("batch %d tick %d steady-state FOR UPDATE count", b, t)
                            .isZero();
                    steadyStateTicksChecked++;
                }

                for (String id : ids) {
                    assertHarnessFlightEquals(b, t, id, batched, single);
                }
            }
            assertThat(batched.events).as("batch %d outbox events", b).containsExactlyElementsOf(single.events);
        }
        assertThat(steadyStateTicksChecked).isGreaterThan(0);

        TraceHarness concurrent = new TraceHarness();
        String cid = "fl-concurrent-done";
        concurrent.addFlight(buildTraceFlight(cid));
        concurrent.setTelemetry(Map.of(cid, new TelemetryBriefVm(10.77, 106.705, 60.0, 12.0, 90.0, 85.0, BASE_ZDT)));
        concurrent.useCase.checkActiveFlightsConformanceAt(BASE_ZDT);
        concurrent.completeOnNextLock = cid;
        concurrent.setTelemetry(Map.of(cid, new TelemetryBriefVm(10.77 + 25.0 * degPerMeterLat, 106.705, 60.0, 12.0, 90.0, 84.0, BASE_ZDT.plusSeconds(5))));
        concurrent.useCase.checkActiveFlightsConformanceAt(BASE_ZDT.plusSeconds(5));
        assertThat(concurrent.conformances.get(cid).getStatus()).isEqualTo(ConformanceStatus.CONFORMANT);
        assertThat(concurrent.flights.get(cid).getStatus()).isEqualTo(FlightStatus.COMPLETED);
    }

    private static Flight buildTraceFlight(String id) {
        return Flight.builder()
                .id(id)
                .flightNumber("FN-" + id)
                .droneId("dr-" + id)
                .departureHubId("hub-1")
                .arrivalHubId("hub-2")
                .scheduledDeparture(BASE_ZDT.minusMinutes(1))
                .scheduledArrival(BASE_ZDT.plusHours(1))
                .actualDeparture(BASE_ZDT.minusSeconds(30))
                .cruisingAltitudeM(60.0)
                .corridorRadiusM(15.0)
                .altitudeBufferM(10.0)
                .status(FlightStatus.ACTIVE)
                .authorizationStatus(FlightAuthorizationStatus.APPROVED)
                .conformanceStatus(ConformanceStatus.CONFORMANT)
                .operationalIntentState(OperationalIntentState.ACTIVATED)
                .plannedRoute(GeoJsonLineString.of(List.of(
                        List.of(106.700, 10.770, 60.0), List.of(106.720, 10.770, 60.0))))
                .build();
    }

    private static TelemetryBriefVm buildTraceSample(
            Random rng, int profile, int tick, ZonedDateTime now, double degPerMeterLat) {
        double lon = 106.702 + tick * 0.0004;
        double lat = 10.770;
        double alt = 60.0;
        double battery = Math.max(25.0, 90.0 - tick * 0.5);
        ZonedDateTime ts = now;
        switch (profile) {
            case 0, 1 -> {
                lat += (rng.nextDouble() - 0.5) * 4.0 * degPerMeterLat;
                alt += (rng.nextDouble() - 0.5) * 2.0;
            }
            case 2 -> {
                if (tick >= 3 && tick <= 4) lat += 20.0 * degPerMeterLat;
                else if (tick == 5) lat += 13.5 * degPerMeterLat;
                else if (tick == 6) lat += 11.0 * degPerMeterLat;
            }
            case 3 -> {
                if (tick >= 2 && tick <= 5) alt = 75.0;
                else if (tick == 6) alt = 69.0;
                else if (tick == 7) alt = 67.0;
            }
            case 4 -> {
                if (tick >= 2 && tick <= 12) lat += 19.0 * degPerMeterLat;
            }
            case 5 -> {
                if (tick % 3 == 1) lat += 20.0 * degPerMeterLat;
            }
            case 6 -> {
                if (tick >= 3 && tick <= 8) return null;
                if (tick == 9) ts = now.minusSeconds(14);
                if (tick == 10) ts = now.minusSeconds(28);
            }
            default -> {
                int roll = rng.nextInt(10);
                if (roll == 0) battery = 18.0;
                else if (roll == 1 && tick > 6) battery = 9.0;
                else if (roll == 2) lat += (16.0 + rng.nextDouble() * 40.0) * degPerMeterLat;
                else if (roll == 3) alt = 60.0 + (12.0 + rng.nextDouble() * 25.0);
                else if (roll == 4) ts = now.minusSeconds(12 + rng.nextInt(20));
            }
        }
        return new TelemetryBriefVm(lat, lon, alt, 12.0, 90.0, battery, ts);
    }

    private static void assertHarnessFlightEquals(int batch, int tick, String id, TraceHarness a, TraceHarness b) {
        Flight fa = a.flights.get(id);
        Flight fb = b.flights.get(id);
        FlightConformance ca = a.conformances.get(id);
        FlightConformance cb = b.conformances.get(id);
        assertThat(fa.getConformanceStatus()).as("b%d t%d %s flightConf", batch, tick, id).isEqualTo(fb.getConformanceStatus());
        assertThat(fa.getOperationalIntentState()).as("b%d t%d %s oi", batch, tick, id).isEqualTo(fb.getOperationalIntentState());
        assertThat(ca.getStatus()).as("b%d t%d %s status", batch, tick, id).isEqualTo(cb.getStatus());
        assertThat(ca.getConformanceRatePct()).as("b%d t%d %s rate", batch, tick, id).isEqualTo(cb.getConformanceRatePct());
        assertThat(ca.getTotalEvaluatedSeconds()).as("b%d t%d %s evalSec", batch, tick, id).isEqualTo(cb.getTotalEvaluatedSeconds());
        assertThat(ca.getTotalNonConformingSeconds()).as("b%d t%d %s nonConfSec", batch, tick, id).isEqualTo(cb.getTotalNonConformingSeconds());
        assertThat(ca.getExcursionCount()).as("b%d t%d %s excCount", batch, tick, id).isEqualTo(cb.getExcursionCount());
        assertThat(ca.getNonConformingSince()).as("b%d t%d %s ncSince", batch, tick, id).isEqualTo(cb.getNonConformingSince());
        assertThat(ca.getCurrentExcursionStartedAt()).as("b%d t%d %s excStart", batch, tick, id).isEqualTo(cb.getCurrentExcursionStartedAt());
        assertThat(ca.getCrossTrackErrorM()).as("b%d t%d %s xte", batch, tick, id).isEqualTo(cb.getCrossTrackErrorM());
        assertThat(ca.getVerticalErrorM()).as("b%d t%d %s ve", batch, tick, id).isEqualTo(cb.getVerticalErrorM());
        assertThat(ca.getViolations()).as("b%d t%d %s violations", batch, tick, id).isEqualTo(cb.getViolations());
        ConformanceFlightState sa = a.stateStore.getState(id);
        ConformanceFlightState sb = b.stateStore.getState(id);
        assertThat(sa.breachHysteresis()).as("b%d t%d %s hyst", batch, tick, id).isEqualTo(sb.breachHysteresis());
        assertThat(sa.excursionWindow()).as("b%d t%d %s excWin", batch, tick, id).isEqualTo(sb.excursionWindow());
        assertThat(sa.reportedEmergencyTypes()).as("b%d t%d %s emg", batch, tick, id).isEqualTo(sb.reportedEmergencyTypes());
        assertThat(sa.lastKnownBatteryPct()).as("b%d t%d %s bat", batch, tick, id).isEqualTo(sb.lastKnownBatteryPct());
        assertThat(sa.lastMatchedSegmentIndex()).as("b%d t%d %s seg", batch, tick, id).isEqualTo(sb.lastMatchedSegmentIndex());
    }

    @SuppressWarnings("unchecked")
    private static final class TraceHarness {
        final Map<String, Flight> flights = new LinkedHashMap<>();
        final Map<String, FlightConformance> conformances = new LinkedHashMap<>();
        final RedisConformanceStateStore stateStore = RedisConformanceStateStore.inMemory();
        final List<String> events = new CopyOnWriteArrayList<>();
        final AtomicInteger forUpdateCount = new AtomicInteger();
        final TelemetryClientService telemetry = mock(TelemetryClientService.class);
        final ConformanceEvaluationUseCase useCase;
        private Map<String, TelemetryBriefVm> currentTel = Map.of();
        private int lastEventCount;
        String completeOnNextLock;

        TraceHarness() {
            FlightRepository flightRepo = mock(FlightRepository.class);
            FlightConformanceRepository confRepo = mock(FlightConformanceRepository.class);
            FlightEventPublisher publisher = mock(FlightEventPublisher.class);
            when(flightRepo.findByStatusIn(anyCollection())).thenAnswer(inv -> {
                Collection<FlightStatus> statuses = inv.getArgument(0);
                return flights.values().stream().filter(f -> statuses.contains(f.getStatus())).toList();
            });
            when(flightRepo.findById(anyString())).thenAnswer(inv -> Optional.ofNullable(flights.get(inv.getArgument(0))));
            when(flightRepo.findByIdForUpdate(anyString())).thenAnswer(inv -> {
                forUpdateCount.incrementAndGet();
                String id = inv.getArgument(0);
                Flight f = flights.get(id);
                if (f != null && id.equals(completeOnNextLock)) {
                    f.setStatus(FlightStatus.COMPLETED);
                    completeOnNextLock = null;
                }
                return Optional.ofNullable(f);
            });
            when(flightRepo.save(any(Flight.class))).thenAnswer(inv -> {
                Flight f = inv.getArgument(0);
                flights.put(f.getId(), f);
                return f;
            });
            when(confRepo.findByFlightId(anyString())).thenAnswer(inv -> Optional.ofNullable(conformances.get(inv.getArgument(0))));
            when(confRepo.findByFlightIdIn(anyCollection())).thenAnswer(inv -> {
                Collection<String> ids = inv.getArgument(0);
                List<FlightConformance> out = new ArrayList<>();
                for (String id : ids) {
                    FlightConformance fc = conformances.get(id);
                    if (fc != null) out.add(fc);
                }
                return out;
            });
            when(confRepo.save(any(FlightConformance.class))).thenAnswer(inv -> {
                FlightConformance fc = inv.getArgument(0);
                if (fc.getId() == null) fc.setId("fc-" + fc.resolveFlightId());
                conformances.put(fc.resolveFlightId(), fc);
                return fc;
            });
            when(confRepo.saveAll(anyIterable())).thenAnswer(inv -> {
                List<FlightConformance> saved = new ArrayList<>();
                for (FlightConformance fc : (Iterable<FlightConformance>) inv.getArgument(0)) {
                    if (fc.getId() == null) fc.setId("fc-" + fc.resolveFlightId());
                    conformances.put(fc.resolveFlightId(), fc);
                    saved.add(fc);
                }
                return saved;
            });
            when(telemetry.getActiveTelemetryByFlight()).thenAnswer(inv -> currentTel);
            when(telemetry.getLatestFlightTelemetry(anyString())).thenAnswer(inv -> Optional.ofNullable(currentTel.get(inv.getArgument(0))));
            doAnswer(inv -> {
                Flight f = inv.getArgument(0);
                events.add("CONFLICT:" + f.getId() + ":" + inv.getArgument(4) + ":" + inv.getArgument(5));
                return null;
            }).when(publisher).publishConformanceConflictBreach(any(), any(), any(), any(), any(), any());
            doAnswer(inv -> {
                Flight f = inv.getArgument(0);
                events.add("RESOLVED:" + f.getId());
                return null;
            }).when(publisher).publishConformanceResolved(any(Flight.class), any());
            doAnswer(inv -> {
                Flight f = inv.getArgument(0);
                events.add("EMG:" + f.getId() + ":" + inv.getArgument(1) + ":" + inv.getArgument(2));
                return null;
            }).when(publisher).publishConformanceEmergencyBreach(any(), any(), any(), any(), any(), any());

            TransactionTemplate tx = new TransactionTemplate() {
                @Override
                public <T> T execute(TransactionCallback<T> action) {
                    return action.doInTransaction(null);
                }
            };
            FlightConformanceMapper mapper = Mappers.getMapper(FlightConformanceMapper.class);
            ConformanceEnvelopeEvaluator env = new ConformanceEnvelopeEvaluator();
            ConformanceHysteresisPolicy hyst = new ConformanceHysteresisPolicy();
            ConformanceSlaCoordinator sla = new ConformanceSlaCoordinator(flightRepo, stateStore, new FlightStateMachine(), hyst);
            ConformanceTrackingHelper tracking = new ConformanceTrackingHelper(stateStore, new RouteGeometryCompiler(), env);
            ConformanceSampleEvaluator sampleEval = new ConformanceSampleEvaluator(confRepo, mapper, stateStore, env, hyst, sla, tracking);
            ConformanceNotificationDispatcher dispatcher = new ConformanceNotificationDispatcher(
                    OptionalBeanProvider.of(publisher), OptionalBeanProvider.empty(),
                    OptionalBeanProvider.empty(), OptionalBeanProvider.empty(), stateStore, env);
            this.useCase = new ConformanceEvaluationUseCase(
                    flightRepo, confRepo, telemetry, mapper, stateStore, sampleEval, dispatcher,
                    OptionalBeanProvider.of(tx), 10L, 25L, 25.0, 15L, 4L);
        }

        void addFlight(Flight f) { flights.put(f.getId(), f); }

        void seedExcursions(String id, Instant now, int count) {
            for (int i = 0; i < count; i++) {
                stateStore.recordExcursion(id, now.minusSeconds((count - i) * 30L));
            }
            FlightConformance fc = FlightConformance.builder()
                    .id("fc-" + id)
                    .flight(flights.get(id))
                    .status(ConformanceStatus.CONFORMANT)
                    .lastEvaluatedAt(BASE_ZDT)
                    .excursionCount(count)
                    .totalEvaluatedSeconds(1800L)
                    .totalNonConformingSeconds(10L)
                    .conformanceRatePct(99.4)
                    .build();
            conformances.put(id, fc);
        }

        void setTelemetry(Map<String, TelemetryBriefVm> map) {
            this.lastEventCount = events.size();
            this.currentTel = map;
        }

        boolean allConformantActivated() {
            if (conformances.size() != flights.size()) return false;
            for (Flight f : flights.values()) {
                if (f.getConformanceStatus() != ConformanceStatus.CONFORMANT
                        || f.getOperationalIntentState() != OperationalIntentState.ACTIVATED) return false;
                FlightConformance fc = conformances.get(f.getId());
                if (fc == null || fc.getStatus() != ConformanceStatus.CONFORMANT) return false;
            }
            return true;
        }

        boolean lastTickEventsEmpty() {
            return events.size() == lastEventCount;
        }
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
