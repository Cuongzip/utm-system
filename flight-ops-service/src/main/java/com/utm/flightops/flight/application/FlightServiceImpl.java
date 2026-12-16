package com.utm.flightops.flight.application;

import com.utm.flightops.flight.api.viewmodel.flight.FlightAbortVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightContingencyActionVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightDivertPostVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightListVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightPostVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightPutVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightRejectVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightRthPostVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightVm;
import com.utm.flightops.flight.api.viewmodel.flight.SoraAssessmentVm;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.time.ZonedDateTime;
import java.util.List;

@Service
public class FlightServiceImpl implements FlightService {

    private final FlightQueryUseCase queryUseCase;
    private final FlightCrudUseCase crudUseCase;
    private final FlightAuthorizationUseCase authorizationUseCase;
    private final FlightExecutionUseCase executionUseCase;
    private final FlightContingencyUseCase contingencyUseCase;
    private final FlightTacticalControlUseCase tacticalControlUseCase;
    private final ObjectProvider<SoraAssessmentService> soraServiceProvider;

    public FlightServiceImpl(
            FlightQueryUseCase queryUseCase,
            FlightCrudUseCase crudUseCase,
            FlightAuthorizationUseCase authorizationUseCase,
            FlightExecutionUseCase executionUseCase,
            FlightContingencyUseCase contingencyUseCase,
            FlightTacticalControlUseCase tacticalControlUseCase,
            ObjectProvider<SoraAssessmentService> soraServiceProvider) {
        this.queryUseCase = queryUseCase;
        this.crudUseCase = crudUseCase;
        this.authorizationUseCase = authorizationUseCase;
        this.executionUseCase = executionUseCase;
        this.contingencyUseCase = contingencyUseCase;
        this.tacticalControlUseCase = tacticalControlUseCase;
        this.soraServiceProvider = soraServiceProvider;
    }

    @Override
    public FlightListVm getFlights(String status, String authorizationStatus, String pilotId, String droneId,
            String executionId, int limit, int offset) {
        return queryUseCase.getFlights(status, authorizationStatus, pilotId, droneId, executionId,
                null, null, null, null, limit, offset);
    }

    @Override
    public FlightListVm getFlights(String status, String authorizationStatus, String pilotId, String droneId,
            String executionId, String hubId, String flightType, int limit, int offset) {
        return queryUseCase.getFlights(status, authorizationStatus, pilotId, droneId, executionId,
                hubId, flightType, null, null, limit, offset);
    }

    @Override
    public FlightListVm getFlights(String status, String authorizationStatus, String pilotId, String droneId,
            String executionId, String hubId, String flightType, ZonedDateTime from, ZonedDateTime to,
            int limit, int offset) {
        return queryUseCase.getFlights(status, authorizationStatus, pilotId, droneId, executionId,
                hubId, flightType, from, to, limit, offset);
    }

    @Override
    public List<FlightVm> getAllFlights(String status, String pilotId, String droneId) {
        return queryUseCase.getAllFlights(status, pilotId, droneId);
    }

    @Override
    public FlightVm getFlightById(String id) {
        return queryUseCase.getFlightById(id);
    }

    @Override
    public FlightListVm getFlightsByIds(List<String> ids) {
        return queryUseCase.getFlightsByIds(ids);
    }

    @Override
    public FlightVm createFlight(FlightPostVm flightPostVm) {
        return crudUseCase.createFlight(flightPostVm);
    }

    @Override
    public FlightVm updateFlight(String id, FlightPutVm flightPutVm) {
        return crudUseCase.updateFlight(id, flightPutVm);
    }

    @Override
    public FlightVm authorizeFlight(String id) {
        return authorizationUseCase.authorizeFlight(id);
    }

    @Override
    public FlightVm rejectFlight(String id, FlightRejectVm rejectVm) {
        return authorizationUseCase.rejectFlight(id, rejectVm);
    }

    @Override
    public FlightVm startFlight(String id) {
        return executionUseCase.startFlight(id);
    }

    @Override
    public FlightVm completeFlight(String id) {
        return executionUseCase.completeFlight(id, null);
    }

    @Override
    public FlightVm completeFlight(String id, String landingHubId) {
        return executionUseCase.completeFlight(id, landingHubId);
    }

    @Override
    public FlightVm abortFlight(String id, FlightAbortVm abortVm) {
        return executionUseCase.abortFlight(id, abortVm);
    }

    @Override
    public FlightVm divertFlight(String id, String targetHubId, String reason) {
        return tacticalControlUseCase.divertFlight(id, targetHubId, reason);
    }

    @Override
    public FlightVm returnToHome(String id, String reason) {
        return tacticalControlUseCase.returnToHome(id, reason, null);
    }

    @Override
    public FlightVm returnToHome(String id, String reason, List<List<Double>> explicitCorridor) {
        return tacticalControlUseCase.returnToHome(id, reason, explicitCorridor);
    }

    @Override
    public FlightContingencyActionVm executeReturnToHome(String id, FlightRthPostVm request) {
        return contingencyUseCase.executeReturnToHome(id, request);
    }

    @Override
    public FlightContingencyActionVm executeDivert(String id, FlightDivertPostVm request) {
        return contingencyUseCase.executeDivert(id, request);
    }

    @Override
    public FlightVm resumePlannedRoute(String id) {
        return tacticalControlUseCase.resumePlannedRoute(id);
    }

    @Override
    public FlightVm updateActiveCruisingAltitude(String id, double targetAltitudeM) {
        return tacticalControlUseCase.updateActiveCruisingAltitude(id, targetAltitudeM);
    }

    @Override
    public FlightVm tacticalGoto(String id, double targetLat, double targetLon, Double targetAltM) {
        return tacticalControlUseCase.tacticalGoto(id, targetLat, targetLon, targetAltM);
    }

    @Override
    public SoraAssessmentVm assessFlightSora(String id) {
        SoraAssessmentService soraService = soraServiceProvider != null ? soraServiceProvider.getIfAvailable() : null;
        if (soraService == null) {
            throw new UnsupportedOperationException("SoraAssessmentService is not configured");
        }
        return soraService.assessAndPersistFlight(id);
    }
}
