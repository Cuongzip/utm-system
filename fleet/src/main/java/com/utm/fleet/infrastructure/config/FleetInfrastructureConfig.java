package com.utm.fleet.infrastructure.config;

import com.utm.fleet.domain.engine.RebalancingOptimizer;
import com.utm.fleet.domain.engine.UnifiedDroneScoringEngine;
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
    public RebalancingOptimizer rebalancingOptimizer(UnifiedDroneScoringEngine scoringEngine) {
        return new RebalancingOptimizer(scoringEngine);
    }
}
