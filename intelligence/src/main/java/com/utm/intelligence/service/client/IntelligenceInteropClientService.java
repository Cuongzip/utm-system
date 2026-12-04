package com.utm.intelligence.service.client;

import com.utm.intelligence.viewmodel.client.AdsbAircraftClientVm;
import com.utm.intelligence.viewmodel.client.AirspaceCheckPathClientVm;
import com.utm.intelligence.viewmodel.client.AirspaceZoneClientVm;
import com.utm.intelligence.viewmodel.client.ConflictClientVm;
import com.utm.intelligence.viewmodel.client.DemoFlightLaunchSpec;
import com.utm.intelligence.viewmodel.client.DroneClientVm;
import com.utm.intelligence.viewmodel.client.EmergencyIncidentClientVm;
import com.utm.intelligence.viewmodel.client.FlightClientVm;
import com.utm.intelligence.viewmodel.client.HubClientVm;
import com.utm.intelligence.viewmodel.client.LaunchedDemoFlightVm;
import com.utm.intelligence.viewmodel.client.MetarReportClientVm;
import com.utm.intelligence.viewmodel.client.NotamItemClientVm;
import com.utm.intelligence.viewmodel.client.RoutePointVm;
import com.utm.intelligence.viewmodel.client.TelemetryClientVm;
import com.utm.intelligence.viewmodel.client.WeatherGoNoGoClientVm;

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
}
