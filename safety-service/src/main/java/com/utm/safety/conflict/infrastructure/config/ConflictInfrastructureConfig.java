package com.utm.safety.conflict.infrastructure.config;

import com.utm.safety.conflict.domain.policy.AcasVerticalCoordinator;
import com.utm.safety.conflict.domain.policy.AirspaceBreachClassifier;
import com.utm.safety.conflict.domain.policy.LiveSeparationEvaluator;
import com.utm.safety.conflict.domain.policy.PairPersistencePolicy;
import com.utm.safety.conflict.domain.policy.ResolutionRuleAdvisor;
import com.utm.safety.conflict.domain.policy.SeraPriorityPolicy;
import com.utm.contracts.trajectory.Trajectory4DEngine;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ConflictInfrastructureConfig {

    @Bean
    public Trajectory4DEngine trajectory4DEngine() {
        return new Trajectory4DEngine();
    }

    @Bean
    public SeraPriorityPolicy seraPriorityPolicy() {
        return new SeraPriorityPolicy();
    }

    @Bean
    public AcasVerticalCoordinator acasVerticalCoordinator() {
        return new AcasVerticalCoordinator();
    }

    @Bean
    public LiveSeparationEvaluator liveSeparationEvaluator(
            Trajectory4DEngine trajectory4DEngine,
            SeraPriorityPolicy seraPriorityPolicy,
            AcasVerticalCoordinator acasVerticalCoordinator) {
        return new LiveSeparationEvaluator(trajectory4DEngine, seraPriorityPolicy, acasVerticalCoordinator);
    }

    @Bean
    public PairPersistencePolicy pairPersistencePolicy() {
        return new PairPersistencePolicy();
    }

    @Bean
    public AirspaceBreachClassifier airspaceBreachClassifier(LiveSeparationEvaluator liveSeparationEvaluator) {
        return new AirspaceBreachClassifier(liveSeparationEvaluator);
    }

    @Bean
    public ResolutionRuleAdvisor resolutionRuleAdvisor(LiveSeparationEvaluator liveSeparationEvaluator) {
        return new ResolutionRuleAdvisor(liveSeparationEvaluator);
    }
}
