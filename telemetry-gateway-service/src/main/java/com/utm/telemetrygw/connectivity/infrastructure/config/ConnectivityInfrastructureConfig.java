package com.utm.telemetrygw.connectivity.infrastructure.config;

import com.utm.telemetrygw.connectivity.domain.policy.AdaptiveRatePolicy;
import com.utm.telemetrygw.connectivity.domain.policy.CommandPriorityPolicy;
import com.utm.telemetrygw.connectivity.domain.policy.MavlinkMissionGeometryPolicy;
import com.utm.telemetrygw.connectivity.domain.policy.TelemetryProtocolNormalizer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class ConnectivityInfrastructureConfig {

    @Bean
    @ConditionalOnMissingBean
    public Clock connectivityClock() {
        return Clock.systemUTC();
    }

    @Bean
    public TelemetryProtocolNormalizer telemetryProtocolNormalizer() {
        return new TelemetryProtocolNormalizer();
    }

    @Bean
    public AdaptiveRatePolicy adaptiveRatePolicy() {
        return new AdaptiveRatePolicy();
    }

    @Bean
    public CommandPriorityPolicy commandPriorityPolicy() {
        return new CommandPriorityPolicy();
    }

    @Bean
    public MavlinkMissionGeometryPolicy mavlinkMissionGeometryPolicy() {
        return new MavlinkMissionGeometryPolicy();
    }
}
