package com.utm.simulation;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class SimulationClockConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public Clock simulationClock() {
        return Clock.systemUTC();
    }
}
