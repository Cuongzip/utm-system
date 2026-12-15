package com.utm.intelligence.foresight.infrastructure.benchmark;

import com.utm.intelligence.foresight.domain.benchmark.BenchmarkConfig.AblationMode;
import com.utm.intelligence.foresight.domain.benchmark.BenchmarkConfig.RunMetrics;
import com.utm.intelligence.foresight.domain.benchmark.BenchmarkConfig.ScenarioParams;
import com.utm.intelligence.foresight.infrastructure.benchmark.BenchmarkScenarioGenerator.DynamicNfzSpec;
import com.utm.intelligence.foresight.infrastructure.benchmark.BenchmarkScenarioGenerator.FlightSeedSpec;
import com.utm.intelligence.foresight.infrastructure.benchmark.BenchmarkScenarioGenerator.GeneratedScenario;
import com.utm.intelligence.foresight.infrastructure.benchmark.BenchmarkWorldModels.AdsbSimState;
import com.utm.intelligence.foresight.infrastructure.benchmark.BenchmarkWorldModels.QueuedCommand;
import com.utm.intelligence.foresight.infrastructure.benchmark.BenchmarkWorldModels.UavSimState;
import com.utm.intelligence.shared.model.AdsbAircraftClientVm;
import com.utm.intelligence.shared.model.AirspaceCheckPathClientVm;
import com.utm.intelligence.shared.model.AirspaceZoneClientVm;
import com.utm.intelligence.shared.model.ConflictClientVm;
import com.utm.intelligence.shared.model.DroneClientVm;
import com.utm.intelligence.shared.model.EmergencyIncidentClientVm;
import com.utm.intelligence.shared.model.FlightClientVm;
import com.utm.intelligence.shared.model.HubClientVm;
import com.utm.intelligence.shared.model.MetarReportClientVm;
import com.utm.intelligence.shared.model.NotamItemClientVm;
import com.utm.intelligence.shared.model.RoutePointVm;
import com.utm.intelligence.shared.model.TelemetryClientVm;
import com.utm.intelligence.shared.model.WeatherGoNoGoClientVm;
import com.utm.intelligence.shared.port.IntelligenceInteropClientService;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Random;

public class BenchmarkWorldInteropClient implements IntelligenceInteropClientService {

    private final ScenarioParams params;
    private final List<UavSimState> uavs = new ArrayList<>();
    private final Map<String, UavSimState> uavByFlightId = new LinkedHashMap<>();
    private final List<AdsbSimState> adsbStates = new ArrayList<>();
    private final List<DynamicNfzSpec> nfzSpecs;
    private final List<MetarReportClientVm> metarReports;
    private final PriorityQueue<QueuedCommand> commandQueue = new PriorityQueue<>();
    private final BenchmarkAcasEngine acasEngine;
    private final Random rng;
    private int simTimeSec = 0;

    public BenchmarkWorldInteropClient(ScenarioParams params, GeneratedScenario scenario) {
        this.params = params;
        this.rng = new Random(params.seed() ^ 0x5DEECE66DL);
        this.nfzSpecs = scenario.nfzZones();
        this.metarReports = scenario.metarReports();
        this.acasEngine = new BenchmarkAcasEngine(params);

        for (FlightSeedSpec spec : scenario.flights()) {
            List<Double> endPt = spec.flight().plannedRoute().coordinates().getLast();
            double dNorth = (endPt.get(1) - spec.startLat()) * 111_320.0;
            double dEast = (endPt.get(0) - spec.startLon()) * 111_320.0 * Math.cos(Math.toRadians(spec.startLat()));
            UavSimState st = new UavSimState(spec, Math.hypot(dNorth, dEast), params.windSpeedMs(), rng);
            uavs.add(st);
            uavByFlightId.put(spec.flight().id(), st);
        }
        for (AdsbAircraftClientVm ac : scenario.adsbAircraft()) {
            adsbStates.add(new AdsbSimState(ac));
        }
        publishTelemetrySnapshots();
    }

    public synchronized void stepOneSecond(int nextSimSec) {
        this.simTimeSec = nextSimSec;
        while (!commandQueue.isEmpty() && commandQueue.peek().executeAtSec() <= simTimeSec) {
            applyCommand(commandQueue.poll());
        }

        double windFactor = 1.0 + BenchmarkWorldModels.K_WIND
                * (Math.max(0.0, params.windSpeedMs()) / BenchmarkWorldModels.DEFAULT_WIND_TOLERANCE_MS);
        for (UavSimState u : uavs) {
            if (!u.completed) {
                stepUav(u, windFactor);
            }
        }
        for (AdsbSimState ac : adsbStates) {
            double rad = Math.toRadians(ac.trackDeg);
            double cosLat = Math.max(0.1, Math.cos(Math.toRadians(ac.lat)));
            ac.lat += (Math.cos(rad) * ac.speedMps) / 111_320.0;
            ac.lon += (Math.sin(rad) * ac.speedMps) / (111_320.0 * cosLat);
        }

        publishTelemetrySnapshots();
        acasEngine.evaluateGroundTruthMetrics(uavs, adsbStates, getActiveAirspaceZones());
        if (params.mode() != AblationMode.BASELINE) {
            acasEngine.evaluateAcasRaLayer2(uavs, simTimeSec, commandQueue, this::sampleC2Latency);
        }
    }

    private void stepUav(UavSimState u, double windFactor) {
        if (u.altOverrideUntilSec > 0 && simTimeSec >= u.altOverrideUntilSec) {
            u.targetAltM = u.nominalCruiseAltM;
            u.altOverrideUntilSec = -1;
        }
        if (u.holdUntilSec > 0 && simTimeSec >= u.holdUntilSec) {
            u.holdUntilSec = -1;
            u.flightMode = "CRUISE";
            u.speedMps = u.cruiseSpeedMps;
        }
        if (u.holdUntilSec > 0 && simTimeSec < u.holdUntilSec) {
            u.speedMps = 0.0;
            u.verticalSpeedMps = 0.0;
            u.flightMode = "LOITER";
            u.actualEnergyWh += (BenchmarkWorldModels.HOVER_POWER_W * windFactor) / 3600.0;
            u.batteryPct = Math.max(1.0, u.batteryPct - (u.actualEnergyWh > 0 ? 0.015 : 0.0));
            return;
        }

        double wpLat = u.hasGoto ? u.gotoLat : u.destLat;
        double wpLon = u.hasGoto ? u.gotoLon : u.destLon;
        double distToWp = BenchmarkWorldModels.haversineMeters(u.lat, u.lon, wpLat, wpLon);
        if (u.hasGoto && distToWp <= 38.0) {
            u.hasGoto = false;
            u.flightMode = "CRUISE";
            wpLat = u.destLat;
            wpLon = u.destLon;
            distToWp = BenchmarkWorldModels.haversineMeters(u.lat, u.lon, wpLat, wpLon);
        }
        if (!u.hasGoto && distToWp <= u.cruiseSpeedMps) {
            u.lat = u.destLat;
            u.lon = u.destLon;
            u.actualDistanceM += distToWp;
            u.actualEnergyWh += (BenchmarkWorldModels.CRUISE_POWER_W * windFactor)
                    * (distToWp / u.cruiseSpeedMps) / 3600.0;
            u.completed = true;
            u.completionSec = simTimeSec;
            u.speedMps = 0.0;
            u.verticalSpeedMps = 0.0;
            u.flightMode = "LANDED";
            return;
        }

        double desiredHeading = BenchmarkWorldModels.bearingDeg(u.lat, u.lon, wpLat, wpLon);
        u.headingDeg = desiredHeading;
        u.speedMps = u.cruiseSpeedMps;
        if (!"ALTITUDE_CHANGE".equals(u.flightMode) && !u.hasGoto) {
            u.flightMode = "CRUISE";
        }
        double stepDist = Math.min(distToWp, u.speedMps);
        double rad = Math.toRadians(desiredHeading);
        double dNorth = Math.cos(rad) * stepDist;
        double dEast = Math.sin(rad) * stepDist;
        if (u.windDriftRateMps > 0.0) {
            double perpRad = rad + Math.PI / 2.0;
            double crossWind = u.windDriftRateMps * Math.sin(u.windDriftPhase + simTimeSec * 0.03);
            dNorth += Math.cos(perpRad) * crossWind;
            dEast += Math.sin(perpRad) * crossWind;
        }
        double cosLat = Math.max(0.1, Math.cos(Math.toRadians(u.lat)));
        double nextLat = u.lat + dNorth / 111_320.0;
        double nextLon = u.lon + dEast / (111_320.0 * cosLat);
        u.actualDistanceM += BenchmarkWorldModels.haversineMeters(u.lat, u.lon, nextLat, nextLon);
        u.lat = nextLat;
        u.lon = nextLon;

        double altDiff = u.targetAltM - u.altM;
        if (Math.abs(altDiff) <= 0.5) {
            u.altM = u.targetAltM;
            u.verticalSpeedMps = 0.0;
            if ("ALTITUDE_CHANGE".equals(u.flightMode)) u.flightMode = "CRUISE";
        } else if (altDiff > 0) {
            double stepAlt = Math.min(altDiff, BenchmarkWorldModels.CLIMB_RATE_MPS);
            u.altM += stepAlt;
            u.verticalSpeedMps = stepAlt;
        } else {
            double stepAlt = Math.min(-altDiff, BenchmarkWorldModels.DESCENT_RATE_MPS);
            u.altM -= stepAlt;
            u.verticalSpeedMps = -stepAlt;
        }

        double climbPower = u.verticalSpeedMps > 0.2 ? BenchmarkWorldModels.CLIMB_EXCESS_W : 0.0;
        u.actualEnergyWh += (BenchmarkWorldModels.CRUISE_POWER_W * windFactor + climbPower) / 3600.0;
        u.batteryPct = Math.max(1.0, u.batteryPct - (u.actualEnergyWh > 0 ? 0.015 : 0.0));
    }

    private void publishTelemetrySnapshots() {
        double sigma = Math.max(0.0, params.gpsNoiseSigmaM());
        for (UavSimState u : uavs) {
            if (u.completed) continue;
            double rLat = u.lat, rLon = u.lon, rAlt = u.altM;
            if (sigma > 0.0) {
                double cosLat = Math.max(0.1, Math.cos(Math.toRadians(u.lat)));
                rLat += (rng.nextGaussian() * sigma) / 111_320.0;
                rLon += (rng.nextGaussian() * sigma) / (111_320.0 * cosLat);
                rAlt = Math.max(15.0, u.altM + rng.nextGaussian() * Math.min(2.5, sigma * 0.3));
            }
            u.publishedTelemetry = new TelemetryClientVm(
                    u.flight.id(), u.flight.droneId(), rLat, rLon, rAlt,
                    u.speedMps, u.headingDeg, u.verticalSpeedMps, u.flightMode, u.batteryPct);
        }
    }

    private void applyCommand(QueuedCommand cmd) {
        UavSimState u = uavByFlightId.get(cmd.flightId());
        if (u == null || u.completed) return;
        Map<String, Object> p = cmd.parameters();
        switch (cmd.commandType().toUpperCase(Locale.ROOT)) {
            case "SET_ALTITUDE" -> {
                if (p != null && p.get("targetAltitude") instanceof Number n) {
                    u.targetAltM = Math.max(30.0, Math.min(145.0, n.doubleValue()));
                    u.flightMode = "ALTITUDE_CHANGE";
                    u.altOverrideUntilSec = simTimeSec + (cmd.fromAcas() ? 30 : 60);
                }
            }
            case "HOVER" -> {
                int dur = (p != null && p.get("durationSeconds") instanceof Number n)
                        ? Math.max(10, Math.min(180, n.intValue())) : 60;
                u.holdUntilSec = simTimeSec + dur;
                u.speedMps = 0.0;
                u.flightMode = "LOITER";
            }
            case "GOTO" -> {
                if (p != null && p.get("latitude") instanceof Number nLat && p.get("longitude") instanceof Number nLon) {
                    u.gotoLat = nLat.doubleValue();
                    u.gotoLon = nLon.doubleValue();
                    u.hasGoto = true;
                    u.holdUntilSec = -1;
                    u.flightMode = "GOTO";
                }
                if (p != null && p.get("altitude") instanceof Number nAlt) {
                    u.targetAltM = Math.max(30.0, Math.min(145.0, nAlt.doubleValue()));
                }
            }
            case "CONFIGURE" -> {
                Object speedObj = p != null ? (p.get("targetSpeedMps") != null ? p.get("targetSpeedMps") : p.get("speed")) : null;
                if (speedObj instanceof Number n) {
                    double targetSpeed = Math.max(4.0, Math.min(22.0, n.doubleValue()));
                    u.cruiseSpeedMps = targetSpeed;
                    if (u.holdUntilSec <= 0) u.speedMps = targetSpeed;
                }
            }
            case "RESUME" -> {
                u.holdUntilSec = -1;
                u.hasGoto = false;
                u.targetAltM = u.nominalCruiseAltM;
                u.altOverrideUntilSec = -1;
                u.cruiseSpeedMps = u.nominalCruiseSpeedMps;
                u.speedMps = u.cruiseSpeedMps;
                u.flightMode = "CRUISE";
            }
            default -> { }
        }
    }

    public void recordTickLatencyMs(double ms) { acasEngine.recordTickLatencyMs(ms); }
    public void recordAutoAtcExecLatencyMs(double ms) { acasEngine.recordAutoAtcExecLatencyMs(ms); }
    public void recordAdvisedConflict(String conflictId) { acasEngine.recordAdvisedConflict(conflictId); }
    public boolean hasAdvisedConflict(String conflictId) { return acasEngine.hasAdvisedConflict(conflictId); }
    public int getLayer1ResolvedCount() { return acasEngine.getLayer1ResolvedCount(); }
    public RunMetrics summarize(List<Double> coldLlmLatenciesMs) { return acasEngine.summarize(uavs, simTimeSec, coldLlmLatenciesMs); }

    @Override
    public Optional<FlightClientVm> getFlightById(String flightId) {
        UavSimState st = uavByFlightId.get(flightId);
        return st != null ? Optional.of(st.flight) : Optional.empty();
    }

    @Override
    public List<FlightClientVm> getFlights(String status, String hubId) {
        if ("diverted".equalsIgnoreCase(status)) return List.of();
        List<FlightClientVm> active = new ArrayList<>();
        for (UavSimState u : uavs) if (!u.completed) active.add(u.flight);
        return active;
    }

    @Override public Optional<HubClientVm> getHubById(String hubId) { return Optional.empty(); }
    @Override public List<HubClientVm> getAllHubs() { return List.of(); }
    @Override public List<DroneClientVm> getAllDrones() { return List.of(); }
    @Override public Optional<WeatherGoNoGoClientVm> getWeatherGoNoGo(String hubId) { return Optional.empty(); }
    @Override public List<NotamItemClientVm> getNotams() { return List.of(); }
    @Override public List<MetarReportClientVm> getMetarReports() { return metarReports; }
    @Override public List<ConflictClientVm> getActiveConflicts() { return List.of(); }
    @Override public List<EmergencyIncidentClientVm> getEmergencyIncidents(boolean activeOnly) { return List.of(); }
    @Override public Map<String, Object> getFleetOverview() { return Map.of(); }

    @Override
    public Optional<TelemetryClientVm> getLatestTelemetryByFlight(String flightId) {
        UavSimState st = uavByFlightId.get(flightId);
        return (st != null && !st.completed && st.publishedTelemetry != null) ? Optional.of(st.publishedTelemetry) : Optional.empty();
    }

    @Override
    public List<TelemetryClientVm> getActiveTelemetry() {
        List<TelemetryClientVm> res = new ArrayList<>();
        for (UavSimState u : uavs) if (!u.completed && u.publishedTelemetry != null) res.add(u.publishedTelemetry);
        return res;
    }

    @Override
    public List<AdsbAircraftClientVm> getAdsbAircraft() {
        List<AdsbAircraftClientVm> list = new ArrayList<>(adsbStates.size());
        for (AdsbSimState ac : adsbStates) {
            list.add(new AdsbAircraftClientVm(
                    ac.base.hex(), ac.base.callsign(), ac.lat, ac.lon,
                    ac.altM / 0.3048, ac.speedMps / 0.514444, ac.trackDeg, 0.0, false));
        }
        return list;
    }

    @Override
    public Optional<AirspaceCheckPathClientVm> checkAirspacePath(List<RoutePointVm> points) {
        if (points == null || points.isEmpty()) return Optional.of(new AirspaceCheckPathClientVm(true, List.of()));
        List<AirspaceZoneClientVm> zones = getActiveAirspaceZones();
        if (zones.isEmpty()) return Optional.of(new AirspaceCheckPathClientVm(true, List.of()));
        List<Map<String, Object>> violations = new ArrayList<>();
        for (int i = 0; i < points.size(); i++) {
            RoutePointVm p1 = points.get(i);
            if (BenchmarkWorldModels.isAnyZoneViolated(p1.lat(), p1.lon(), p1.alt(), zones)) {
                violations.add(Map.of("index", i, "reason", "Point inside active NFZ"));
            }
            if (i + 1 < points.size()) {
                RoutePointVm p2 = points.get(i + 1);
                int steps = Math.max(1, (int) Math.ceil(
                        BenchmarkWorldModels.haversineMeters(p1.lat(), p1.lon(), p2.lat(), p2.lon()) / 60.0));
                for (int s = 1; s < steps; s++) {
                    double frac = (double) s / steps;
                    if (BenchmarkWorldModels.isAnyZoneViolated(
                            p1.lat() + (p2.lat() - p1.lat()) * frac,
                            p1.lon() + (p2.lon() - p1.lon()) * frac,
                            p1.alt() + (p2.alt() - p1.alt()) * frac, zones)) {
                        violations.add(Map.of("index", i, "reason", "Segment intersects active NFZ"));
                        break;
                    }
                }
            }
        }
        return Optional.of(new AirspaceCheckPathClientVm(violations.isEmpty(), violations));
    }

    @Override
    public List<AirspaceZoneClientVm> getActiveAirspaceZones() {
        if (nfzSpecs == null || nfzSpecs.isEmpty()) return List.of();
        List<AirspaceZoneClientVm> active = new ArrayList<>();
        for (DynamicNfzSpec spec : nfzSpecs) if (simTimeSec >= spec.activateAtSec()) active.add(spec.zone());
        return active;
    }

    @Override
    public boolean sendDroneCommand(
            String droneId, String flightId, String commandType, int priority, Map<String, Object> parameters) {
        if (flightId == null || !uavByFlightId.containsKey(flightId)) return false;
        commandQueue.add(new QueuedCommand(
                simTimeSec + sampleC2Latency(), flightId, commandType,
                parameters != null ? new HashMap<>(parameters) : Map.of(), false));
        return true;
    }

    @Override
    public void resolveConflictsForFlight(
            String flightId, String partnerFlightId, String strategy, Map<String, Object> actions) {
        acasEngine.recordLayer1Resolution(flightId, partnerFlightId);
    }

    private int sampleC2Latency() {
        int lo = Math.max(0, params.c2LatencyMinSec());
        int hi = Math.max(lo, params.c2LatencyMaxSec());
        return lo == hi ? lo : lo + rng.nextInt(hi - lo + 1);
    }
}
