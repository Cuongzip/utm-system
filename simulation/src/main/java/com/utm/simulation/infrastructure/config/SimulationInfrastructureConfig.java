package com.utm.simulation.infrastructure.config;

import com.utm.simulation.domain.engine.CorridorRejoinPlanner;
import com.utm.simulation.domain.engine.EmergencyScenarioInjector;
import com.utm.simulation.domain.engine.SimulationStateMachine;
import com.utm.simulation.domain.engine.TrajectoryRoutePlanner;
import com.utm.simulation.domain.engine.UavKinematicsEngine;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class SimulationInfrastructureConfig {

    @Bean
    @ConditionalOnMissingBean
    public Clock simulationClock() {
        return Clock.systemUTC();
    }

    @Bean
    public UavKinematicsEngine uavKinematicsEngine() {
        return new UavKinematicsEngine();
    }

    @Bean
    public EmergencyScenarioInjector emergencyScenarioInjector() {
        return new EmergencyScenarioInjector();
    }

    @Bean
    public SimulationStateMachine simulationStateMachine() {
        return new SimulationStateMachine();
    }

    @Bean
    public TrajectoryRoutePlanner trajectoryRoutePlanner() {
        return new TrajectoryRoutePlanner();
    }

    @Bean
    public CorridorRejoinPlanner corridorRejoinPlanner(TrajectoryRoutePlanner trajectoryRoutePlanner) {
        return new CorridorRejoinPlanner(trajectoryRoutePlanner);
    }
}
