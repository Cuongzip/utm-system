package com.utm.externalais.ai.application;

import com.utm.starter.utils.LocaleUtils;
import com.utm.externalais.ai.api.viewmodel.briefing.FlightBriefingVm;
import com.utm.externalais.ai.api.viewmodel.copilot.ProposedActionVm;
import com.utm.externalais.ai.api.viewmodel.client.AdsbAircraftClientVm;
import com.utm.externalais.ai.api.viewmodel.client.ConflictClientVm;
import com.utm.externalais.ai.api.viewmodel.client.EmergencyIncidentClientVm;
import com.utm.externalais.ai.api.viewmodel.client.FlightClientVm;
import com.utm.externalais.ai.api.viewmodel.client.HubClientVm;
import com.utm.externalais.ai.api.viewmodel.client.NotamItemClientVm;
import com.utm.externalais.ai.api.viewmodel.client.WeatherGoNoGoClientVm;
import com.utm.externalais.ai.application.port.AiInteropClientService;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

@Component
public class CopilotToolRegistry {

    private static final Pattern UUID_PATTERN = Pattern.compile(
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

    private final AiInteropClientService interopClient;
    private final BriefingService briefingService;
    private final CopilotSummaryFormatter summaryFormatter;

    public CopilotToolRegistry(
            AiInteropClientService interopClient,
            BriefingService briefingService,
            CopilotSummaryFormatter summaryFormatter) {
        this.interopClient = interopClient;
        this.briefingService = briefingService;
        this.summaryFormatter = summaryFormatter;
    }

    public record DispatchOutcome(Object result, ProposedActionVm proposal) {
    }

    public DispatchOutcome dispatchTool(String name, Map<String, Object> input) {
        return dispatchTool(name, input, null);
    }

    public DispatchOutcome dispatchTool(String name, Map<String, Object> input, List<HubClientVm> preloadedHubs) {
        return switch (name) {
            case "list_flights" -> handleListFlights(input);
            case "get_flight" -> handleGetFlight(input);
            case "list_drones" -> handleListDrones();
            case "list_hubs" -> handleListHubs(preloadedHubs);
            case "fleet_overview" -> new DispatchOutcome(interopClient.getFleetOverview(), null);
            case "active_conflicts" -> {
                List<ConflictClientVm> conflicts = interopClient.getActiveConflicts();
                yield new DispatchOutcome(conflicts, null);
            }
            case "emergency_incidents" -> {
                boolean activeOnly = Boolean.TRUE.equals(input.get("activeOnly"));
                List<EmergencyIncidentClientVm> incidents = interopClient.getEmergencyIncidents(activeOnly);
                yield new DispatchOutcome(incidents, null);
            }
            case "weather_go_no_go" -> handleWeatherGoNoGo(input, preloadedHubs);
            case "get_notams" -> handleGetNotams();
            case "live_traffic" -> handleLiveTraffic();
            case "flight_briefing" -> handleFlightBriefing(input);
            case "propose_authorize_flight" -> handleProposeAuthorizeFlight(input);
            case "propose_abort_flight" -> handleProposeAbortFlight(input);
            case "propose_resolve_conflict" -> handleProposeResolveConflict(input);
            case "propose_confirm_emergency" -> handleProposeConfirmEmergency(input);
            default -> new DispatchOutcome(Map.of("error", "Unknown tool: " + name), null);
        };
    }

    public List<Map<String, Object>> buildToolDefinitions() {
        return summaryFormatter.buildToolDefinitions();
    }

    private DispatchOutcome handleListFlights(Map<String, Object> input) {
        String status = input.get("status") != null ? String.valueOf(input.get("status")) : null;
        String hubId = input.get("hubId") != null ? String.valueOf(input.get("hubId")) : null;
        List<Map<String, Object>> flights = interopClient.getFlights(status, hubId).stream()
                .map(f -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", f.id());
                    m.put("flightNumber", f.flightNumber());
                    m.put("status", f.status());
                    m.put("departureHubId", f.departureHubId());
                    m.put("arrivalHubId", f.arrivalHubId());
                    m.put("maxAltitudeM", f.maxAltitudeM() != null ? f.maxAltitudeM() : f.cruisingAltitudeM());
                    m.put("droneId", f.droneId());
                    return m;
                }).toList();
        return new DispatchOutcome(flights, null);
    }

    private DispatchOutcome handleGetFlight(Map<String, Object> input) {
        FlightClientVm f = resolveFlight(String.valueOf(input.getOrDefault("flightId", ""))).orElse(null);
        if (f == null) {
            return new DispatchOutcome(Map.of("error", "Flight not found"), null);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", f.id());
        m.put("flightNumber", f.flightNumber());
        m.put("status", f.status());
        m.put("departureHubId", f.departureHubId());
        m.put("arrivalHubId", f.arrivalHubId());
        m.put("droneId", f.droneId());
        return new DispatchOutcome(m, null);
    }

    private DispatchOutcome handleListDrones() {
        List<Map<String, Object>> drones = interopClient.getAllDrones().stream()
                .map(d -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", d.id());
                    m.put("registration", d.registrationNumber());
                    m.put("model", d.model());
                    m.put("status", d.status());
                    m.put("currentHubId", d.currentHubId() != null ? d.currentHubId() : d.homeHubId());
                    return m;
                }).toList();
        return new DispatchOutcome(drones, null);
    }

    private DispatchOutcome handleListHubs(List<HubClientVm> preloadedHubs) {
        List<HubClientVm> hubList = preloadedHubs != null ? preloadedHubs : interopClient.getAllHubs();
        List<Map<String, Object>> hubs = hubList.stream()
                .map(h -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", h.id());
                    m.put("code", h.code());
                    m.put("name", h.name());
                    m.put("status", h.status());
                    return m;
                }).toList();
        return new DispatchOutcome(hubs, null);
    }

    private DispatchOutcome handleWeatherGoNoGo(Map<String, Object> input, List<HubClientVm> preloadedHubs) {
        HubClientVm hub = resolveHub(String.valueOf(input.getOrDefault("hub", "")), preloadedHubs).orElse(null);
        if (hub == null) {
            return new DispatchOutcome(Map.of("error", "Hub not found"), null);
        }
        Optional<WeatherGoNoGoClientVm> wx = interopClient.getWeatherGoNoGo(hub.id());
        return new DispatchOutcome(wx.map(Object.class::cast).orElse(Map.of("status", "unavailable")), null);
    }

    private DispatchOutcome handleGetNotams() {
        List<NotamItemClientVm> notams = interopClient.getNotams();
        long critical = notams.stream().filter(n -> "critical".equalsIgnoreCase(n.significance())).count();
        return new DispatchOutcome(Map.of(
                "count", notams.size(), "critical", critical, "items", notams.stream().limit(10).toList()), null);
    }

    private DispatchOutcome handleLiveTraffic() {
        List<AdsbAircraftClientVm> ac = interopClient.getAdsbAircraft();
        List<AdsbAircraftClientVm> low = ac.stream()
                .filter(a -> !Boolean.TRUE.equals(a.onGround()) && (a.altitudeFt() == null || a.altitudeFt() <= 5000.0))
                .toList();
        return new DispatchOutcome(Map.of(
                "total", ac.size(), "lowAltitudeCount", low.size(), "sample", low.stream().limit(10).toList()), null);
    }

    private DispatchOutcome handleFlightBriefing(Map<String, Object> input) {
        FlightClientVm f = resolveFlight(String.valueOf(input.getOrDefault("flightId", ""))).orElse(null);
        if (f == null) {
            return new DispatchOutcome(Map.of("error", "Flight not found"), null);
        }
        FlightBriefingVm b = briefingService.getFlightBriefing(f.id());
        return new DispatchOutcome(b, null);
    }

    private DispatchOutcome handleProposeAuthorizeFlight(Map<String, Object> input) {
        return buildFlightProposal(input, "authorize_flight", "/authorize",
                "Cấp phép chuyến bay ", "Authorize flight ", null, "");
    }

    private DispatchOutcome handleProposeAbortFlight(Map<String, Object> input) {
        boolean vi = LocaleUtils.isVietnamese();
        String defaultRationale = vi ? "Điều phái viên hủy chuyến bay" : "Operator abort";
        String rationale = String.valueOf(input.getOrDefault("rationale", defaultRationale));
        return buildFlightProposal(input, "abort_flight", "/abort",
                "Hủy chuyến bay ", "Abort flight ", Map.of("reason", rationale), rationale);
    }

    private DispatchOutcome buildFlightProposal(
            Map<String, Object> input,
            String kind,
            String pathSuffix,
            String viPrefix,
            String enPrefix,
            Map<String, Object> body,
            String fallbackRationale) {
        boolean vi = LocaleUtils.isVietnamese();
        FlightClientVm f = resolveFlight(String.valueOf(input.getOrDefault("flightId", ""))).orElse(null);
        if (f == null) {
            return new DispatchOutcome(Map.of("error", "Flight not found"), null);
        }
        String rationale = fallbackRationale.isEmpty()
                ? String.valueOf(input.getOrDefault("rationale", ""))
                : fallbackRationale;
        ProposedActionVm proposal = new ProposedActionVm(
                kind, (vi ? viPrefix : enPrefix) + f.flightNumber(),
                "POST", "/api/v1/flights/" + f.id() + pathSuffix, body, rationale);
        return new DispatchOutcome(Map.of("proposed", proposal.kind(), "flightId", f.id()), proposal);
    }

    private DispatchOutcome handleProposeResolveConflict(Map<String, Object> input) {
        boolean vi = LocaleUtils.isVietnamese();
        String conflictId = String.valueOf(input.getOrDefault("conflictId", ""));
        String rationale = String.valueOf(input.getOrDefault("rationale", ""));
        ProposedActionVm proposal = new ProposedActionVm(
                "resolve_conflict",
                vi ? "Giải quyết xung đột " + conflictId : "Resolve conflict " + conflictId,
                "POST", "/api/v1/conflicts/" + conflictId + "/resolve",
                Map.of("strategy", "hold", "actions", Map.of("notes", rationale, "source", "copilot")), rationale);
        return new DispatchOutcome(Map.of("proposed", proposal.kind(), "conflictId", conflictId), proposal);
    }

    private DispatchOutcome handleProposeConfirmEmergency(Map<String, Object> input) {
        boolean vi = LocaleUtils.isVietnamese();
        String incidentId = String.valueOf(input.getOrDefault("incidentId", ""));
        String rationale = String.valueOf(input.getOrDefault("rationale", ""));
        ProposedActionVm proposal = new ProposedActionVm(
                "confirm_emergency",
                vi ? "Xác nhận ứng phó sự cố " + incidentId : "Confirm response for incident " + incidentId,
                "POST", "/api/v1/emergency/incidents/" + incidentId + "/confirm",
                Map.of("approved", true), rationale);
        return new DispatchOutcome(Map.of("proposed", proposal.kind(), "incidentId", incidentId), proposal);
    }

    private Optional<FlightClientVm> resolveFlight(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        String trimmed = token.trim();
        if (UUID_PATTERN.matcher(trimmed).matches()) {
            Optional<FlightClientVm> direct = interopClient.getFlightById(trimmed);
            if (direct.isPresent()) {
                return direct;
            }
        }
        return interopClient.getFlights(null, null).stream()
                .filter(f -> trimmed.equalsIgnoreCase(f.id()) || trimmed.equalsIgnoreCase(f.flightNumber()))
                .findFirst();
    }

    private Optional<HubClientVm> resolveHub(String token, List<HubClientVm> preloadedHubs) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        String trimmed = token.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (preloadedHubs != null) {
            return matchHub(preloadedHubs, trimmed, lower);
        }
        if (UUID_PATTERN.matcher(trimmed).matches()) {
            Optional<HubClientVm> direct = interopClient.getHubById(trimmed);
            if (direct.isPresent()) {
                return direct;
            }
        }
        return matchHub(interopClient.getAllHubs(), trimmed, lower);
    }

    private static Optional<HubClientVm> matchHub(List<HubClientVm> hubs, String trimmed, String lower) {
        if (hubs == null || hubs.isEmpty()) {
            return Optional.empty();
        }
        return hubs.stream()
                .filter(h -> trimmed.equals(h.id())
                        || (h.code() != null && h.code().equalsIgnoreCase(trimmed))
                        || (h.name() != null && h.name().toLowerCase(Locale.ROOT).contains(lower)))
                .findFirst();
    }
}
