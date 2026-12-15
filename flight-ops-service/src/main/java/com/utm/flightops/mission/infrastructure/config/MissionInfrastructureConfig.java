package com.utm.flightops.mission.infrastructure.config;

import com.utm.flightops.mission.domain.engine.HubGraphBridge;
import com.utm.flightops.mission.domain.engine.HubStopoverPlanner;
import com.utm.flightops.mission.domain.engine.MissionEnergyCalculator;
import com.utm.flightops.mission.domain.engine.MultiLegRouteSplitter;
import com.utm.flightops.mission.domain.engine.RelayAssignmentOptimizer;
import com.utm.flightops.mission.domain.engine.TemplateVariableInterpolator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MissionInfrastructureConfig {

    @Bean
    public MissionEnergyCalculator missionEnergyCalculator() {
        return new MissionEnergyCalculator();
    }

    @Bean
    public MultiLegRouteSplitter multiLegRouteSplitter(MissionEnergyCalculator missionEnergyCalculator) {
        return new MultiLegRouteSplitter(missionEnergyCalculator);
    }

    @Bean
    public HubGraphBridge hubGraphBridge(MissionEnergyCalculator missionEnergyCalculator) {
        return new HubGraphBridge(missionEnergyCalculator);
    }

    @Bean
    public HubStopoverPlanner hubStopoverPlanner(
            MissionEnergyCalculator missionEnergyCalculator,
            HubGraphBridge hubGraphBridge) {
        return new HubStopoverPlanner(missionEnergyCalculator, hubGraphBridge);
    }

    @Bean
    public RelayAssignmentOptimizer relayAssignmentOptimizer(MissionEnergyCalculator missionEnergyCalculator) {
        return new RelayAssignmentOptimizer(missionEnergyCalculator);
    }

    @Bean
    public TemplateVariableInterpolator templateVariableInterpolator() {
        return new TemplateVariableInterpolator();
    }
}
