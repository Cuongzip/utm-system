package com.utm.externalais.ai.infrastructure.config;

import com.utm.externalais.ai.domain.BriefingRiskEvaluator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AiDomainConfig {

    @Bean
    public BriefingRiskEvaluator briefingRiskEvaluator() {
        return new BriefingRiskEvaluator();
    }
}
