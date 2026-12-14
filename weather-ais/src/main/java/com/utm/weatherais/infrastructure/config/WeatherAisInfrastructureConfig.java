package com.utm.weatherais.infrastructure.config;

import com.utm.weatherais.domain.policy.AeronauticalGeoPolicy;
import com.utm.weatherais.domain.policy.GoNoGoAssessmentPolicy;
import com.utm.weatherais.domain.policy.MetarTafParser;
import com.utm.weatherais.domain.policy.NotamClassificationPolicy;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class WeatherAisInfrastructureConfig {

    @Bean
    @ConditionalOnMissingBean
    public Clock weatherAisClock() {
        return Clock.systemUTC();
    }

    @Bean
    public MetarTafParser metarTafParser() {
        return new MetarTafParser();
    }

    @Bean
    public GoNoGoAssessmentPolicy goNoGoAssessmentPolicy(MetarTafParser metarTafParser) {
        return new GoNoGoAssessmentPolicy(metarTafParser);
    }

    @Bean
    public NotamClassificationPolicy notamClassificationPolicy() {
        return new NotamClassificationPolicy();
    }

    @Bean
    public AeronauticalGeoPolicy aeronauticalGeoPolicy() {
        return new AeronauticalGeoPolicy();
    }
}
