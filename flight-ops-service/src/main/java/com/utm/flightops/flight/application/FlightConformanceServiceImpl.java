package com.utm.flightops.flight.application;

import com.utm.flightops.flight.api.viewmodel.flight.FlightConformanceVm;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class FlightConformanceServiceImpl implements FlightConformanceService {

    private final ConformanceEvaluationUseCase evaluationUseCase;

    @Override
    public FlightConformanceVm getConformance(String flightId) {
        return evaluationUseCase.getConformance(flightId);
    }

    @Override
    public FlightConformanceVm evaluateFlightConformance(String flightId) {
        return evaluationUseCase.evaluateFlightConformance(flightId);
    }

    @Override
    public void checkActiveFlightsConformance() {
        evaluationUseCase.checkActiveFlightsConformance();
    }

    @Override
    public void recordCommandedAltitudeOverride(String flightId, Double targetAltitudeM) {
        evaluationUseCase.recordCommandedAltitudeOverride(flightId, targetAltitudeM);
    }

    @Override
    public void clearCommandedAltitudeOverride(String flightId) {
        evaluationUseCase.clearCommandedAltitudeOverride(flightId);
    }

    @Override
    public void releaseCommandedAltitudeOverrideWithGrace(String flightId, long graceSeconds) {
        evaluationUseCase.releaseCommandedAltitudeOverrideWithGrace(flightId, graceSeconds);
    }

    @Override
    public void recordContingencyCorridor(String flightId, List<List<Double>> corridorCoordinates) {
        evaluationUseCase.recordContingencyCorridor(flightId, corridorCoordinates);
    }

    @Override
    public void clearContingencyCorridor(String flightId) {
        evaluationUseCase.clearContingencyCorridor(flightId);
    }

    Integer getLastMatchedSegmentIndex(String flightId) {
        return evaluationUseCase.getLastMatchedSegmentIndex(flightId);
    }
}
