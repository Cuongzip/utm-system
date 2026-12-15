package com.utm.intelligence.infrastructure.config;

import com.utm.intelligence.ai.domain.BriefingRiskEvaluator;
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
    public BriefingRiskEvaluator briefingRiskEvaluator() {
        return new BriefingRiskEvaluator();
    }
}
