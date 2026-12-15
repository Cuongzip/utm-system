package com.utm.externalais;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class ExternalAisAiClockConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public Clock externalAisClock() {
        return Clock.systemUTC();
    }
}
