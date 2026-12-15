package com.utm.externalais.ai.infrastructure.client;

import com.utm.contracts.common.DegradedData;
import com.utm.externalais.ai.api.viewmodel.client.AdsbAircraftClientVm;
import com.utm.externalais.ai.api.viewmodel.client.AirspaceCheckPathClientVm;
import com.utm.externalais.ai.api.viewmodel.client.AirspaceZoneClientVm;
import com.utm.externalais.ai.api.viewmodel.client.ConflictClientVm;
import com.utm.externalais.ai.api.viewmodel.client.DroneClientVm;
import com.utm.externalais.ai.api.viewmodel.client.EmergencyIncidentClientVm;
import com.utm.externalais.ai.api.viewmodel.client.FlightClientVm;
import com.utm.externalais.ai.api.viewmodel.client.HubClientVm;
import com.utm.externalais.ai.api.viewmodel.client.MetarReportClientVm;
import com.utm.externalais.ai.api.viewmodel.client.NotamItemClientVm;
import com.utm.externalais.ai.api.viewmodel.client.RoutePointVm;
import com.utm.externalais.ai.api.viewmodel.client.TelemetryClientVm;
import com.utm.externalais.ai.api.viewmodel.client.WeatherGoNoGoClientVm;
import com.utm.externalais.ai.application.port.AiInteropClientService;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class AiInteropClientServiceImpl implements AiInteropClientService {

    private final AiFlightOperationsHttpClient flightOpsClient;
    private final AiAirspaceHttpClient airspaceClient;
    private final AiSafetyReadHttpClient safetyClient;
    private final InProcessWeatherAisAdapter weatherAisAdapter;

    public AiInteropClientServiceImpl(
            AiFlightOperationsHttpClient flightOpsClient,
            AiAirspaceHttpClient airspaceClient,
            AiSafetyReadHttpClient safetyClient,
            InProcessWeatherAisAdapter weatherAisAdapter) {
        this.flightOpsClient = flightOpsClient;
        this.airspaceClient = airspaceClient;
        this.safetyClient = safetyClient;
        this.weatherAisAdapter = weatherAisAdapter;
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
        DegradedData<Optional<WeatherGoNoGoClientVm>> result = weatherAisAdapter.fetchWeatherGoNoGo(hubId);
        return result.isAvailable() ? result.data() : Optional.empty();
    }

    @Override
    public List<AdsbAircraftClientVm> getAdsbAircraft() {
        DegradedData<List<AdsbAircraftClientVm>> result = weatherAisAdapter.fetchAdsbAircraft();
        return result.isAvailable() ? result.data() : Collections.emptyList();
    }

    @Override
    public List<NotamItemClientVm> getNotams() {
        DegradedData<List<NotamItemClientVm>> result = weatherAisAdapter.fetchNotams();
        return result.isAvailable() ? result.data() : Collections.emptyList();
    }

    @Override
    public Optional<AirspaceCheckPathClientVm> checkAirspacePath(List<RoutePointVm> points) {
        DegradedData<Optional<AirspaceCheckPathClientVm>> result = airspaceClient.checkAirspacePath(points);
        return result.isAvailable() ? result.data() : Optional.empty();
    }

    @Override
    public List<AirspaceZoneClientVm> getActiveAirspaceZones() {
        DegradedData<List<AirspaceZoneClientVm>> result = airspaceClient.fetchActiveAirspaceZones();
        return result.isAvailable() ? result.data() : Collections.emptyList();
    }

    @Override
    public DegradedData<List<AirspaceZoneClientVm>> fetchActiveAirspaceZones() {
        return airspaceClient.fetchActiveAirspaceZones();
    }

    @Override
    public List<MetarReportClientVm> getMetarReports() {
        DegradedData<List<MetarReportClientVm>> result = weatherAisAdapter.fetchMetarReports();
        return result.isAvailable() ? result.data() : Collections.emptyList();
    }

    @Override
    public DegradedData<List<MetarReportClientVm>> fetchMetarReports() {
        return weatherAisAdapter.fetchMetarReports();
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
}
