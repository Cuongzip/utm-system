package com.utm.safety.foresight.infrastructure.client;

import com.utm.contracts.common.DegradedData;
import com.utm.safety.conflict.api.ConflictCoordinationPort;
import com.utm.safety.foresight.api.viewmodel.client.AdsbAircraftClientVm;
import com.utm.safety.foresight.api.viewmodel.client.AirspaceCheckPathClientVm;
import com.utm.safety.foresight.api.viewmodel.client.AirspaceZoneClientVm;
import com.utm.safety.foresight.api.viewmodel.client.FlightClientVm;
import com.utm.safety.foresight.api.viewmodel.client.MetarReportClientVm;
import com.utm.safety.foresight.api.viewmodel.client.RoutePointVm;
import com.utm.safety.foresight.api.viewmodel.client.TelemetryClientVm;
import com.utm.safety.foresight.application.port.ForesightInteropPort;
import com.utm.safety.foresight.infrastructure.redis.RedisForesightAisReader;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class ForesightInteropAdapter implements ForesightInteropPort {

    private final ForesightTierHttpClient tierHttpClient;
    private final RedisForesightAisReader aisReader;
    private final ConflictCoordinationPort conflictCoordinationPort;

    public ForesightInteropAdapter(
            ForesightTierHttpClient tierHttpClient,
            RedisForesightAisReader aisReader,
            ConflictCoordinationPort conflictCoordinationPort) {
        this.tierHttpClient = tierHttpClient;
        this.aisReader = aisReader;
        this.conflictCoordinationPort = conflictCoordinationPort;
    }

    @Override
    public Optional<FlightClientVm> getFlightById(String flightId) {
        DegradedData<Optional<FlightClientVm>> result = tierHttpClient.fetchFlightById(flightId);
        return result.isAvailable() ? result.data() : Optional.empty();
    }

    @Override
    public List<FlightClientVm> getFlights(String status, String hubId) {
        DegradedData<List<FlightClientVm>> result = tierHttpClient.fetchFlights(status, hubId);
        return result.isAvailable() ? result.data() : Collections.emptyList();
    }

    @Override
    public DegradedData<List<FlightClientVm>> fetchFlights(String status, String hubId) {
        return tierHttpClient.fetchFlights(status, hubId);
    }

    @Override
    public Optional<TelemetryClientVm> getLatestTelemetryByFlight(String flightId) {
        DegradedData<Optional<TelemetryClientVm>> result = tierHttpClient.fetchLatestTelemetryByFlight(flightId);
        return result.isAvailable() ? result.data() : Optional.empty();
    }

    @Override
    public List<TelemetryClientVm> getActiveTelemetry() {
        DegradedData<List<TelemetryClientVm>> result = tierHttpClient.fetchActiveTelemetry();
        return result.isAvailable() ? result.data() : Collections.emptyList();
    }

    @Override
    public List<AdsbAircraftClientVm> getAdsbAircraft() {
        DegradedData<List<AdsbAircraftClientVm>> result = aisReader.fetchAdsbAircraft();
        return result.isAvailable() ? result.data() : Collections.emptyList();
    }

    @Override
    public Optional<AirspaceCheckPathClientVm> checkAirspacePath(List<RoutePointVm> points) {
        DegradedData<Optional<AirspaceCheckPathClientVm>> result = tierHttpClient.checkAirspacePath(points);
        return result.isAvailable() ? result.data() : Optional.empty();
    }

    @Override
    public List<AirspaceZoneClientVm> getActiveAirspaceZones() {
        DegradedData<List<AirspaceZoneClientVm>> result = tierHttpClient.fetchActiveAirspaceZones();
        return result.isAvailable() ? result.data() : Collections.emptyList();
    }

    @Override
    public DegradedData<List<AirspaceZoneClientVm>> fetchActiveAirspaceZones() {
        return tierHttpClient.fetchActiveAirspaceZones();
    }

    @Override
    public List<MetarReportClientVm> getMetarReports() {
        DegradedData<List<MetarReportClientVm>> result = aisReader.fetchMetarReports();
        return result.isAvailable() ? result.data() : Collections.emptyList();
    }

    @Override
    public DegradedData<List<MetarReportClientVm>> fetchMetarReports() {
        return aisReader.fetchMetarReports();
    }

    @Override
    public boolean sendDroneCommand(
            String droneId,
            String flightId,
            String commandType,
            int priority,
            Map<String, Object> parameters) {
        DegradedData<Boolean> result = tierHttpClient.sendDroneCommand(
                droneId, flightId, commandType, priority, parameters);
        return result.isAvailable() && Boolean.TRUE.equals(result.data());
    }

    @Override
    public void resolveConflictsForFlight(
            String flightId,
            String partnerFlightId,
            String strategy,
            Map<String, Object> actions) {
        conflictCoordinationPort.resolveConflictsForFlight(
                flightId, partnerFlightId, strategy, actions, true, true);
    }
}
