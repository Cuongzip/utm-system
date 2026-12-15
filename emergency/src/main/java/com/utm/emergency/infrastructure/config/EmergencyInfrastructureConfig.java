package com.utm.emergency.infrastructure.config;

import com.utm.emergency.domain.policy.ContingencyActionValidator;
import com.utm.emergency.domain.policy.EmergencyProtocolMatcher;
import com.utm.emergency.domain.policy.TelemetryAnomalyDetector;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class EmergencyInfrastructureConfig {

    @Bean
    public Clock emergencyClock() {
        return Clock.systemUTC();
    }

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
