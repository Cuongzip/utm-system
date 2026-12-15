package com.utm.flightops.fleet.infrastructure.config;

import com.utm.flightops.fleet.domain.engine.RebalancingOptimizer;
import com.utm.flightops.fleet.domain.engine.UnifiedDroneScoringEngine;
import com.utm.flightops.fleet.domain.engine.UnifiedMissionLegScoringEngine;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class FleetInfrastructureConfig {

    @Bean
    @ConditionalOnMissingBean
    public Clock fleetClock() {
        return Clock.systemUTC();
    }

    @Bean
    public UnifiedDroneScoringEngine unifiedDroneScoringEngine() {
        return new UnifiedDroneScoringEngine();
    }

    @Bean
    public UnifiedMissionLegScoringEngine unifiedMissionLegScoringEngine() {
        return new UnifiedMissionLegScoringEngine();
    }

    @Bean
    public RebalancingOptimizer rebalancingOptimizer(UnifiedDroneScoringEngine scoringEngine) {
        return new RebalancingOptimizer(scoringEngine);
    }
}
