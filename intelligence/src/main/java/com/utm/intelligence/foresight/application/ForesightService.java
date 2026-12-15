package com.utm.intelligence.foresight.application;

import com.utm.commonlibrary.ai.LlmReasoningClient;
import com.utm.intelligence.demo.api.viewmodel.DemoStateVm;
import com.utm.intelligence.demo.application.ForesightDemoLauncherUseCase;
import com.utm.intelligence.foresight.api.viewmodel.AutoResolutionEventVm;
import com.utm.intelligence.foresight.api.viewmodel.DirectorAdviceVm;
import com.utm.intelligence.foresight.api.viewmodel.ForesightApplyPostVm;
import com.utm.intelligence.foresight.api.viewmodel.ForesightAutoConfigVm;
import com.utm.intelligence.foresight.api.viewmodel.ForesightObjectVm;
import com.utm.intelligence.foresight.api.viewmodel.ForesightTimelineVm;
import com.utm.intelligence.foresight.api.viewmodel.PredictedConflictVm;
import com.utm.intelligence.foresight.api.viewmodel.ResolutionManeuverVm;
import com.utm.intelligence.foresight.application.port.ForesightStateStore;
import com.utm.intelligence.foresight.domain.AltitudeReturnForecastPolicy;
import com.utm.intelligence.foresight.domain.CandidateDeltaEvaluator;
import com.utm.intelligence.foresight.domain.DynamicUncertaintyModel;
import com.utm.intelligence.foresight.domain.ForesightRiskScorer;
import com.utm.intelligence.foresight.domain.HorizontalCpaEstimator;
import com.utm.intelligence.foresight.domain.LateralBypassPlanner;
import com.utm.intelligence.foresight.domain.LocalAStarPathfinder;
import com.utm.intelligence.foresight.domain.MultiObjectiveCostEvaluator;
import com.utm.intelligence.foresight.domain.TacticalDeconflictionSolver;
import com.utm.intelligence.foresight.domain.Trajectory4DProjector;
import com.utm.intelligence.foresight.domain.model.ForesightGeoMath;
import com.utm.intelligence.shared.port.IntelligenceInteropClientService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.List;
import java.util.concurrent.ScheduledFuture;

@Service
public class ForesightService {

    private final ForesightPredictionUseCase predictionUseCase;
    private final ForesightAdviceUseCase adviceUseCase;
    private final ForesightManeuverExecutionUseCase executionUseCase;
    private final ForesightAutoResolveUseCase autoResolveUseCase;
    private final ForesightResumeTimerCoordinator timerCoordinator;
    private final ForesightDemoLauncherUseCase demoLauncherUseCase;
    private volatile ScheduledFuture<?> watchdogFuture;

    public ForesightService(
            ForesightPredictionUseCase predictionUseCase,
            ForesightAdviceUseCase adviceUseCase,
            ForesightManeuverExecutionUseCase executionUseCase,
            ForesightAutoResolveUseCase autoResolveUseCase,
            ForesightResumeTimerCoordinator timerCoordinator,
            ForesightDemoLauncherUseCase demoLauncherUseCase) {
        this.predictionUseCase = predictionUseCase;
        this.adviceUseCase = adviceUseCase;
        this.executionUseCase = executionUseCase;
        this.autoResolveUseCase = autoResolveUseCase;
        this.timerCoordinator = timerCoordinator;
        this.demoLauncherUseCase = demoLauncherUseCase;
    }

    public static ForesightService createStandalone(
            IntelligenceInteropClientService interopClient,
            LlmReasoningClient llmReasoningClient,
            ForesightStateStore stateStore,
            DynamicUncertaintyModel uncertaintyModel,
            MultiObjectiveCostEvaluator costEvaluator,
            LocalAStarPathfinder aStarPathfinder,
            Clock clock,
            boolean scheduleWallClockResumeTimers) {
        DynamicUncertaintyModel um = uncertaintyModel != null ? uncertaintyModel : DynamicUncertaintyModel.defaultModel();
        MultiObjectiveCostEvaluator ce = costEvaluator != null ? costEvaluator : new MultiObjectiveCostEvaluator();
        LocalAStarPathfinder pf = aStarPathfinder != null ? aStarPathfinder : new LocalAStarPathfinder();
        Clock effectiveClock = clock != null ? clock : Clock.systemUTC();

        AltitudeReturnForecastPolicy returnPolicy = new AltitudeReturnForecastPolicy(um);
        HorizontalCpaEstimator cpaEstimator = new HorizontalCpaEstimator(um);
        Trajectory4DProjector projector = new Trajectory4DProjector(um, returnPolicy);
        CandidateDeltaEvaluator deltaEvaluator = new CandidateDeltaEvaluator(um, projector);
        LateralBypassPlanner bypassPlanner = new LateralBypassPlanner(pf);
        TacticalDeconflictionSolver solver = new TacticalDeconflictionSolver(ce, cpaEstimator, deltaEvaluator, bypassPlanner);
        ForesightRiskScorer riskScorer = new ForesightRiskScorer(um, ce);

        ForesightAirspaceSafetyAdapter safetyAdapter = new ForesightAirspaceSafetyAdapter(interopClient);
        ForesightStateGatherer stateGatherer = new ForesightStateGatherer(
                interopClient, stateStore, cpaEstimator, effectiveClock);
        ForesightLlmAdvisor llmAdvisor = new ForesightLlmAdvisor(llmReasoningClient);
        ForesightAltitudeTimerSupport timerSupport = new ForesightAltitudeTimerSupport(
                interopClient, stateStore, stateGatherer, cpaEstimator, deltaEvaluator, effectiveClock);
        ForesightResumeTimerCoordinator timerCoordinator = ForesightResumeTimerCoordinator.create(
                interopClient, stateStore, timerSupport, effectiveClock, scheduleWallClockResumeTimers);
        ForesightLateralResolutionHelper lateralHelper = new ForesightLateralResolutionHelper(
                interopClient, stateGatherer, bypassPlanner, safetyAdapter);

        ForesightPredictionUseCase predictionUseCase = new ForesightPredictionUseCase(
                interopClient, stateStore, stateGatherer, projector, solver, riskScorer, safetyAdapter, effectiveClock);
        ForesightAdviceUseCase adviceUseCase = new ForesightAdviceUseCase(
                interopClient, stateStore, stateGatherer, um, ce, deltaEvaluator, solver,
                riskScorer, llmAdvisor, safetyAdapter, effectiveClock);
        ForesightManeuverExecutionUseCase executionUseCase = new ForesightManeuverExecutionUseCase(
                interopClient, stateStore, stateGatherer, predictionUseCase, timerCoordinator,
                cpaEstimator, lateralHelper, effectiveClock);
        ForesightCachedIntentVerifier cachedIntentVerifier = new ForesightCachedIntentVerifier(
                stateStore, solver, deltaEvaluator, bypassPlanner, safetyAdapter);
        ForesightAutoResolveUseCase autoResolveUseCase = new ForesightAutoResolveUseCase(
                interopClient, stateStore, stateGatherer, predictionUseCase, adviceUseCase,
                executionUseCase, timerCoordinator, cachedIntentVerifier, solver, deltaEvaluator,
                safetyAdapter, effectiveClock);
        ForesightDemoLauncherUseCase demoLauncher = new ForesightDemoLauncherUseCase(
                interopClient, stateStore, timerCoordinator, autoResolveUseCase, effectiveClock);

        return new ForesightService(
                predictionUseCase, adviceUseCase, executionUseCase,
                autoResolveUseCase, timerCoordinator, demoLauncher);
    }

    @PostConstruct
    void startAutoDeconflictionWatchdog() {
        watchdogFuture = timerCoordinator.scheduleWatchdog(
                autoResolveUseCase::evaluateAutoDeconflictionTick, 2L, 2L);
    }

    @PreDestroy
    public void shutdown() {
        ScheduledFuture<?> wd = watchdogFuture;
        if (wd != null) {
            wd.cancel(false);
            watchdogFuture = null;
        }
        timerCoordinator.shutdown();
    }

    public ForesightTimelineVm predict(Integer horizonSec, Integer stepSec, List<ResolutionManeuverVm> maneuvers) {
        return predictionUseCase.predict(horizonSec, stepSec, maneuvers);
    }

    public ForesightTimelineVm predictFromObjects(
            List<ForesightObjectVm> input,
            Integer horizonOpt,
            Integer stepOpt,
            List<ResolutionManeuverVm> rawManeuvers) {
        return predictionUseCase.predictFromObjects(input, horizonOpt, stepOpt, rawManeuvers);
    }

    public DirectorAdviceVm advise(PredictedConflictVm conflict) {
        return adviceUseCase.advise(conflict);
    }

    public ForesightTimelineVm applyResolution(ForesightApplyPostVm postVm) {
        return executionUseCase.applyResolution(postVm);
    }

    public DemoStateVm startDemo() {
        return demoLauncherUseCase.startDemo();
    }

    public DemoStateVm resetDemo() {
        return demoLauncherUseCase.resetDemo();
    }

    public boolean isDemoActive() {
        return demoLauncherUseCase.isDemoActive();
    }

    public ForesightAutoConfigVm setAutoResolveEnabled(boolean enabled) {
        return autoResolveUseCase.setAutoResolveEnabled(enabled);
    }

    public boolean isAutoResolveEnabled() {
        return autoResolveUseCase.isAutoResolveEnabled();
    }

    public AutoResolutionEventVm getLastAutoResolution() {
        return autoResolveUseCase.getLastAutoResolution();
    }

    public void evaluateAutoDeconflictionTick() {
        autoResolveUseCase.evaluateAutoDeconflictionTick();
    }

    public boolean evaluateScheduledAltitudeResumeNow(
            String objectId, String droneId, String flightId, String partnerFlightId,
            double baseCruiseAltM, long startedAtMs) {
        return timerCoordinator.evaluateScheduledAltitudeResumeNow(
                objectId, droneId, flightId, partnerFlightId, baseCruiseAltM, startedAtMs);
    }

    public boolean evaluateScheduledAltitudeActivationNow(
            String objectId, String droneId, String flightId, String partnerFlightId,
            double targetAltM, double baseCruiseAltM, int leadSec, long activateAtMs) {
        return timerCoordinator.evaluateScheduledAltitudeActivationNow(
                objectId, droneId, flightId, partnerFlightId, targetAltM, baseCruiseAltM, leadSec, activateAtMs);
    }

    public boolean evaluateScheduledSpeedRestoreNow(
            String objectId, String droneId, String flightId, String partnerFlightId,
            double baseCruiseSpeedMps, long startedAtMs) {
        return timerCoordinator.evaluateScheduledSpeedRestoreNow(
                objectId, droneId, flightId, partnerFlightId, baseCruiseSpeedMps, startedAtMs);
    }

    public static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        return ForesightGeoMath.haversineMeters(lat1, lon1, lat2, lon2);
    }
}
