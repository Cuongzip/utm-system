package com.utm.externalais.ai.application;

import com.utm.starter.utils.LocaleUtils;
import com.utm.externalais.ai.api.viewmodel.client.FlightClientVm;
import com.utm.externalais.ai.api.viewmodel.client.WeatherGoNoGoClientVm;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Component
public class CopilotSummaryFormatter {

    public String formatFleetSummary(Object raw) {
        boolean vi = LocaleUtils.isVietnamese();
        if (raw instanceof Map<?, ?> map) {
            Object total = map.getOrDefault("totalDrones", null);
            Object available = map.getOrDefault("availableDrones", null);
            Object inFlight = map.containsKey("busyDrones") ? map.get("busyDrones") : map.get("inFlightDrones");
            Object charging = map.getOrDefault("chargingDrones", null);
            Object health = map.containsKey("fleetHealth") ? map.get("fleetHealth") : map.get("fleetHealthScore");
            if (total != null) {
                if (vi) {
                    return String.format(Locale.US,
                            "- Sẵn sàng đội bay: %s Drone (%s sẵn sàng, %s đang bay, %s đang sạc)%s",
                            total,
                            available != null ? available : 0,
                            inFlight != null ? inFlight : 0,
                            charging != null ? charging : 0,
                            health != null ? " · Sức khỏe đội bay " + health + "%" : "");
                }
                return String.format(Locale.US,
                        "- Fleet Readiness: %s drones (%s available, %s active, %s charging)%s",
                        total,
                        available != null ? available : 0,
                        inFlight != null ? inFlight : 0,
                        charging != null ? charging : 0,
                        health != null ? " · Health " + health + "%" : "");
            }
        }
        return vi
                ? "- Sẵn sàng đội bay: Chưa có dữ liệu giám sát đội bay trực tiếp."
                : "- Fleet Readiness: No live fleet telemetry available.";
    }

    public String formatWeatherSummary(String hubName, Object raw) {
        boolean vi = LocaleUtils.isVietnamese();
        if (raw instanceof WeatherGoNoGoClientVm wx) {
            String vis = wx.visibilityM() != null
                    ? String.format(Locale.US, "%.1f km", wx.visibilityM() / 1000.0)
                    : "N/A";
            String wind = wx.windSpeedMs() != null
                    ? String.format(Locale.US, "%.1f m/s", wx.windSpeedMs())
                    : "N/A";
            if (vi) {
                return String.format(Locale.US,
                        "- Thời tiết (%s): %s · %s (gió %s, tầm nhìn %s)",
                        hubName,
                        wx.verdict() != null ? wx.verdict() : "UNKNOWN",
                        wx.flightCategory() != null ? wx.flightCategory() : "VFR",
                        wind,
                        vis);
            }
            return String.format(Locale.US,
                    "- Weather (%s): %s · %s (wind %s, visibility %s)",
                    hubName,
                    wx.verdict() != null ? wx.verdict() : "UNKNOWN",
                    wx.flightCategory() != null ? wx.flightCategory() : "VFR",
                    wind,
                    vis);
        }
        return vi
                ? "- Thời tiết (" + hubName + "): Hiện chưa có bản tin khí tượng."
                : "- Weather (" + hubName + "): Briefing currently unavailable.";
    }

    public String formatConflictsSummary(Object raw) {
        boolean vi = LocaleUtils.isVietnamese();
        if (raw instanceof List<?> list) {
            if (list.isEmpty()) {
                return vi
                        ? "- Xung đột không phận: 0 xung đột phân cách đang hoạt động."
                        : "- Airspace Conflicts: 0 active separation conflicts.";
            }
            return vi
                    ? "- Xung đột không phận: Phát hiện " + list.size() + " xung đột phân cách đang hoạt động."
                    : "- Airspace Conflicts: " + list.size() + " active separation conflict(s) detected.";
        }
        return vi
                ? "- Xung đột không phận: Trạng thái không khả dụng."
                : "- Airspace Conflicts: Status unavailable.";
    }

    public String formatEmergenciesSummary(Object raw) {
        boolean vi = LocaleUtils.isVietnamese();
        if (raw instanceof List<?> list) {
            if (list.isEmpty()) {
                return vi
                        ? "- Trung tâm khẩn cấp: 0 sự cố khẩn cấp đang hoạt động."
                        : "- Emergency Console: 0 active emergency incidents.";
            }
            return vi
                    ? "- Trung tâm khẩn cấp: Có " + list.size() + " sự cố đang hoạt động cần xử lý."
                    : "- Emergency Console: " + list.size() + " active incident(s) requiring attention.";
        }
        return vi
                ? "- Trung tâm khẩn cấp: Trạng thái không khả dụng."
                : "- Emergency Console: Status unavailable.";
    }

    public String formatTrafficSummary(Object raw) {
        boolean vi = LocaleUtils.isVietnamese();
        if (raw instanceof Map<?, ?> map) {
            Object total = map.get("total");
            Object low = map.get("lowAltitudeCount");
            if (vi) {
                return String.format(Locale.US,
                        "- Lưu lượng ADS-B trực tiếp: Đang theo dõi %s tàu bay (%s dưới 5.000 ft).",
                        total != null ? total : 0,
                        low != null ? low : 0);
            }
            return String.format(Locale.US,
                    "- Live ADS-B Traffic: %s aircraft tracked (%s below 5,000 ft).",
                    total != null ? total : 0,
                    low != null ? low : 0);
        }
        return vi
                ? "- Lưu lượng ADS-B trực tiếp: Nguồn dữ liệu không khả dụng."
                : "- Live ADS-B Traffic: Feed unavailable.";
    }

    public String formatNotamSummary(Object raw) {
        boolean vi = LocaleUtils.isVietnamese();
        if (raw instanceof Map<?, ?> map) {
            Object count = map.get("count");
            Object critical = map.get("critical");
            if (vi) {
                return String.format(Locale.US,
                        "- NOTAM hiệu lực: %s điện văn đang hiệu lực (%s mức nghiêm trọng).",
                        count != null ? count : 0,
                        critical != null ? critical : 0);
            }
            return String.format(Locale.US,
                    "- Active NOTAMs: %s active notice(s) (%s critical).",
                    count != null ? count : 0,
                    critical != null ? critical : 0);
        }
        return vi
                ? "- NOTAM hiệu lực: Nguồn dữ liệu không khả dụng."
                : "- Active NOTAMs: Feed unavailable.";
    }

    public String formatFlightsSummary(Object raw) {
        boolean vi = LocaleUtils.isVietnamese();
        if (raw instanceof List<?> list) {
            long active = list.stream()
                    .filter(it -> it instanceof Map<?, ?> m
                            && "active".equalsIgnoreCase(String.valueOf(m.get("status"))))
                    .count();
            long scheduled = list.stream()
                    .filter(it -> it instanceof Map<?, ?> m
                            && "scheduled".equalsIgnoreCase(String.valueOf(m.get("status"))))
                    .count();
            if (vi) {
                return String.format(Locale.US,
                        "- Tổng quan chuyến bay: %d chuyến bay (%d đang bay, %d đã lên lịch).",
                        list.size(), active, scheduled);
            }
            return String.format(Locale.US,
                    "- Flights Snapshot: %d total flight(s) (%d active, %d scheduled).",
                    list.size(), active, scheduled);
        }
        return vi
                ? "- Tổng quan chuyến bay: Không có dữ liệu chuyến bay."
                : "- Flights Snapshot: No flights returned.";
    }

    public FlightClientVm findMatchingFlightInPrompt(String lowerPrompt, List<FlightClientVm> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return null;
        }
        return candidates.stream()
                .filter(f -> (f.flightNumber() != null
                        && lowerPrompt.contains(f.flightNumber().toLowerCase(Locale.ROOT)))
                        || (f.id() != null && lowerPrompt.contains(f.id().toLowerCase(Locale.ROOT))))
                .findFirst()
                .orElse(candidates.getFirst());
    }

    public List<Map<String, Object>> buildToolDefinitions() {
        return List.of(
                tool("list_flights", "List flights filtered by optional status or hubId",
                        Map.of("status", Map.of("type", "string"), "hubId", Map.of("type", "string")), List.of()),
                tool("get_flight", "Get full details for a flight by ID or flightNumber",
                        Map.of("flightId", Map.of("type", "string")), List.of("flightId")),
                tool("list_drones", "List all drones with status and hub", Map.of(), List.of()),
                tool("list_hubs", "List all hubs with code, name, and status", Map.of(), List.of()),
                tool("fleet_overview", "Aggregate fleet state across hubs", Map.of(), List.of()),
                tool("active_conflicts", "List active airspace separation conflicts", Map.of(), List.of()),
                tool("emergency_incidents", "List emergency incidents",
                        Map.of("activeOnly", Map.of("type", "boolean")), List.of()),
                tool("weather_go_no_go", "Get GO/CAUTION/NO_GO weather verdict for a hub",
                        Map.of("hub", Map.of("type", "string")), List.of("hub")),
                tool("get_notams", "Get active Vietnam FIR NOTAMs", Map.of(), List.of()),
                tool("live_traffic", "Summary of live ADS-B manned aircraft", Map.of(), List.of()),
                tool("flight_briefing", "Run consolidated pre-flight briefing for a flight",
                        Map.of("flightId", Map.of("type", "string")), List.of("flightId")),
                tool("propose_authorize_flight", "Propose authorizing a flight (confirm-gated)",
                        Map.of("flightId", Map.of("type", "string"), "rationale", Map.of("type", "string")),
                        List.of("flightId", "rationale")),
                tool("propose_abort_flight", "Propose aborting a flight (confirm-gated)",
                        Map.of("flightId", Map.of("type", "string"), "rationale", Map.of("type", "string")),
                        List.of("flightId", "rationale")),
                tool("propose_resolve_conflict", "Propose resolving a conflict (confirm-gated)",
                        Map.of("conflictId", Map.of("type", "string"), "rationale", Map.of("type", "string")),
                        List.of("conflictId", "rationale")),
                tool("propose_confirm_emergency", "Propose confirming an emergency response (confirm-gated)",
                        Map.of("incidentId", Map.of("type", "string"), "rationale", Map.of("type", "string")),
                        List.of("incidentId", "rationale")));
    }

    private static Map<String, Object> tool(
            String name, String description, Map<String, Object> properties, List<String> required) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        if (!required.isEmpty()) {
            schema.put("required", required);
        }
        return Map.of("name", name, "description", description, "input_schema", schema);
    }
}
