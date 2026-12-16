package com.utm.externalais.ai.domain;

import com.utm.contracts.trajectory.TrajectoryAabbBounds;
import com.utm.externalais.ai.domain.BriefingDomainModels.AirspacePathCheck;
import com.utm.externalais.ai.domain.BriefingDomainModels.BriefingEvaluation;
import com.utm.externalais.ai.domain.BriefingDomainModels.BriefingPoint;
import com.utm.externalais.ai.domain.BriefingDomainModels.DeterministicAssessment;
import com.utm.externalais.ai.domain.BriefingDomainModels.DomainMessage;
import com.utm.externalais.ai.domain.BriefingDomainModels.NotamNotice;
import com.utm.externalais.ai.domain.BriefingDomainModels.TrafficContact;
import com.utm.externalais.ai.domain.BriefingDomainModels.WeatherSnapshot;
import com.utm.starter.math.GeoMath;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class BriefingRiskEvaluator {

    private static final double METERS_PER_NM = 1852.0;
    private static final double TRAFFIC_WARN_NM = 1.5;
    private static final double TRAFFIC_CAUTION_NM = 3.0;
    private static final double TRAFFIC_CAUTION_M = TRAFFIC_CAUTION_NM * METERS_PER_NM;
    private static final double NOTAM_BUFFER_NM = 3.0;

    public List<BriefingPoint> extractRoutePoints(
            List<List<Double>> plannedCoordinates,
            Double depLat,
            Double depLon,
            Double arrLat,
            Double arrLon,
            double altM) {
        List<BriefingPoint> pts = new ArrayList<>();
        if (plannedCoordinates != null) {
            for (List<Double> c : plannedCoordinates) {
                if (c != null && c.size() >= 2 && c.get(0) != null && c.get(1) != null) {
                    double ptAlt = c.size() > 2 && c.get(2) != null ? c.get(2) : altM;
                    pts.add(new BriefingPoint(c.get(1), c.get(0), ptAlt));
                }
            }
        }
        if (pts.isEmpty()) {
            if (depLat != null && depLon != null) {
                pts.add(new BriefingPoint(depLat, depLon, altM));
            }
            if (arrLat != null && arrLon != null) {
                pts.add(new BriefingPoint(arrLat, arrLon, altM));
            }
        }
        return pts;
    }

    public BriefingEvaluation evaluate(
            List<BriefingPoint> routePoints,
            double altM,
            WeatherSnapshot weather,
            AirspacePathCheck airspace,
            List<TrafficContact> trafficContacts,
            List<NotamNotice> notams) {
        int[] verdictRank = new int[] { 0 };
        BriefingRouteAabb routeAabb = routePoints.isEmpty() ? null : BriefingRouteAabb.from(routePoints);
        Map<String, Object> weatherSection = buildWeatherSection(weather, verdictRank);
        Map<String, Object> airspaceSection = buildAirspaceSection(airspace, verdictRank);
        Map<String, Object> trafficSection = buildTrafficSection(routePoints, routeAabb, trafficContacts, verdictRank);
        Map<String, Object> notamSection = buildNotamSection(routePoints, routeAabb, altM, notams, verdictRank);
        String verdict = verdictRank[0] == 2 ? "RED" : (verdictRank[0] == 1 ? "AMBER" : "GREEN");
        return new BriefingEvaluation(verdict, weatherSection, airspaceSection, trafficSection, notamSection);
    }

    public DeterministicAssessment buildDeterministicAssessment(
            String flightNumber,
            String verdict,
            Map<String, Object> weatherSection,
            Map<String, Object> airspaceSection,
            Map<String, Object> trafficSection) {
        List<String> blocking = new ArrayList<>();
        List<DomainMessage> blockingMessages = new ArrayList<>();
        List<String> conditions = new ArrayList<>();
        List<DomainMessage> conditionMessages = new ArrayList<>();

        if ("NO_GO".equalsIgnoreCase(String.valueOf(weatherSection.get("verdict")))) {
            String icao = String.valueOf(weatherSection.get("icao"));
            String windMs = String.valueOf(weatherSection.get("windMs"));
            String msg = "Weather verdict at station " + icao + " is NO_GO (wind " + windMs + " m/s).";
            blocking.add(msg);
            blockingMessages.add(new DomainMessage(
                    "BRIEFING_BLOCK_WEATHER", Map.of("icao", icao, "windMs", windMs), msg));
        } else if ("CAUTION".equalsIgnoreCase(String.valueOf(weatherSection.get("verdict")))
                || !"ok".equals(weatherSection.get("status"))) {
            String msg = "Monitor local surface winds and visibility updates along departure corridor.";
            conditions.add(msg);
            conditionMessages.add(new DomainMessage("BRIEFING_COND_WEATHER", msg));
        }

        int breachCount = airspaceSection.get("breachCount") instanceof Number n ? n.intValue() : 0;
        String worst = String.valueOf(airspaceSection.get("worstSeverity"));
        if ("critical".equalsIgnoreCase(worst)) {
            String msg = "Flight path intersects " + breachCount + " critical prohibited/no-fly airspace zone(s).";
            blocking.add(msg);
            blockingMessages.add(new DomainMessage(
                    "BRIEFING_BLOCK_AIRSPACE", Map.of("count", breachCount), msg));
        } else if (breachCount > 0) {
            String msg = "Coordinate ATC clearance through " + breachCount + " restricted/advisory zone(s).";
            conditions.add(msg);
            conditionMessages.add(new DomainMessage(
                    "BRIEFING_COND_AIRSPACE", Map.of("count", breachCount), msg));
        }

        int warnTraffic = trafficSection.get("warningCount") instanceof Number n ? n.intValue() : 0;
        int cautTraffic = trafficSection.get("cautionCount") instanceof Number n ? n.intValue() : 0;
        if (warnTraffic > 0) {
            String msg = warnTraffic + " low-altitude manned aircraft within 1.5 NM of planned route.";
            blocking.add(msg);
            blockingMessages.add(new DomainMessage(
                    "BRIEFING_BLOCK_TRAFFIC", Map.of("count", warnTraffic), msg));
        } else if (cautTraffic > 0) {
            String msg = cautTraffic + " manned aircraft within 3.0 NM; maintain active ADS-B monitoring.";
            conditions.add(msg);
            conditionMessages.add(new DomainMessage(
                    "BRIEFING_COND_TRAFFIC", Map.of("count", cautTraffic), msg));
        }

        if ("RED".equals(verdict) || !blocking.isEmpty()) {
            String summary = "Pre-flight safety gates blocked authorization for " + flightNumber
                    + ": " + String.join(" ", blocking);
            return new DeterministicAssessment(
                    "NO_GO", "high", blocking, conditions, summary,
                    blockingMessages, conditionMessages,
                    new DomainMessage("BRIEFING_SUMMARY_BLOCKED",
                            Map.of("flightNumber", flightNumber), summary));
        }
        if ("AMBER".equals(verdict) || !conditions.isEmpty()) {
            String summary = "Flight " + flightNumber + " may proceed with operational mitigations: "
                    + String.join(" ", conditions);
            return new DeterministicAssessment(
                    "GO_WITH_CONDITIONS", "high", List.of(), conditions, summary,
                    List.of(), conditionMessages,
                    new DomainMessage("BRIEFING_SUMMARY_CONDITIONS",
                            Map.of("flightNumber", flightNumber), summary));
        }
        String summary = "All weather, airspace geofence, ADS-B traffic, and NOTAM checks are clear for flight "
                + flightNumber + ".";
        return new DeterministicAssessment(
                "GO", "high", List.of(), List.of(), summary,
                List.of(), List.of(),
                new DomainMessage("BRIEFING_SUMMARY_CLEAR", Map.of("flightNumber", flightNumber), summary));
    }

    private Map<String, Object> buildWeatherSection(WeatherSnapshot w, int[] rank) {
        if (w == null) {
            raise(rank, 1);
            return Map.of("status", "unavailable");
        }
        String v = w.verdict() != null ? w.verdict().toUpperCase(Locale.ROOT) : "GO";
        if ("NO_GO".equals(v)) {
            raise(rank, 2);
        } else if ("CAUTION".equals(v) || "MARGINAL".equals(v)) {
            raise(rank, 1);
        }
        Map<String, Object> section = new LinkedHashMap<>();
        section.put("status", "ok");
        section.put("verdict", v);
        section.put("flightCategory", w.flightCategory());
        section.put("windMs", w.windSpeedMs());
        section.put("icao", w.nearestStation());
        section.put("reasons", w.reasons() != null ? w.reasons() : List.of());
        return section;
    }

    private Map<String, Object> buildAirspaceSection(AirspacePathCheck a, int[] rank) {
        if (a == null) {
            raise(rank, 1);
            return Map.of("status", "unavailable");
        }
        List<Map<String, Object>> violations = a.violations() != null ? a.violations() : List.of();
        String worst = "none";
        for (Map<String, Object> b : violations) {
            String sev = String.valueOf(b.getOrDefault("severity", "warning")).toLowerCase(Locale.ROOT);
            String zt = String.valueOf(b.getOrDefault("zoneType", "")).toLowerCase(Locale.ROOT);
            if ("critical".equals(sev) || "prohibited".equals(sev)
                    || "no_fly".equals(zt) || "no_fly_zone".equals(zt)
                    || "prohibited".equals(zt) || "emergency_exclusion".equals(zt)) {
                worst = "critical";
                break;
            }
            worst = "warning";
        }
        if (!a.safe() && violations.isEmpty()) {
            worst = "critical";
        }
        if ("critical".equals(worst)) {
            raise(rank, 2);
        } else if ("warning".equals(worst)) {
            raise(rank, 1);
        }
        Map<String, Object> section = new LinkedHashMap<>();
        section.put("status", "ok");
        section.put("breachCount", violations.size());
        section.put("worstSeverity", worst);
        section.put("breaches", violations);
        return section;
    }

    private Map<String, Object> buildTrafficSection(
            List<BriefingPoint> routePoints, BriefingRouteAabb routeAabb, List<TrafficContact> aircraft, int[] rank) {
        int warningCount = 0;
        int cautionCount = 0;
        TrafficContact nearestContact = null;
        double nearestNm = Double.MAX_VALUE;

        if (routeAabb != null && !aircraft.isEmpty()) {
            double trafficLatPad = TrajectoryAabbBounds.latPadDeg(TRAFFIC_CAUTION_M);
            int routeSize = routePoints.size();
            for (int i = 0, n = aircraft.size(); i < n; i++) {
                TrafficContact ac = aircraft.get(i);
                if (Boolean.TRUE.equals(ac.onGround()) || ac.lat() == null || ac.lon() == null) {
                    continue;
                }
                if (ac.altitudeFt() != null && ac.altitudeFt() > 5000.0) {
                    continue;
                }
                double acLat = ac.lat();
                double acLon = ac.lon();
                double lonPad = routeAabb.evaluateCandidate(acLat, acLon, TRAFFIC_CAUTION_M, trafficLatPad);
                if (lonPad < 0.0) {
                    continue;
                }
                boolean checkLat = routeAabb.canCheckLat(acLat);
                boolean checkLon = Double.isFinite(lonPad);
                double minNm = Double.MAX_VALUE;
                for (int r = 0; r < routeSize; r++) {
                    BriefingPoint p = routePoints.get(r);
                    if ((checkLat && Math.abs(acLat - p.lat()) > trafficLatPad)
                            || (checkLon && Math.abs(acLon - p.lon()) > lonPad)) {
                        continue;
                    }
                    double dNm = haversineNm(p.lat(), p.lon(), acLat, acLon);
                    if (dNm < minNm) minNm = dNm;
                }
                if (minNm <= TRAFFIC_WARN_NM) {
                    warningCount++;
                } else if (minNm <= TRAFFIC_CAUTION_NM) {
                    cautionCount++;
                } else {
                    continue;
                }
                if (minNm < nearestNm) {
                    nearestNm = minNm;
                    nearestContact = ac;
                }
            }
        }

        Map<String, Object> nearest = null;
        if (nearestContact != null) {
            nearest = LinkedHashMap.newLinkedHashMap(4);
            nearest.put("callsign", nearestContact.callsign());
            nearest.put("hex", nearestContact.hex());
            nearest.put("distanceNm", Math.round(nearestNm * 100.0) / 100.0);
            nearest.put("altFt", nearestContact.altitudeFt());
        }

        if (warningCount > 0) {
            raise(rank, 2);
        } else if (cautionCount > 0) {
            raise(rank, 1);
        }

        Map<String, Object> section = LinkedHashMap.newLinkedHashMap(5);
        section.put("status", "ok");
        section.put("nearbyCount", warningCount + cautionCount);
        section.put("cautionCount", cautionCount);
        section.put("warningCount", warningCount);
        section.put("nearest", nearest);
        return section;
    }

    private Map<String, Object> buildNotamSection(
            List<BriefingPoint> routePoints, BriefingRouteAabb routeAabb, double altM, List<NotamNotice> notams, int[] rank) {
        double ceilingFt = altM * 3.28084 + 500.0;
        int routeSize = routePoints.size();
        int notamCount = notams.size();
        int relevantCount = 0;
        long criticalCount = 0;
        long warningCount = 0;
        List<Map<String, Object>> items = new ArrayList<>(Math.min(8, notamCount));

        for (int i = 0; i < notamCount; i++) {
            NotamNotice n = notams.get(i);
            Integer lowerFt = n.effectiveLowerFt();
            if (lowerFt != null && lowerFt > ceilingFt) {
                continue;
            }
            if (!isNotamWithinRoute(n, routePoints, routeSize, routeAabb)) {
                continue;
            }
            relevantCount++;
            String sig = n.significance();
            if ("critical".equalsIgnoreCase(sig)) criticalCount++;
            if ("warning".equalsIgnoreCase(sig)) warningCount++;
            if (items.size() < 8) {
                Map<String, Object> m = LinkedHashMap.newLinkedHashMap(7);
                m.put("ref", n.id());
                m.put("subject", n.subject());
                m.put("significance", sig);
                m.put("scope", n.scope());
                m.put("text", n.text());
                m.put("end", n.effectiveEnd());
                m.put("permanent", n.permanent());
                items.add(m);
            }
        }

        if (criticalCount > 0) {
            raise(rank, 1);
        }

        Map<String, Object> section = LinkedHashMap.newLinkedHashMap(9);
        section.put("status", "ok");
        section.put("total", notamCount);
        section.put("relevantCount", relevantCount);
        section.put("criticalCount", criticalCount);
        section.put("warningCount", warningCount);
        section.put("items", items);
        if (relevantCount == 0) {
            section.put("message", "No active NOTAMs affecting this route");
            section.put("messageKey", "BRIEFING_NOTAM_NONE");
            section.put("messageParams", Map.of());
        } else if (criticalCount > 0) {
            section.put("message", relevantCount + " active NOTAM(s) on route, "
                    + criticalCount + " restricted/danger area");
            section.put("messageKey", "BRIEFING_NOTAM_ACTIVE_CRITICAL");
            section.put("messageParams", Map.of("count", relevantCount, "criticalCount", criticalCount));
        } else {
            section.put("message", relevantCount + " active NOTAM(s) on route");
            section.put("messageKey", "BRIEFING_NOTAM_ACTIVE");
            section.put("messageParams", Map.of("count", relevantCount));
        }
        return section;
    }

    private static boolean isNotamWithinRoute(
            NotamNotice n, List<BriefingPoint> routePoints, int routeSize, BriefingRouteAabb routeAabb) {
        if (n.latitude() == null || n.longitude() == null || n.radiusNm() == null || routeAabb == null) {
            return true;
        }
        double reach = n.radiusNm() + NOTAM_BUFFER_NM;
        if (reach < 0.0 || Double.isNaN(reach)) {
            return false;
        }
        double nLat = n.latitude();
        double nLon = n.longitude();
        boolean checkLat = false, checkLon = false;
        double latPad = Double.POSITIVE_INFINITY, lonPad = Double.POSITIVE_INFINITY;
        if (Double.isFinite(reach)) {
            double reachM = reach * METERS_PER_NM;
            latPad = TrajectoryAabbBounds.latPadDeg(reachM);
            lonPad = routeAabb.evaluateCandidate(nLat, nLon, reachM, latPad);
            if (lonPad < 0.0) return false;
            checkLat = routeAabb.canCheckLat(nLat);
            checkLon = Double.isFinite(lonPad);
        }
        for (int r = 0; r < routeSize; r++) {
            BriefingPoint p = routePoints.get(r);
            if ((checkLat && Math.abs(nLat - p.lat()) > latPad)
                    || (checkLon && Math.abs(nLon - p.lon()) > lonPad)) {
                continue;
            }
            if (haversineNm(p.lat(), p.lon(), nLat, nLon) <= reach) return true;
        }
        return false;
    }

    private static void raise(int[] current, int target) {
        if (target > current[0]) {
            current[0] = target;
        }
    }

    private static double haversineNm(double lat1, double lon1, double lat2, double lon2) {
        return GeoMath.haversineMeters(lat1, lon1, lat2, lon2) / METERS_PER_NM;
    }
}
