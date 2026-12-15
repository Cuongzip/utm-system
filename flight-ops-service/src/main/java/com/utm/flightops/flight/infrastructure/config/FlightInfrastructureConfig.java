package com.utm.flightops.flight.infrastructure.config;

import com.utm.flightops.flight.domain.engine.ConformanceEnvelopeEvaluator;
import com.utm.flightops.flight.domain.engine.ConformanceHysteresisPolicy;
import com.utm.flightops.flight.domain.engine.FlightContingencyCalculator;
import com.utm.flightops.flight.domain.engine.FlightEnergyCalculator;
import com.utm.flightops.flight.domain.engine.FlightStateMachine;
import com.utm.flightops.flight.domain.engine.HubRouteAnchoringEngine;
import com.utm.flightops.flight.domain.engine.RouteGeometryCompiler;
import com.utm.flightops.flight.domain.engine.SoraAssessmentEngine;
import com.utm.flightops.flight.domain.engine.TakeoffActivationGate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class FlightInfrastructureConfig {

    @Bean
    public FlightStateMachine flightStateMachine() {
        return new FlightStateMachine();
    }

    @Bean
    public TakeoffActivationGate takeoffActivationGate() {
        return new TakeoffActivationGate();
    }

    @Bean
    public RouteGeometryCompiler routeGeometryCompiler() {
        return new RouteGeometryCompiler();
    }

    @Bean
    public HubRouteAnchoringEngine hubRouteAnchoringEngine() {
        return new HubRouteAnchoringEngine();
    }

    @Bean
    public ConformanceHysteresisPolicy conformanceHysteresisPolicy() {
        return new ConformanceHysteresisPolicy();
    }

    @Bean
    public ConformanceEnvelopeEvaluator conformanceEnvelopeEvaluator() {
        return new ConformanceEnvelopeEvaluator();
    }

    @Bean
    public SoraAssessmentEngine soraAssessmentEngine() {
        return new SoraAssessmentEngine();
    }

    @Bean
    public FlightEnergyCalculator flightEnergyCalculator() {
        return new FlightEnergyCalculator();
    }

    @Bean
    public FlightContingencyCalculator flightContingencyCalculator() {
        return new FlightContingencyCalculator();
    }
}
