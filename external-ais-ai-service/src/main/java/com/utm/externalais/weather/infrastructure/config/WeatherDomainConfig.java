package com.utm.externalais.weather.infrastructure.config;

import com.utm.externalais.weather.domain.policy.AeronauticalGeoPolicy;
import com.utm.externalais.weather.domain.policy.GoNoGoAssessmentPolicy;
import com.utm.externalais.weather.domain.policy.MetarTafParser;
import com.utm.externalais.weather.domain.policy.NotamClassificationPolicy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class WeatherDomainConfig {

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
