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

import java.time.ZonedDateTime;
import java.util.List;

public interface FlightService {

    FlightListVm getFlights(String status, String authorizationStatus, String pilotId, String droneId,
            String executionId, int limit, int offset);

    default FlightListVm getFlights(String status, String authorizationStatus, String pilotId, String droneId,
            String executionId, String hubId, String flightType, int limit, int offset) {
        return getFlights(status, authorizationStatus, pilotId, droneId, executionId, limit, offset);
    }

    default FlightListVm getFlights(String status, String authorizationStatus, String pilotId, String droneId,
            String executionId, String hubId, String flightType, ZonedDateTime from, ZonedDateTime to,
            int limit, int offset) {
        return getFlights(status, authorizationStatus, pilotId, droneId, executionId, hubId, flightType, limit, offset);
    }

    default FlightListVm getFlights(String status, String authorizationStatus, String pilotId, String droneId,
            int limit, int offset) {
        return getFlights(status, authorizationStatus, pilotId, droneId, null, limit, offset);
    }

    List<FlightVm> getAllFlights(String status, String pilotId, String droneId);

    FlightVm getFlightById(String id);

    default FlightListVm getFlightsByIds(List<String> ids) {
        return FlightListVm.of(List.of(), 0);
    }

    FlightVm createFlight(FlightPostVm flightPostVm);

    FlightVm updateFlight(String id, FlightPutVm flightPutVm);

    FlightVm authorizeFlight(String id);

    FlightVm rejectFlight(String id, FlightRejectVm rejectVm);

    FlightVm startFlight(String id);

    FlightVm completeFlight(String id);

    default FlightVm completeFlight(String id, String landingHubId) {
        return completeFlight(id);
    }

    FlightVm abortFlight(String id, FlightAbortVm abortVm);

    default FlightVm divertFlight(String id, String targetHubId, String reason) {
        throw new UnsupportedOperationException("divertFlight not implemented");
    }

    default FlightVm returnToHome(String id, String reason) {
        throw new UnsupportedOperationException("returnToHome not implemented");
    }

    default FlightVm returnToHome(String id, String reason, List<List<Double>> explicitCorridor) {
        return returnToHome(id, reason);
    }

    default FlightContingencyActionVm executeReturnToHome(String id, FlightRthPostVm request) {
        throw new UnsupportedOperationException("executeReturnToHome not implemented");
    }

    default FlightContingencyActionVm executeDivert(String id, FlightDivertPostVm request) {
        throw new UnsupportedOperationException("executeDivert not implemented");
    }

    default FlightVm resumePlannedRoute(String id) {
        throw new UnsupportedOperationException("resumePlannedRoute not implemented");
    }

    default FlightVm updateActiveCruisingAltitude(String id, double targetAltitudeM) {
        throw new UnsupportedOperationException("updateActiveCruisingAltitude not implemented");
    }

    default FlightVm tacticalGoto(String id, double targetLat, double targetLon, Double targetAltM) {
        throw new UnsupportedOperationException("tacticalGoto not implemented");
    }

    default SoraAssessmentVm assessFlightSora(String id) {
        throw new UnsupportedOperationException("assessFlightSora not implemented");
    }
}
