package com.utm.telemetrygw.telemetry.infrastructure.config;

import com.utm.telemetrygw.telemetry.domain.policy.AstmTelemetryNormalizationPolicy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class TelemetryInfrastructureConfig {

    @Bean
    public AstmTelemetryNormalizationPolicy astmTelemetryNormalizationPolicy() {
        return new AstmTelemetryNormalizationPolicy();
    }
}
