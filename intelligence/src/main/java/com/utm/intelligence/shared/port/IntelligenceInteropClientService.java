package com.utm.intelligence.shared.port;

import com.utm.contracts.common.DegradedData;
import com.utm.intelligence.shared.model.AdsbAircraftClientVm;
import com.utm.intelligence.shared.model.AirspaceCheckPathClientVm;
import com.utm.intelligence.shared.model.AirspaceZoneClientVm;
import com.utm.intelligence.shared.model.ConflictClientVm;
import com.utm.intelligence.shared.model.DemoFlightLaunchSpec;
import com.utm.intelligence.shared.model.DroneClientVm;
import com.utm.intelligence.shared.model.EmergencyIncidentClientVm;
import com.utm.intelligence.shared.model.FlightClientVm;
import com.utm.intelligence.shared.model.HubClientVm;
import com.utm.intelligence.shared.model.LaunchedDemoFlightVm;
import com.utm.intelligence.shared.model.MetarReportClientVm;
import com.utm.intelligence.shared.model.NotamItemClientVm;
import com.utm.intelligence.shared.model.RoutePointVm;
import com.utm.intelligence.shared.model.TelemetryClientVm;
import com.utm.intelligence.shared.model.WeatherGoNoGoClientVm;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface IntelligenceInteropClientService {

    Optional<FlightClientVm> getFlightById(String flightId);

    List<FlightClientVm> getFlights(String status, String hubId);

    Optional<HubClientVm> getHubById(String hubId);

    List<HubClientVm> getAllHubs();

    List<DroneClientVm> getAllDrones();

    Optional<TelemetryClientVm> getLatestTelemetryByFlight(String flightId);

    default List<TelemetryClientVm> getActiveTelemetry() {
        return Collections.emptyList();
    }

    Optional<WeatherGoNoGoClientVm> getWeatherGoNoGo(String hubId);

    List<AdsbAircraftClientVm> getAdsbAircraft();

    List<NotamItemClientVm> getNotams();

    Optional<AirspaceCheckPathClientVm> checkAirspacePath(List<RoutePointVm> points);

    default List<AirspaceZoneClientVm> getActiveAirspaceZones() {
        return Collections.emptyList();
    }

    default List<MetarReportClientVm> getMetarReports() {
        return Collections.emptyList();
    }

    List<ConflictClientVm> getActiveConflicts();

    List<EmergencyIncidentClientVm> getEmergencyIncidents(boolean activeOnly);

    Map<String, Object> getFleetOverview();

    default Optional<LaunchedDemoFlightVm> createAndLaunchDemoFlight(DemoFlightLaunchSpec spec) {
        return Optional.empty();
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

    default void cleanupDemoScenario(
            Collection<String> trackedFlightIds,
            Map<String, String> trackedDroneHubs) {
    }

    default void resetForesightTacticalState() {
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

    default DegradedData<Map<String, Object>> fetchFleetOverview() {
        return DegradedData.live(getFleetOverview());
    }
}
