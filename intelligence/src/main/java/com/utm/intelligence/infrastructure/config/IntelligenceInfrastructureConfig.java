package com.utm.intelligence.infrastructure.config;

import com.utm.intelligence.ai.domain.BriefingRiskEvaluator;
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
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class IntelligenceInfrastructureConfig {

    @Bean
    public Clock intelligenceClock() {
        return Clock.systemUTC();
    }

    @Bean
    public DynamicUncertaintyModel dynamicUncertaintyModel(ForesightProperties properties) {
        ForesightProperties.UncertaintyTube u = properties.getUncertaintyTube();
        return new DynamicUncertaintyModel(
                u.isEnabled(),
                u.getBaseHorizM(),
                u.getBaseVertM(),
                u.getBaseHorizDriftMps(),
                u.getWindCoeff(),
                u.getMaxHorizExpansionM(),
                u.getBaseVertDriftMps(),
                u.getMaxVertExpansionM());
    }

    @Bean
    public MultiObjectiveCostEvaluator multiObjectiveCostEvaluator() {
        return new MultiObjectiveCostEvaluator();
    }

    @Bean
    public LocalAStarPathfinder localAStarPathfinder(ForesightProperties properties) {
        ForesightProperties.AStar a = properties.getAstar();
        return new LocalAStarPathfinder(a.isEnabled(), a.getCellSizeM(), a.getNfzBufferM());
    }

    @Bean
    public AltitudeReturnForecastPolicy altitudeReturnForecastPolicy(DynamicUncertaintyModel uncertaintyModel) {
        return new AltitudeReturnForecastPolicy(uncertaintyModel);
    }

    @Bean
    public HorizontalCpaEstimator horizontalCpaEstimator(DynamicUncertaintyModel uncertaintyModel) {
        return new HorizontalCpaEstimator(uncertaintyModel);
    }

    @Bean
    public Trajectory4DProjector trajectory4DProjector(
            DynamicUncertaintyModel uncertaintyModel,
            AltitudeReturnForecastPolicy altitudeReturnForecastPolicy) {
        return new Trajectory4DProjector(uncertaintyModel, altitudeReturnForecastPolicy);
    }

    @Bean
    public CandidateDeltaEvaluator candidateDeltaEvaluator(
            DynamicUncertaintyModel uncertaintyModel,
            Trajectory4DProjector trajectory4DProjector) {
        return new CandidateDeltaEvaluator(uncertaintyModel, trajectory4DProjector);
    }

    @Bean
    public LateralBypassPlanner lateralBypassPlanner(LocalAStarPathfinder localAStarPathfinder) {
        return new LateralBypassPlanner(localAStarPathfinder);
    }

    @Bean
    public TacticalDeconflictionSolver tacticalDeconflictionSolver(
            MultiObjectiveCostEvaluator costEvaluator,
            HorizontalCpaEstimator cpaEstimator,
            CandidateDeltaEvaluator deltaEvaluator,
            LateralBypassPlanner bypassPlanner) {
        return new TacticalDeconflictionSolver(costEvaluator, cpaEstimator, deltaEvaluator, bypassPlanner);
    }

    @Bean
    public ForesightRiskScorer foresightRiskScorer(
            DynamicUncertaintyModel uncertaintyModel,
            MultiObjectiveCostEvaluator costEvaluator) {
        return new ForesightRiskScorer(uncertaintyModel, costEvaluator);
    }

    @Bean
    public BriefingRiskEvaluator briefingRiskEvaluator() {
        return new BriefingRiskEvaluator();
    }
}
