package com.utm.safety;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class SafetyClockConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public Clock safetyClock() {
        return Clock.systemUTC();
    }
}
