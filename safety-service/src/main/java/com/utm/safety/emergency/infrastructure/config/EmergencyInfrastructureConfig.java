package com.utm.safety.emergency.infrastructure.config;

import com.utm.safety.emergency.domain.policy.ContingencyActionValidator;
import com.utm.safety.emergency.domain.policy.EmergencyProtocolMatcher;
import com.utm.safety.emergency.domain.policy.TelemetryAnomalyDetector;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class EmergencyInfrastructureConfig {

    @Bean
    public EmergencyProtocolMatcher emergencyProtocolMatcher() {
        return new EmergencyProtocolMatcher();
    }

    @Bean
    public ContingencyActionValidator contingencyActionValidator() {
        return new ContingencyActionValidator();
    }

    @Bean
    public TelemetryAnomalyDetector telemetryAnomalyDetector() {
        return new TelemetryAnomalyDetector();
    }
}
