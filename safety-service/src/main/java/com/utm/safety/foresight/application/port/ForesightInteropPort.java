package com.utm.safety.foresight.application.port;

import com.utm.contracts.common.DegradedData;
import com.utm.safety.foresight.api.viewmodel.client.AdsbAircraftClientVm;
import com.utm.safety.foresight.api.viewmodel.client.AirspaceCheckPathClientVm;
import com.utm.safety.foresight.api.viewmodel.client.AirspaceZoneClientVm;
import com.utm.safety.foresight.api.viewmodel.client.FlightClientVm;
import com.utm.safety.foresight.api.viewmodel.client.MetarReportClientVm;
import com.utm.safety.foresight.api.viewmodel.client.RoutePointVm;
import com.utm.safety.foresight.api.viewmodel.client.TelemetryClientVm;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface ForesightInteropPort {

    Optional<FlightClientVm> getFlightById(String flightId);

    List<FlightClientVm> getFlights(String status, String hubId);

    Optional<TelemetryClientVm> getLatestTelemetryByFlight(String flightId);

    default List<TelemetryClientVm> getActiveTelemetry() {
        return Collections.emptyList();
    }

    List<AdsbAircraftClientVm> getAdsbAircraft();

    Optional<AirspaceCheckPathClientVm> checkAirspacePath(List<RoutePointVm> points);

    default List<AirspaceZoneClientVm> getActiveAirspaceZones() {
        return Collections.emptyList();
    }

    default List<MetarReportClientVm> getMetarReports() {
        return Collections.emptyList();
    }

    default boolean sendDroneCommand(
            String droneId,
            String flightId,
            String commandType,
            int priority,
            Map<String, Object> parameters) {
        return false;
    }

    default void resolveConflictsForFlight(String flightId, String strategy, Map<String, Object> actions) {
        resolveConflictsForFlight(flightId, null, strategy, actions);
    }

    default void resolveConflictsForFlight(
            String flightId,
            String partnerFlightId,
            String strategy,
            Map<String, Object> actions) {
    }

    default DegradedData<List<AirspaceZoneClientVm>> fetchActiveAirspaceZones() {
        return DegradedData.live(getActiveAirspaceZones());
    }

    default DegradedData<List<MetarReportClientVm>> fetchMetarReports() {
        return DegradedData.live(getMetarReports());
    }

    default DegradedData<List<FlightClientVm>> fetchFlights(String status, String hubId) {
        return DegradedData.live(getFlights(status, hubId));
    }
}
