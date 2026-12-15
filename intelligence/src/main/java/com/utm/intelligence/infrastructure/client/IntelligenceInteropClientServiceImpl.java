package com.utm.intelligence.infrastructure.client;

import com.utm.contracts.common.DegradedData;
import com.utm.intelligence.demo.infrastructure.client.DemoFlightLauncherHttpClient;
import com.utm.intelligence.demo.infrastructure.client.DemoScenarioCleanupHttpClient;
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
import com.utm.intelligence.shared.port.IntelligenceInteropClientService;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class IntelligenceInteropClientServiceImpl implements IntelligenceInteropClientService {

    private final FlightOperationsHttpClient flightOpsClient;
    private final AirspaceWeatherHttpClient airspaceWeatherClient;
    private final SafetyCoordinationHttpClient safetyClient;
    private final DemoFlightLauncherHttpClient demoLauncherClient;
    private final DemoScenarioCleanupHttpClient demoCleanupClient;

    public IntelligenceInteropClientServiceImpl(
            FlightOperationsHttpClient flightOpsClient,
            AirspaceWeatherHttpClient airspaceWeatherClient,
            SafetyCoordinationHttpClient safetyClient,
            DemoFlightLauncherHttpClient demoLauncherClient,
            DemoScenarioCleanupHttpClient demoCleanupClient) {
        this.flightOpsClient = flightOpsClient;
        this.airspaceWeatherClient = airspaceWeatherClient;
        this.safetyClient = safetyClient;
        this.demoLauncherClient = demoLauncherClient;
        this.demoCleanupClient = demoCleanupClient;
    }

    @Override
    public Optional<FlightClientVm> getFlightById(String flightId) {
        DegradedData<Optional<FlightClientVm>> result = flightOpsClient.fetchFlightById(flightId);
        return result.isAvailable() ? result.data() : Optional.empty();
    }

    @Override
    public List<FlightClientVm> getFlights(String status, String hubId) {
        DegradedData<List<FlightClientVm>> result = flightOpsClient.fetchFlights(status, hubId);
        return result.isAvailable() ? result.data() : Collections.emptyList();
    }

    @Override
    public DegradedData<List<FlightClientVm>> fetchFlights(String status, String hubId) {
        return flightOpsClient.fetchFlights(status, hubId);
    }

    @Override
    public Optional<HubClientVm> getHubById(String hubId) {
        DegradedData<Optional<HubClientVm>> result = flightOpsClient.fetchHubById(hubId);
        return result.isAvailable() ? result.data() : Optional.empty();
    }

    @Override
    public List<HubClientVm> getAllHubs() {
        DegradedData<List<HubClientVm>> result = flightOpsClient.fetchAllHubs();
        return result.isAvailable() ? result.data() : Collections.emptyList();
    }

    @Override
    public List<DroneClientVm> getAllDrones() {
        DegradedData<List<DroneClientVm>> result = flightOpsClient.fetchAllDrones();
        return result.isAvailable() ? result.data() : Collections.emptyList();
    }

    @Override
    public Optional<TelemetryClientVm> getLatestTelemetryByFlight(String flightId) {
        DegradedData<Optional<TelemetryClientVm>> result = flightOpsClient.fetchLatestTelemetryByFlight(flightId);
        return result.isAvailable() ? result.data() : Optional.empty();
    }

    @Override
    public List<TelemetryClientVm> getActiveTelemetry() {
        DegradedData<List<TelemetryClientVm>> result = flightOpsClient.fetchActiveTelemetry();
        return result.isAvailable() ? result.data() : Collections.emptyList();
    }

    @Override
    public Optional<WeatherGoNoGoClientVm> getWeatherGoNoGo(String hubId) {
        DegradedData<Optional<WeatherGoNoGoClientVm>> result = airspaceWeatherClient.fetchWeatherGoNoGo(hubId);
        return result.isAvailable() ? result.data() : Optional.empty();
    }

    @Override
    public List<AdsbAircraftClientVm> getAdsbAircraft() {
        DegradedData<List<AdsbAircraftClientVm>> result = airspaceWeatherClient.fetchAdsbAircraft();
        return result.isAvailable() ? result.data() : Collections.emptyList();
    }

    @Override
    public List<NotamItemClientVm> getNotams() {
        DegradedData<List<NotamItemClientVm>> result = airspaceWeatherClient.fetchNotams();
        return result.isAvailable() ? result.data() : Collections.emptyList();
    }

    @Override
    public Optional<AirspaceCheckPathClientVm> checkAirspacePath(List<RoutePointVm> points) {
        DegradedData<Optional<AirspaceCheckPathClientVm>> result = airspaceWeatherClient.checkAirspacePath(points);
        return result.isAvailable() ? result.data() : Optional.empty();
    }

    @Override
    public List<AirspaceZoneClientVm> getActiveAirspaceZones() {
        DegradedData<List<AirspaceZoneClientVm>> result = airspaceWeatherClient.fetchActiveAirspaceZones();
        return result.isAvailable() ? result.data() : Collections.emptyList();
    }

    @Override
    public DegradedData<List<AirspaceZoneClientVm>> fetchActiveAirspaceZones() {
        return airspaceWeatherClient.fetchActiveAirspaceZones();
    }

    @Override
    public List<MetarReportClientVm> getMetarReports() {
        DegradedData<List<MetarReportClientVm>> result = airspaceWeatherClient.fetchMetarReports();
        return result.isAvailable() ? result.data() : Collections.emptyList();
    }

    @Override
    public DegradedData<List<MetarReportClientVm>> fetchMetarReports() {
        return airspaceWeatherClient.fetchMetarReports();
    }

    @Override
    public List<ConflictClientVm> getActiveConflicts() {
        DegradedData<List<ConflictClientVm>> result = safetyClient.fetchActiveConflicts();
        return result.isAvailable() ? result.data() : Collections.emptyList();
    }

    @Override
    public List<EmergencyIncidentClientVm> getEmergencyIncidents(boolean activeOnly) {
        DegradedData<List<EmergencyIncidentClientVm>> result = safetyClient.fetchEmergencyIncidents(activeOnly);
        return result.isAvailable() ? result.data() : Collections.emptyList();
    }

    @Override
    public Map<String, Object> getFleetOverview() {
        DegradedData<Map<String, Object>> result = flightOpsClient.fetchFleetOverview();
        return result.isAvailable() ? result.data() : Map.of("status", "unavailable");
    }

    @Override
    public DegradedData<Map<String, Object>> fetchFleetOverview() {
        return flightOpsClient.fetchFleetOverview();
    }

    @Override
    public Optional<LaunchedDemoFlightVm> createAndLaunchDemoFlight(DemoFlightLaunchSpec spec) {
        DegradedData<Optional<LaunchedDemoFlightVm>> result = demoLauncherClient.createAndLaunchDemoFlight(spec);
        return result.isAvailable() ? result.data() : Optional.empty();
    }

    @Override
    public boolean sendDroneCommand(
            String droneId,
            String flightId,
            String commandType,
            int priority,
            Map<String, Object> parameters) {
        DegradedData<Boolean> result = safetyClient.sendDroneCommand(droneId, flightId, commandType, priority, parameters);
        return result.isAvailable() && Boolean.TRUE.equals(result.data());
    }

    @Override
    public void resolveConflictsForFlight(
            String flightId,
            String partnerFlightId,
            String strategy,
            Map<String, Object> actions) {
        safetyClient.resolveConflictsForFlight(flightId, partnerFlightId, strategy, actions);
    }

    @Override
    public void cleanupDemoScenario(
            Collection<String> trackedFlightIds,
            Map<String, String> trackedDroneHubs) {
        demoCleanupClient.cleanupDemoScenario(trackedFlightIds, trackedDroneHubs);
    }

    @Override
    public void resetForesightTacticalState() {
        safetyClient.resetForesightTacticalState();
    }
}
