package com.utm.intelligence.benchmark;

import com.utm.intelligence.benchmark.BenchmarkConfig.AblationMode;
import com.utm.intelligence.benchmark.BenchmarkConfig.RunMetrics;
import com.utm.intelligence.benchmark.BenchmarkConfig.ScenarioParams;
import com.utm.intelligence.benchmark.BenchmarkScenarioGenerator.DynamicNfzSpec;
import com.utm.intelligence.benchmark.BenchmarkScenarioGenerator.FlightSeedSpec;
import com.utm.intelligence.benchmark.BenchmarkScenarioGenerator.GeneratedScenario;
import com.utm.intelligence.service.client.IntelligenceInteropClientService;
import com.utm.intelligence.viewmodel.client.AdsbAircraftClientVm;
import com.utm.intelligence.viewmodel.client.AirspaceCheckPathClientVm;
import com.utm.intelligence.viewmodel.client.AirspaceZoneClientVm;
import com.utm.intelligence.viewmodel.client.ConflictClientVm;
import com.utm.intelligence.viewmodel.client.DroneClientVm;
import com.utm.intelligence.viewmodel.client.EmergencyIncidentClientVm;
import com.utm.intelligence.viewmodel.client.FlightClientVm;
import com.utm.intelligence.viewmodel.client.HubClientVm;
import com.utm.intelligence.viewmodel.client.MetarReportClientVm;
import com.utm.intelligence.viewmodel.client.NotamItemClientVm;
import com.utm.intelligence.viewmodel.client.RoutePointVm;
import com.utm.intelligence.viewmodel.client.TelemetryClientVm;
import com.utm.intelligence.viewmodel.client.WeatherGoNoGoClientVm;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

public class BenchmarkWorldInteropClient implements IntelligenceInteropClientService {

    private static final double EARTH_RADIUS_M = 6_371_000.0;
    private static final double CRUISE_POWER_W = 200.0;
    private static final double HOVER_POWER_W = 250.0;
    private static final double CLIMB_EXCESS_W = 185.0;
    private static final double CLIMB_RATE_MPS = 4.5;
    private static final double DESCENT_RATE_MPS = 3.5;
    private static final double DEFAULT_WIND_TOLERANCE_MS = 12.0;
    private static final double K_WIND = 0.40;
    private static final double BATTERY_CAPACITY_WH = 500.0;

    private static final double HORIZ_LOS_M = 150.0;
    private static final double VERT_LOS_M = 30.0;
    private static final double HORIZ_NMAC_M = 50.0;
    private static final double VERT_NMAC_M = 15.0;
    private static final double ACAS_RA_TCPA_SEC = 18.0;
    private static final double ACAS_RA_MAX_DIST_M = 500.0;
    private static final double ADSB_MIN_HORIZ_M = 500.0;
    private static final double ADSB_MIN_VERT_M = 150.0;

    private record QueuedCommand(
            int executeAtSec,
            String flightId,
            String commandType,
            Map<String, Object> parameters,
            boolean fromAcas) implements Comparable<QueuedCommand> {
        @Override
        public int compareTo(QueuedCommand o) {
            return Integer.compare(this.executeAtSec, o.executeAtSec);
        }
    }

    private static final class UavSimState {
        final FlightClientVm flight;
        final double destLat;
        final double destLon;
        final double nominalCruiseAltM;
        final double nominalCruiseSpeedMps;
        double cruiseSpeedMps;
        final double nominalDistanceM;
        final int nominalCompletionSec;
        final double nominalEnergyWh;
        final double windDriftRateMps;
        final double windDriftPhase;

        double lat;
        double lon;
        double altM;
        double speedMps;
        double headingDeg;
        double verticalSpeedMps;
        double targetAltM;
        String flightMode = "CRUISE";
        double batteryPct;

        int holdUntilSec = -1;
        int altOverrideUntilSec = -1;
        double gotoLat = Double.NaN;
        double gotoLon = Double.NaN;
        boolean hasGoto = false;

        boolean completed = false;
        int completionSec = -1;
        double actualDistanceM = 0.0;
        double actualEnergyWh = 0.0;

        TelemetryClientVm publishedTelemetry;

        UavSimState(FlightSeedSpec spec, double nominalDistanceM, double windSpeedMs, Random rng) {
            this.flight = spec.flight();
            List<List<Double>> coords = spec.flight().plannedRoute().coordinates();
            List<Double> endPt = coords.getLast();
            this.destLon = endPt.get(0);
            this.destLat = endPt.get(1);
            this.nominalCruiseAltM = spec.startAltM();
            this.nominalCruiseSpeedMps = spec.cruiseSpeedMps();
            this.cruiseSpeedMps = spec.cruiseSpeedMps();
            this.nominalDistanceM = Math.max(100.0, nominalDistanceM);
            this.nominalCompletionSec = (int) Math.ceil(this.nominalDistanceM / this.cruiseSpeedMps);
            double windFactor = 1.0 + K_WIND * (Math.max(0.0, windSpeedMs) / DEFAULT_WIND_TOLERANCE_MS);
            this.nominalEnergyWh = (CRUISE_POWER_W * windFactor) * (this.nominalDistanceM / this.cruiseSpeedMps)
                    / 3600.0;
            this.windDriftRateMps = windSpeedMs > 10.0 ? (windSpeedMs - 9.0) * 0.14 : 0.0;
            this.windDriftPhase = rng.nextDouble() * Math.PI * 2.0;

            this.lat = spec.startLat();
            this.lon = spec.startLon();
            this.altM = spec.startAltM();
            this.targetAltM = spec.startAltM();
            this.speedMps = spec.cruiseSpeedMps();
            this.headingDeg = bearingDeg(this.lat, this.lon, this.destLat, this.destLon);
            this.batteryPct = spec.initialBatteryPct();
            this.publishedTelemetry = new TelemetryClientVm(
                    flight.id(), flight.droneId(), lat, lon, altM, speedMps, headingDeg, 0.0, "CRUISE", batteryPct);
        }
    }

    private static final class AdsbSimState {
        final AdsbAircraftClientVm base;
        double lat;
        double lon;
        final double altM;
        final double speedMps;
        final double trackDeg;

        AdsbSimState(AdsbAircraftClientVm base) {
            this.base = base;
            this.lat = base.lat();
            this.lon = base.lon();
            this.altM = (base.altitudeFt() != null ? base.altitudeFt() : 350.0) * 0.3048;
            this.speedMps = (base.groundSpeedKt() != null ? base.groundSpeedKt() : 120.0) * 0.514444;
            this.trackDeg = base.trackDeg() != null ? base.trackDeg() : 90.0;
        }
    }

    private final ScenarioParams params;
    private final List<UavSimState> uavs = new ArrayList<>();
    private final Map<String, UavSimState> uavByFlightId = new LinkedHashMap<>();
    private final List<AdsbSimState> adsbStates = new ArrayList<>();
    private final List<DynamicNfzSpec> nfzSpecs;
    private final List<MetarReportClientVm> metarReports;
    private final PriorityQueue<QueuedCommand> commandQueue = new PriorityQueue<>();
    private final Random rng;

    private int simTimeSec = 0;
    private final Set<String> activeNmacPairs = new HashSet<>();
    private final Set<String> activeLosPairs = new HashSet<>();
    private final Set<String> activeAcasPairs = new HashSet<>();
    private final Set<String> activeNfzBreaches = new HashSet<>();
    private final Set<String> activeAdsbBreaches = new HashSet<>();

    private final Set<String> layer1ResolvedPairs = Collections.synchronizedSet(new HashSet<>());
    private final Set<String> acasTriggeredPairsEver = Collections.synchronizedSet(new HashSet<>());

    private int nmacCount = 0;
    private int losCount = 0;
    private int nfzBreachCount = 0;
    private int adsbBreachCount = 0;
    private int acasRaTriggerCount = 0;
    private double minObservedSeparationM = 9999.0;

    private final List<Double> tickLatenciesMs = new CopyOnWriteArrayList<>();
    private final List<Double> autoAtcExecLatenciesMs = new CopyOnWriteArrayList<>();
    private final Set<String> advisedConflictKeys = Collections.synchronizedSet(new HashSet<>());
    private final Set<String> cacheHitPairs = Collections.synchronizedSet(new HashSet<>());

    public BenchmarkWorldInteropClient(ScenarioParams params, GeneratedScenario scenario) {
        this.params = params;
        this.rng = new Random(params.seed() ^ 0x5DEECE66DL);
        this.nfzSpecs = scenario.nfzZones();
        this.metarReports = scenario.metarReports();

        for (FlightSeedSpec spec : scenario.flights()) {
            List<Double> endPt = spec.flight().plannedRoute().coordinates().getLast();
            double dNorth = (endPt.get(1) - spec.startLat()) * 111_320.0;
            double dEast = (endPt.get(0) - spec.startLon()) * 111_320.0 * Math.cos(Math.toRadians(spec.startLat()));
            double nomDist = Math.hypot(dNorth, dEast);
            UavSimState st = new UavSimState(spec, nomDist, params.windSpeedMs(), rng);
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

        double windFactor = 1.0 + K_WIND * (Math.max(0.0, params.windSpeedMs()) / DEFAULT_WIND_TOLERANCE_MS);

        for (UavSimState u : uavs) {
            if (u.completed) {
                continue;
            }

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
                u.actualEnergyWh += (HOVER_POWER_W * windFactor) / 3600.0;
            } else {
                double wpLat = u.hasGoto ? u.gotoLat : u.destLat;
                double wpLon = u.hasGoto ? u.gotoLon : u.destLon;
                double distToWp = haversineMeters(u.lat, u.lon, wpLat, wpLon);

                if (u.hasGoto && distToWp <= 38.0) {
                    u.hasGoto = false;
                    u.flightMode = "CRUISE";
                    wpLat = u.destLat;
                    wpLon = u.destLon;
                    distToWp = haversineMeters(u.lat, u.lon, wpLat, wpLon);
                }

                if (!u.hasGoto && distToWp <= u.cruiseSpeedMps) {
                    u.lat = u.destLat;
                    u.lon = u.destLon;
                    u.actualDistanceM += distToWp;
                    u.actualEnergyWh += (CRUISE_POWER_W * windFactor) * (distToWp / u.cruiseSpeedMps) / 3600.0;
                    u.completed = true;
                    u.completionSec = simTimeSec;
                    u.speedMps = 0.0;
                    u.verticalSpeedMps = 0.0;
                    u.flightMode = "LANDED";
                    continue;
                }

                double desiredHeading = bearingDeg(u.lat, u.lon, wpLat, wpLon);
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
                u.actualDistanceM += haversineMeters(u.lat, u.lon, nextLat, nextLon);
                u.lat = nextLat;
                u.lon = nextLon;

                double altDiff = u.targetAltM - u.altM;
                if (Math.abs(altDiff) <= 0.5) {
                    u.altM = u.targetAltM;
                    u.verticalSpeedMps = 0.0;
                    if ("ALTITUDE_CHANGE".equals(u.flightMode)) {
                        u.flightMode = "CRUISE";
                    }
                } else if (altDiff > 0) {
                    double stepAlt = Math.min(altDiff, CLIMB_RATE_MPS);
                    u.altM += stepAlt;
                    u.verticalSpeedMps = stepAlt;
                } else {
                    double stepAlt = Math.min(-altDiff, DESCENT_RATE_MPS);
                    u.altM -= stepAlt;
                    u.verticalSpeedMps = -stepAlt;
                }

                double climbPower = u.verticalSpeedMps > 0.2 ? CLIMB_EXCESS_W : 0.0;
                u.actualEnergyWh += (CRUISE_POWER_W * windFactor + climbPower) / 3600.0;
            }
            u.batteryPct = Math.max(1.0, u.batteryPct - ((u.actualEnergyWh > 0 ? 0.015 : 0.0)));
        }

        for (AdsbSimState ac : adsbStates) {
            double rad = Math.toRadians(ac.trackDeg);
            double cosLat = Math.max(0.1, Math.cos(Math.toRadians(ac.lat)));
            ac.lat += (Math.cos(rad) * ac.speedMps) / 111_320.0;
            ac.lon += (Math.sin(rad) * ac.speedMps) / (111_320.0 * cosLat);
        }

        publishTelemetrySnapshots();
        evaluateGroundTruthMetrics();
        if (params.mode() != AblationMode.BASELINE) {
            evaluateAcasRaLayer2();
        }
    }

    private void publishTelemetrySnapshots() {
        double sigma = Math.max(0.0, params.gpsNoiseSigmaM());
        for (UavSimState u : uavs) {
            if (u.completed) {
                continue;
            }
            double rLat = u.lat;
            double rLon = u.lon;
            double rAlt = u.altM;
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
        if (u == null || u.completed) {
            return;
        }
        String type = cmd.commandType().toUpperCase(Locale.ROOT);
        switch (type) {
            case "SET_ALTITUDE" -> {
                Object targetObj = cmd.parameters() != null ? cmd.parameters().get("targetAltitude") : null;
                if (targetObj instanceof Number n) {
                    u.targetAltM = Math.max(30.0, Math.min(145.0, n.doubleValue()));
                    u.flightMode = "ALTITUDE_CHANGE";
                    u.altOverrideUntilSec = simTimeSec + (cmd.fromAcas() ? 30 : 60);
                }
            }
            case "HOVER" -> {
                int dur = 60;
                Object dObj = cmd.parameters() != null ? cmd.parameters().get("durationSeconds") : null;
                if (dObj instanceof Number n) {
                    dur = Math.max(10, Math.min(180, n.intValue()));
                }
                u.holdUntilSec = simTimeSec + dur;
                u.speedMps = 0.0;
                u.flightMode = "LOITER";
            }
            case "GOTO" -> {
                Object latObj = cmd.parameters() != null ? cmd.parameters().get("latitude") : null;
                Object lonObj = cmd.parameters() != null ? cmd.parameters().get("longitude") : null;
                Object altObj = cmd.parameters() != null ? cmd.parameters().get("altitude") : null;
                if (latObj instanceof Number nLat && lonObj instanceof Number nLon) {
                    u.gotoLat = nLat.doubleValue();
                    u.gotoLon = nLon.doubleValue();
                    u.hasGoto = true;
                    u.holdUntilSec = -1;
                    u.flightMode = "GOTO";
                }
                if (altObj instanceof Number nAlt) {
                    u.targetAltM = Math.max(30.0, Math.min(145.0, nAlt.doubleValue()));
                }
            }
            case "CONFIGURE" -> {
                Object speedObj = cmd.parameters() != null
                        ? (cmd.parameters().get("targetSpeedMps") != null
                                ? cmd.parameters().get("targetSpeedMps")
                                : cmd.parameters().get("speed"))
                        : null;
                if (speedObj instanceof Number n) {
                    double targetSpeed = Math.max(4.0, Math.min(22.0, n.doubleValue()));
                    u.cruiseSpeedMps = targetSpeed;
                    if (u.holdUntilSec <= 0) {
                        u.speedMps = targetSpeed;
                    }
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
            default -> {
            }
        }
    }

    private void evaluateGroundTruthMetrics() {
        List<AirspaceZoneClientVm> activeZones = getActiveAirspaceZones();

        for (int i = 0; i < uavs.size(); i++) {
            UavSimState a = uavs.get(i);
            if (a.completed) {
                continue;
            }
            for (int j = i + 1; j < uavs.size(); j++) {
                UavSimState b = uavs.get(j);
                if (b.completed) {
                    continue;
                }
                double dHoriz = haversineMeters(a.lat, a.lon, b.lat, b.lon);
                double dVert = Math.abs(a.altM - b.altM);
                double sep3d = Math.hypot(dHoriz, dVert * 3.0);
                if (dHoriz < minObservedSeparationM && dVert < VERT_LOS_M) {
                    minObservedSeparationM = Math.min(minObservedSeparationM, Math.min(dHoriz, sep3d));
                }

                String pairKey = canonicalPair(a.flight.id(), b.flight.id());
                boolean isNmac = dHoriz < HORIZ_NMAC_M && dVert < VERT_NMAC_M;
                if (isNmac) {
                    if (activeNmacPairs.add(pairKey)) {
                        nmacCount++;
                    }
                } else {
                    activeNmacPairs.remove(pairKey);
                }

                boolean isLos = dHoriz < HORIZ_LOS_M && dVert < VERT_LOS_M;
                if (isLos) {
                    if (activeLosPairs.add(pairKey)) {
                        losCount++;
                    }
                } else {
                    activeLosPairs.remove(pairKey);
                }
            }

            for (AirspaceZoneClientVm z : activeZones) {
                String zKey = a.flight.id() + "::" + z.id();
                double floor = z.altitudeFloor() != null ? z.altitudeFloor() : 0.0;
                double ceiling = z.altitudeCeiling() != null ? z.altitudeCeiling() : Double.MAX_VALUE;
                boolean inside = a.altM >= floor && a.altM <= ceiling && isPointInZone(a.lat, a.lon, z);
                if (inside) {
                    if (activeNfzBreaches.add(zKey)) {
                        nfzBreachCount++;
                    }
                } else {
                    activeNfzBreaches.remove(zKey);
                }
            }

            for (AdsbSimState ac : adsbStates) {
                String acKey = a.flight.id() + "::" + ac.base.hex();
                double dHoriz = haversineMeters(a.lat, a.lon, ac.lat, ac.lon);
                double dVert = Math.abs(a.altM - ac.altM);
                boolean breach = dHoriz < ADSB_MIN_HORIZ_M && dVert < ADSB_MIN_VERT_M;
                if (breach) {
                    if (activeAdsbBreaches.add(acKey)) {
                        adsbBreachCount++;
                    }
                } else {
                    activeAdsbBreaches.remove(acKey);
                }
            }
        }
    }

    private void evaluateAcasRaLayer2() {
        for (int i = 0; i < uavs.size(); i++) {
            UavSimState a = uavs.get(i);
            if (a.completed || a.publishedTelemetry == null) {
                continue;
            }
            for (int j = i + 1; j < uavs.size(); j++) {
                UavSimState b = uavs.get(j);
                if (b.completed || b.publishedTelemetry == null) {
                    continue;
                }
                TelemetryClientVm ta = a.publishedTelemetry;
                TelemetryClientVm tb = b.publishedTelemetry;
                double distHoriz = haversineMeters(ta.latitude(), ta.longitude(), tb.latitude(), tb.longitude());
                double distVert = Math.abs(ta.altitude() - tb.altitude());

                if (distHoriz > ACAS_RA_MAX_DIST_M + 100.0) {
                    activeAcasPairs.remove(canonicalPair(a.flight.id(), b.flight.id()));
                    continue;
                }

                double[] cpa = computeCpa(ta, tb);
                double tcpa = cpa[0];
                double dcpa = cpa[1];
                double projVert = cpa[2];

                boolean immediateNmac = distHoriz < HORIZ_NMAC_M && distVert < VERT_NMAC_M;
                boolean imminentAcas = immediateNmac
                        || (distHoriz < ACAS_RA_MAX_DIST_M
                                && tcpa >= 0.0 && tcpa <= ACAS_RA_TCPA_SEC
                                && dcpa < HORIZ_LOS_M
                                && projVert < VERT_LOS_M);

                String pairKey = canonicalPair(a.flight.id(), b.flight.id());
                if (imminentAcas) {
                    if (activeAcasPairs.add(pairKey)) {
                        acasRaTriggerCount++;
                        acasTriggeredPairsEver.add(pairKey);
                        dispatchAcasCoordinatedVertical(a, b);
                    }
                } else if (distHoriz > HORIZ_LOS_M + 50.0 || distVert >= VERT_LOS_M + 10.0) {
                    activeAcasPairs.remove(pairKey);
                }
            }
        }
    }

    private void dispatchAcasCoordinatedVertical(UavSimState a, UavSimState b) {
        boolean aClimbs = Math.abs(a.altM - b.altM) >= 3.0
                ? a.altM > b.altM
                : a.flight.id().compareTo(b.flight.id()) < 0;

        UavSimState climber = aClimbs ? a : b;
        UavSimState descender = aClimbs ? b : a;

        double descenderTarget = Math.max(35.0, Math.round(descender.altM - 30.0));
        double climberTarget = Math.min(145.0, Math.max(Math.round(climber.altM + 30.0), descenderTarget + 45.0));
        if (climberTarget - descenderTarget < 40.0 && descenderTarget > 35.0) {
            descenderTarget = Math.max(35.0, climberTarget - 45.0);
        }

        int latA = sampleC2Latency();
        int latB = sampleC2Latency();
        commandQueue.add(new QueuedCommand(
                simTimeSec + latA, climber.flight.id(), "SET_ALTITUDE",
                Map.of("targetAltitude", climberTarget), true));
        commandQueue.add(new QueuedCommand(
                simTimeSec + latB, descender.flight.id(), "SET_ALTITUDE",
                Map.of("targetAltitude", descenderTarget), true));
    }

    private double[] computeCpa(TelemetryClientVm a, TelemetryClientVm b) {
        double avgLat = (a.latitude() + b.latitude()) / 2.0;
        double cosLat = Math.max(0.1, Math.cos(Math.toRadians(avgLat)));
        double rx = (b.longitude() - a.longitude()) * 111_320.0 * cosLat;
        double ry = (b.latitude() - a.latitude()) * 111_320.0;

        double radA = Math.toRadians(a.heading() != null ? a.heading() : 0.0);
        double radB = Math.toRadians(b.heading() != null ? b.heading() : 0.0);
        double spA = a.speed() != null ? a.speed() : 0.0;
        double spB = b.speed() != null ? b.speed() : 0.0;
        double vx = spB * Math.sin(radB) - spA * Math.sin(radA);
        double vy = spB * Math.cos(radB) - spA * Math.cos(radA);
        double vzA = a.verticalSpeed() != null ? a.verticalSpeed() : 0.0;
        double vzB = b.verticalSpeed() != null ? b.verticalSpeed() : 0.0;
        double vzRel = vzB - vzA;

        double dvSq = vx * vx + vy * vy;
        double tcpa = dvSq > 0.01 ? -((rx * vx + ry * vy) / dvSq) : 0.0;
        if (tcpa < 0.0) {
            tcpa = 0.0;
        }
        double cx = rx + vx * tcpa;
        double cy = ry + vy * tcpa;
        double dcpa = Math.hypot(cx, cy);
        double projVert = Math.abs((b.altitude() - a.altitude()) + vzRel * tcpa);
        return new double[] { tcpa, dcpa, projVert };
    }

    public void recordTickLatencyMs(double ms) {
        tickLatenciesMs.add(ms);
    }

    public void recordAutoAtcExecLatencyMs(double ms) {
        autoAtcExecLatenciesMs.add(ms);
    }

    public void recordAdvisedConflict(String conflictId) {
        if (conflictId != null && !conflictId.isBlank()) {
            advisedConflictKeys.add(conflictId);
        }
    }

    public boolean hasAdvisedConflict(String conflictId) {
        return conflictId != null && advisedConflictKeys.contains(conflictId);
    }

    public int getLayer1ResolvedCount() {
        return layer1ResolvedPairs.size();
    }

    public RunMetrics summarize(List<Double> coldLlmLatenciesMs) {
        List<Double> delays = new ArrayList<>();
        List<Double> deltaWhs = new ArrayList<>();
        List<Double> deltaSocs = new ArrayList<>();
        List<Double> extraDistancesKm = new ArrayList<>();
        int completedCount = 0;

        for (UavSimState u : uavs) {
            if (u.completed) {
                completedCount++;
                delays.add((double) Math.max(0, u.completionSec - u.nominalCompletionSec));
            } else {
                // Estimate remaining time beyond simulation horizon as conservative delay bound
                double remDist = haversineMeters(u.lat, u.lon, u.destLat, u.destLon);
                int estTotalSec = simTimeSec + (int) Math.ceil(remDist / u.cruiseSpeedMps);
                delays.add((double) Math.max(0, estTotalSec - u.nominalCompletionSec));
            }
            double remDirectM = u.completed ? 0.0 : haversineMeters(u.lat, u.lon, u.destLat, u.destLon);
            double totalEstDistM = u.actualDistanceM + remDirectM;
            double remEnergyWh = u.completed
                    ? 0.0
                    : (CRUISE_POWER_W * (1.0 + K_WIND * (params.windSpeedMs() / DEFAULT_WIND_TOLERANCE_MS)))
                            * (remDirectM / u.cruiseSpeedMps) / 3600.0;
            double dWh = Math.max(0.0, (u.actualEnergyWh + remEnergyWh) - u.nominalEnergyWh);
            deltaWhs.add(dWh);
            deltaSocs.add((dWh / BATTERY_CAPACITY_WH) * 100.0);
            extraDistancesKm.add(Math.max(0.0, (totalEstDistM - u.nominalDistanceM) / 1000.0));
        }

        int layer1OnlyCount = 0;
        for (String p : layer1ResolvedPairs) {
            if (!acasTriggeredPairsEver.contains(p)) {
                layer1OnlyCount++;
            }
        }
        int totalManaged = layer1OnlyCount + acasRaTriggerCount;
        double interceptionPct = (params.mode() == AblationMode.BASELINE || params.mode() == AblationMode.ACAS_ONLY)
                ? 0.0
                : (totalManaged > 0 ? (layer1OnlyCount * 100.0) / totalManaged : 100.0);
        double cacheHitRatePct = layer1ResolvedPairs.isEmpty() || params.mode() != AblationMode.TWO_LAYER_HYBRID_AI
                ? 0.0
                : Math.min(100.0, (cacheHitPairs.size() * 100.0) / layer1ResolvedPairs.size());

        return new RunMetrics(
                params.scenarioTag(),
                params.mode(),
                params.uavCount(),
                params.seed(),
                params.windSpeedMs(),
                params.gpsNoiseSigmaM(),
                params.c2LatencyMaxSec(),
                params.uncertaintyTubeEnabled(),
                params.aStarEnabled(),
                nmacCount,
                losCount,
                nfzBreachCount,
                adsbBreachCount,
                layer1ResolvedPairs.size(),
                acasRaTriggerCount,
                interceptionPct,
                minObservedSeparationM >= 9990.0 ? 500.0 : minObservedSeparationM,
                mean(delays),
                BenchmarkConfig.percentile(delays, 95.0),
                mean(deltaWhs),
                mean(deltaSocs),
                mean(extraDistancesKm),
                uavs.isEmpty() ? 0.0 : (completedCount * 100.0) / uavs.size(),
                BenchmarkConfig.percentile(tickLatenciesMs, 50.0),
                BenchmarkConfig.percentile(tickLatenciesMs, 95.0),
                BenchmarkConfig.percentile(tickLatenciesMs, 99.0),
                BenchmarkConfig.percentile(autoAtcExecLatenciesMs, 50.0),
                BenchmarkConfig.percentile(autoAtcExecLatenciesMs, 95.0),
                BenchmarkConfig.percentile(coldLlmLatenciesMs, 50.0),
                cacheHitRatePct);
    }

    @Override
    public Optional<FlightClientVm> getFlightById(String flightId) {
        UavSimState st = uavByFlightId.get(flightId);
        return st != null ? Optional.of(st.flight) : Optional.empty();
    }

    @Override
    public List<FlightClientVm> getFlights(String status, String hubId) {
        if ("diverted".equalsIgnoreCase(status)) {
            return List.of();
        }
        List<FlightClientVm> active = new ArrayList<>();
        for (UavSimState u : uavs) {
            if (!u.completed) {
                active.add(u.flight);
            }
        }
        return active;
    }

    @Override
    public Optional<HubClientVm> getHubById(String hubId) {
        return Optional.empty();
    }

    @Override
    public List<HubClientVm> getAllHubs() {
        return List.of();
    }

    @Override
    public List<DroneClientVm> getAllDrones() {
        return List.of();
    }

    @Override
    public Optional<TelemetryClientVm> getLatestTelemetryByFlight(String flightId) {
        UavSimState st = uavByFlightId.get(flightId);
        return (st != null && !st.completed && st.publishedTelemetry != null)
                ? Optional.of(st.publishedTelemetry)
                : Optional.empty();
    }

    @Override
    public List<TelemetryClientVm> getActiveTelemetry() {
        List<TelemetryClientVm> res = new ArrayList<>();
        for (UavSimState u : uavs) {
            if (!u.completed && u.publishedTelemetry != null) {
                res.add(u.publishedTelemetry);
            }
        }
        return res;
    }

    @Override
    public Optional<WeatherGoNoGoClientVm> getWeatherGoNoGo(String hubId) {
        return Optional.empty();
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
    public List<NotamItemClientVm> getNotams() {
        return List.of();
    }

    @Override
    public Optional<AirspaceCheckPathClientVm> checkAirspacePath(List<RoutePointVm> points) {
        if (points == null || points.isEmpty()) {
            return Optional.of(new AirspaceCheckPathClientVm(true, List.of()));
        }
        List<AirspaceZoneClientVm> zones = getActiveAirspaceZones();
        if (zones.isEmpty()) {
            return Optional.of(new AirspaceCheckPathClientVm(true, List.of()));
        }
        List<Map<String, Object>> violations = new ArrayList<>();
        for (int i = 0; i < points.size(); i++) {
            RoutePointVm p1 = points.get(i);
            if (isAnyZoneViolated(p1.lat(), p1.lon(), p1.alt(), zones)) {
                violations.add(Map.of("index", i, "reason", "Point inside active NFZ"));
            }
            if (i + 1 < points.size()) {
                RoutePointVm p2 = points.get(i + 1);
                double segM = haversineMeters(p1.lat(), p1.lon(), p2.lat(), p2.lon());
                int steps = Math.max(1, (int) Math.ceil(segM / 60.0));
                for (int s = 1; s < steps; s++) {
                    double frac = (double) s / steps;
                    double iLat = p1.lat() + (p2.lat() - p1.lat()) * frac;
                    double iLon = p1.lon() + (p2.lon() - p1.lon()) * frac;
                    double iAlt = p1.alt() + (p2.alt() - p1.alt()) * frac;
                    if (isAnyZoneViolated(iLat, iLon, iAlt, zones)) {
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
        if (nfzSpecs == null || nfzSpecs.isEmpty()) {
            return List.of();
        }
        List<AirspaceZoneClientVm> active = new ArrayList<>();
        for (DynamicNfzSpec spec : nfzSpecs) {
            if (simTimeSec >= spec.activateAtSec()) {
                active.add(spec.zone());
            }
        }
        return active;
    }

    @Override
    public List<MetarReportClientVm> getMetarReports() {
        return metarReports;
    }

    @Override
    public List<ConflictClientVm> getActiveConflicts() {
        return List.of();
    }

    @Override
    public List<EmergencyIncidentClientVm> getEmergencyIncidents(
            boolean activeOnly) {
        return List.of();
    }

    @Override
    public Map<String, Object> getFleetOverview() {
        return Map.of();
    }

    @Override
    public boolean sendDroneCommand(
            String droneId,
            String flightId,
            String commandType,
            int priority,
            Map<String, Object> parameters) {
        if (flightId == null || !uavByFlightId.containsKey(flightId)) {
            return false;
        }
        int delaySec = sampleC2Latency();
        commandQueue.add(new QueuedCommand(
                simTimeSec + delaySec,
                flightId,
                commandType,
                parameters != null ? new HashMap<>(parameters) : Map.of(),
                false));
        return true;
    }

    @Override
    public void resolveConflictsForFlight(
            String flightId,
            String partnerFlightId,
            String strategy,
            Map<String, Object> actions) {
        if (flightId == null || flightId.isBlank()) {
            return;
        }
        String partner = (partnerFlightId != null && !partnerFlightId.isBlank()) ? partnerFlightId : "adsb_or_other";
        String pair = canonicalPair(flightId, partner);
        layer1ResolvedPairs.add(pair);
        if (advisedConflictKeys.contains("pc-flight:" + flightId + "::flight:" + partner)
                || advisedConflictKeys.contains("pc-flight:" + partner + "::flight:" + flightId)) {
            cacheHitPairs.add(pair);
        }
    }

    private int sampleC2Latency() {
        int lo = Math.max(0, params.c2LatencyMinSec());
        int hi = Math.max(lo, params.c2LatencyMaxSec());
        return lo == hi ? lo : lo + rng.nextInt(hi - lo + 1);
    }

    private static boolean isAnyZoneViolated(
            double lat, double lon, double alt, List<AirspaceZoneClientVm> zones) {
        for (AirspaceZoneClientVm z : zones) {
            double floor = z.altitudeFloor() != null ? z.altitudeFloor() : 0.0;
            double ceiling = z.altitudeCeiling() != null ? z.altitudeCeiling() : Double.MAX_VALUE;
            if (alt >= floor && alt <= ceiling && isPointInZone(lat, lon, z)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isPointInZone(double lat, double lon, AirspaceZoneClientVm zone) {
        if (zone.geometry() == null || zone.geometry().coordinates() == null
                || zone.geometry().coordinates().isEmpty()) {
            return false;
        }
        List<List<Double>> ring = zone.geometry().coordinates().getFirst();
        if (ring == null || ring.size() < 3) {
            return false;
        }
        boolean inside = false;
        for (int i = 0, j = ring.size() - 1; i < ring.size(); j = i++) {
            double xi = ring.get(i).get(0);
            double yi = ring.get(i).get(1);
            double xj = ring.get(j).get(0);
            double yj = ring.get(j).get(1);
            boolean intersect = ((yi > lat) != (yj > lat))
                    && (lon < (xj - xi) * (lat - yi) / ((yj - yi) + 1e-12) + xi);
            if (intersect) {
                inside = !inside;
            }
        }
        return inside;
    }

    private static String canonicalPair(String a, String b) {
        return a.compareTo(b) <= 0 ? a + "::" + b : b + "::" + a;
    }

    private static double mean(List<Double> list) {
        if (list == null || list.isEmpty()) {
            return 0.0;
        }
        double s = 0.0;
        for (double v : list) {
            s += v;
        }
        return s / list.size();
    }

    private static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2.0) * Math.sin(dLat / 2.0)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                        * Math.sin(dLon / 2.0) * Math.sin(dLon / 2.0);
        return EARTH_RADIUS_M * 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(1.0 - a));
    }

    private static double bearingDeg(double lat1, double lon1, double lat2, double lon2) {
        double y = Math.sin(Math.toRadians(lon2 - lon1)) * Math.cos(Math.toRadians(lat2));
        double x = Math.cos(Math.toRadians(lat1)) * Math.sin(Math.toRadians(lat2))
                - Math.sin(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                        * Math.cos(Math.toRadians(lon2 - lon1));
        return (Math.toDegrees(Math.atan2(y, x)) + 360.0) % 360.0;
    }
}
