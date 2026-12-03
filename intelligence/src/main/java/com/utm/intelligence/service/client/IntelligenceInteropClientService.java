package com.utm.intelligence.service.client;

import com.utm.intelligence.viewmodel.IntelligenceDtos.AdsbAircraftClientVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.AirspaceCheckPathClientVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.ConflictClientVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.DemoFlightLaunchSpec;
import com.utm.intelligence.viewmodel.IntelligenceDtos.DroneClientVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.EmergencyIncidentClientVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.FlightClientVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.HubClientVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.LaunchedDemoFlightVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.NotamItemClientVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.RoutePointVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.TelemetryClientVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.WeatherGoNoGoClientVm;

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
    }

    default void cleanupDemoScenario(
            Collection<String> trackedFlightIds,
            Map<String, String> trackedDroneHubs) {
    }
}
