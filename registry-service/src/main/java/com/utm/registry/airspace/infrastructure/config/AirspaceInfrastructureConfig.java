package com.utm.registry.airspace.infrastructure.config;

import com.utm.registry.airspace.domain.engine.AirspaceScheduleEvaluator;
import com.utm.registry.airspace.domain.engine.Ed269RestrictionPolicy;
import com.utm.registry.airspace.domain.engine.PolygonSpatialEngine;
import com.utm.registry.airspace.domain.engine.PolylineSampler;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class AirspaceInfrastructureConfig {

    @Bean
    @ConditionalOnMissingBean
    public Clock airspaceClock() {
        return Clock.systemUTC();
    }

    @Bean
    public PolygonSpatialEngine polygonSpatialEngine() {
        return new PolygonSpatialEngine();
    }

    @Bean
    public PolylineSampler polylineSampler() {
        return new PolylineSampler();
    }

    @Bean
    public AirspaceScheduleEvaluator airspaceScheduleEvaluator() {
        return new AirspaceScheduleEvaluator();
    }

    @Bean
    public Ed269RestrictionPolicy ed269RestrictionPolicy(AirspaceScheduleEvaluator scheduleEvaluator) {
        return new Ed269RestrictionPolicy(scheduleEvaluator);
    }
}
