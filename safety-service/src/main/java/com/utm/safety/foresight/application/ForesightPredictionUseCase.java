package com.utm.safety.foresight.application;

import com.utm.safety.foresight.api.viewmodel.AutoResolutionEventVm;
import com.utm.safety.foresight.api.viewmodel.ForesightObjectVm;
import com.utm.safety.foresight.api.viewmodel.ForesightTimelineVm;
import com.utm.safety.foresight.api.viewmodel.ResolutionManeuverVm;
import com.utm.safety.foresight.api.viewmodel.ScheduledManeuverVm;
import com.utm.safety.foresight.application.ForesightAirspaceSafetyAdapter.ResolvedZones;
import com.utm.safety.foresight.application.port.ForesightStateStore;
import com.utm.safety.foresight.domain.ForesightRiskScorer;
import com.utm.safety.foresight.domain.TacticalDeconflictionSolver;
import com.utm.safety.foresight.domain.Trajectory4DProjector;
import com.utm.safety.foresight.domain.Trajectory4DProjector.AutoResolveProjection;
import com.utm.safety.foresight.domain.Trajectory4DProjector.ProjectedKinematics;
import com.utm.safety.foresight.domain.model.ForesightConstants;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.AgentState;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.AutoResolutionRecord;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.BypassSelection;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.ManeuverRequest;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.RestrictedZone;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.TrajectoryProjectionResult;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.WindObservation;
import com.utm.safety.foresight.api.viewmodel.client.MetarReportClientVm;
import com.utm.safety.foresight.application.port.ForesightInteropPort;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
@Slf4j
public class ForesightPredictionUseCase {

    private final ForesightInteropPort interopClient;
    private final ForesightStateStore stateStore;
    private final ForesightStateGatherer stateGatherer;
    private final Trajectory4DProjector projector;
    private final TacticalDeconflictionSolver solver;
    private final ForesightRiskScorer riskScorer;
    private final ForesightAirspaceSafetyAdapter safetyAdapter;
    private final Clock clock;
    private final AtomicBoolean autoResolveEnabled;

    public ForesightPredictionUseCase(
            ForesightInteropPort interopClient,
            ForesightStateStore stateStore,
            ForesightStateGatherer stateGatherer,
            Trajectory4DProjector projector,
            TacticalDeconflictionSolver solver,
            ForesightRiskScorer riskScorer,
            ForesightAirspaceSafetyAdapter safetyAdapter,
            Clock clock) {
        this.interopClient = interopClient;
        this.stateStore = stateStore;
        this.stateGatherer = stateGatherer;
        this.projector = projector;
        this.solver = solver;
        this.riskScorer = riskScorer;
        this.safetyAdapter = safetyAdapter;
        this.clock = clock != null ? clock : Clock.systemUTC();
        this.autoResolveEnabled = new AtomicBoolean(true);
    }

    public boolean isAutoResolveEnabled() {
        return autoResolveEnabled.get();
    }

    public void setAutoResolveFlag(boolean enabled) {
        autoResolveEnabled.set(enabled);
    }

    public ForesightTimelineVm predict(Integer horizonSec, Integer stepSec, List<ResolutionManeuverVm> maneuvers) {
        List<AgentState> states = stateGatherer.gatherNowState();
        boolean includeAutoCountdown = maneuvers == null || maneuvers.isEmpty();
        return predictFromStates(states, horizonSec, stepSec, maneuvers, includeAutoCountdown, Map.of(), true, null);
    }

    public ForesightTimelineVm predictFromObjects(
            List<ForesightObjectVm> input,
            Integer horizonOpt,
            Integer stepOpt,
            List<ResolutionManeuverVm> rawManeuvers) {
        List<AgentState> states = input.stream()
                .map(ForesightVmMapper::toDomainAgent)
                .map(o -> new AgentState(o, null, 0, o.headingDeg(), o.speedMps(), List.of()))
                .toList();
        return predictFromStates(states, horizonOpt, stepOpt, rawManeuvers, false, Map.of(), true, null);
    }

    public ForesightTimelineVm predictFromStates(
            List<AgentState> inputStates,
            Integer horizonOpt,
            Integer stepOpt,
            List<ResolutionManeuverVm> rawManeuvers,
            boolean includeAutoCountdown,
            Map<String, BypassSelection> precomputedLateralBypasses,
            boolean includeFrames,
            List<MetarReportClientVm> prefetchedMetars) {
        int stepSec = clamp(stepOpt, ForesightConstants.MIN_STEP_SEC, ForesightConstants.MAX_STEP_SEC, 5);
        int horizonSec = clamp(horizonOpt, stepSec, ForesightConstants.MAX_HORIZON_SEC, 600);
        List<ManeuverRequest> maneuvers = rawManeuvers != null
                ? rawManeuvers.stream().limit(ForesightConstants.MAX_MANEUVERS)
                        .map(ForesightVmMapper::toDomainManeuver).toList()
                : List.of();

        List<AgentState> initialStates;
        if (maneuvers.isEmpty()) {
            initialStates = inputStates;
        } else {
            ResolvedZones resolved = safetyAdapter.resolveActiveZones(interopClient, null);
            List<RestrictedZone> zones = resolved.zones();
            initialStates = new ArrayList<>(inputStates.size());
            for (AgentState s : inputStates) {
                initialStates.add(solver.applyInitialManeuver(
                        s, maneuvers, inputStates, horizonSec, precomputedLateralBypasses, null, zones, resolved.checker()));
            }
        }

        List<MetarReportClientVm> metarReports = prefetchedMetars != null
                ? prefetchedMetars
                : interopClient.getMetarReports();
        List<WindObservation> windObs = ForesightVmMapper.toDomainWinds(metarReports);

        boolean autoOn = autoResolveEnabled.get();
        TrajectoryProjectionResult projected = projector.project(
                initialStates, horizonSec, stepSec, includeFrames, includeAutoCountdown, autoOn, windObs, clock.millis());

        List<ScheduledManeuverVm> scheduledManeuvers = (includeFrames && maneuvers.isEmpty())
                ? riskScorer.buildScheduledManeuvers(initialStates, stateStore.getAllManeuverOverrides())
                        .stream().map(ForesightVmMapper::toVmScheduledManeuver).toList()
                : List.of();

        return new ForesightTimelineVm(
                ZonedDateTime.now().toString(),
                horizonSec,
                stepSec,
                projected.initialObjects().stream().map(ForesightVmMapper::toVmAgent).toList(),
                projected.frames().stream().map(ForesightVmMapper::toVmFrame).toList(),
                projected.conflicts().stream().map(ForesightVmMapper::toVmConflict).toList(),
                autoOn,
                activeLastAutoResolution(),
                scheduledManeuvers);
    }

    record PredictionWithKinematics(ForesightTimelineVm timeline, ProjectedKinematics kinematics) {}

    PredictionWithKinematics predictForAutoResolve(
            List<AgentState> inputStates,
            int horizonOpt,
            int stepOpt,
            List<WindObservation> windObs) {
        int stepSec = clamp(stepOpt, ForesightConstants.MIN_STEP_SEC, ForesightConstants.MAX_STEP_SEC, 5);
        int horizonSec = clamp(horizonOpt, stepSec, ForesightConstants.MAX_HORIZON_SEC, 600);
        boolean autoOn = autoResolveEnabled.get();
        AutoResolveProjection projected = projector.projectForAutoResolve(
                inputStates, horizonSec, stepSec, autoOn, windObs, clock.millis());
        ForesightTimelineVm timeline = new ForesightTimelineVm(
                ZonedDateTime.now().toString(),
                horizonSec,
                stepSec,
                List.of(),
                List.of(),
                projected.result().conflicts().stream().map(ForesightVmMapper::toVmConflict).toList(),
                autoOn,
                activeLastAutoResolution(),
                List.of());
        return new PredictionWithKinematics(timeline, projected.kinematics());
    }

    public AutoResolutionEventVm activeLastAutoResolution() {
        AutoResolutionRecord event = stateStore.getLastAutoResolution();
        if (event == null || event.executedAt() == null) {
            return ForesightVmMapper.toVmAutoResolution(event);
        }
        try {
            long ageSec = Duration.between(Instant.parse(event.executedAt()), Instant.now(clock)).getSeconds();
            if (ageSec > ForesightConstants.LAST_AUTO_RESOLUTION_TTL_SEC) {
                stateStore.compareAndSetLastAutoResolution(event, null);
                return null;
            }
        } catch (DateTimeParseException ex) {
            log.warn("Ignoring invalid lastAutoResolution timestamp: {}", ex.getMessage());
        }
        return ForesightVmMapper.toVmAutoResolution(event);
    }

    private static int clamp(Integer val, int min, int max, int fallback) {
        return val == null ? fallback : Math.min(max, Math.max(min, val));
    }
}
