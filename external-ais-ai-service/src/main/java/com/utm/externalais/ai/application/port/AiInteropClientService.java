package com.utm.externalais.ai.application.port;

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

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface AiInteropClientService {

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
