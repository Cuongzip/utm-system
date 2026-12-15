package com.utm.intelligence.foresight.infrastructure.benchmark;

import com.utm.intelligence.foresight.domain.benchmark.BenchmarkConfig;
import com.utm.intelligence.foresight.domain.benchmark.BenchmarkConfig.AblationMode;
import com.utm.intelligence.foresight.domain.benchmark.BenchmarkConfig.RunMetrics;
import com.utm.intelligence.foresight.domain.benchmark.BenchmarkConfig.ScenarioParams;
import com.utm.intelligence.foresight.infrastructure.benchmark.BenchmarkWorldModels.AdsbSimState;
import com.utm.intelligence.foresight.infrastructure.benchmark.BenchmarkWorldModels.QueuedCommand;
import com.utm.intelligence.foresight.infrastructure.benchmark.BenchmarkWorldModels.UavSimState;
import com.utm.intelligence.shared.model.AirspaceZoneClientVm;
import com.utm.intelligence.shared.model.TelemetryClientVm;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.IntSupplier;

final class BenchmarkAcasEngine {

    private final ScenarioParams params;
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

    BenchmarkAcasEngine(ScenarioParams params) {
        this.params = params;
    }

    void evaluateGroundTruthMetrics(
            List<UavSimState> uavs, List<AdsbSimState> adsbStates, List<AirspaceZoneClientVm> activeZones) {
        for (int i = 0; i < uavs.size(); i++) {
            UavSimState a = uavs.get(i);
            if (a.completed) continue;
            for (int j = i + 1; j < uavs.size(); j++) {
                UavSimState b = uavs.get(j);
                if (b.completed) continue;
                double dHoriz = BenchmarkWorldModels.haversineMeters(a.lat, a.lon, b.lat, b.lon);
                double dVert = Math.abs(a.altM - b.altM);
                double sep3d = Math.hypot(dHoriz, dVert * 3.0);
                if (dHoriz < minObservedSeparationM && dVert < BenchmarkWorldModels.VERT_LOS_M) {
                    minObservedSeparationM = Math.min(minObservedSeparationM, Math.min(dHoriz, sep3d));
                }

                String pairKey = BenchmarkWorldModels.canonicalPair(a.flight.id(), b.flight.id());
                boolean isNmac = dHoriz < BenchmarkWorldModels.HORIZ_NMAC_M && dVert < BenchmarkWorldModels.VERT_NMAC_M;
                if (isNmac) {
                    if (activeNmacPairs.add(pairKey)) nmacCount++;
                } else {
                    activeNmacPairs.remove(pairKey);
                }

                boolean isLos = dHoriz < BenchmarkWorldModels.HORIZ_LOS_M && dVert < BenchmarkWorldModels.VERT_LOS_M;
                if (isLos) {
                    if (activeLosPairs.add(pairKey)) losCount++;
                } else {
                    activeLosPairs.remove(pairKey);
                }
            }

            for (AirspaceZoneClientVm z : activeZones) {
                String zKey = a.flight.id() + "::" + z.id();
                double floor = z.altitudeFloor() != null ? z.altitudeFloor() : 0.0;
                double ceiling = z.altitudeCeiling() != null ? z.altitudeCeiling() : Double.MAX_VALUE;
                boolean inside = a.altM >= floor && a.altM <= ceiling && BenchmarkWorldModels.isPointInZone(a.lat, a.lon, z);
                if (inside) {
                    if (activeNfzBreaches.add(zKey)) nfzBreachCount++;
                } else {
                    activeNfzBreaches.remove(zKey);
                }
            }

            for (AdsbSimState ac : adsbStates) {
                String acKey = a.flight.id() + "::" + ac.base.hex();
                double dHoriz = BenchmarkWorldModels.haversineMeters(a.lat, a.lon, ac.lat, ac.lon);
                double dVert = Math.abs(a.altM - ac.altM);
                boolean breach = dHoriz < BenchmarkWorldModels.ADSB_MIN_HORIZ_M
                        && dVert < BenchmarkWorldModels.ADSB_MIN_VERT_M;
                if (breach) {
                    if (activeAdsbBreaches.add(acKey)) adsbBreachCount++;
                } else {
                    activeAdsbBreaches.remove(acKey);
                }
            }
        }
    }

    void evaluateAcasRaLayer2(
            List<UavSimState> uavs, int simTimeSec, PriorityQueue<QueuedCommand> commandQueue, IntSupplier latencySampler) {
        for (int i = 0; i < uavs.size(); i++) {
            UavSimState a = uavs.get(i);
            if (a.completed || a.publishedTelemetry == null) continue;
            for (int j = i + 1; j < uavs.size(); j++) {
                UavSimState b = uavs.get(j);
                if (b.completed || b.publishedTelemetry == null) continue;
                TelemetryClientVm ta = a.publishedTelemetry;
                TelemetryClientVm tb = b.publishedTelemetry;
                double distHoriz = BenchmarkWorldModels.haversineMeters(
                        ta.latitude(), ta.longitude(), tb.latitude(), tb.longitude());
                double distVert = Math.abs(ta.altitude() - tb.altitude());

                if (distHoriz > BenchmarkWorldModels.ACAS_RA_MAX_DIST_M + 100.0) {
                    activeAcasPairs.remove(BenchmarkWorldModels.canonicalPair(a.flight.id(), b.flight.id()));
                    continue;
                }

                double[] cpa = computeCpa(ta, tb);
                boolean immediateNmac = distHoriz < BenchmarkWorldModels.HORIZ_NMAC_M
                        && distVert < BenchmarkWorldModels.VERT_NMAC_M;
                boolean imminentAcas = immediateNmac
                        || (distHoriz < BenchmarkWorldModels.ACAS_RA_MAX_DIST_M
                                && cpa[0] >= 0.0 && cpa[0] <= BenchmarkWorldModels.ACAS_RA_TCPA_SEC
                                && cpa[1] < BenchmarkWorldModels.HORIZ_LOS_M
                                && cpa[2] < BenchmarkWorldModels.VERT_LOS_M);

                String pairKey = BenchmarkWorldModels.canonicalPair(a.flight.id(), b.flight.id());
                if (imminentAcas) {
                    if (activeAcasPairs.add(pairKey)) {
                        acasRaTriggerCount++;
                        acasTriggeredPairsEver.add(pairKey);
                        dispatchAcasCoordinatedVertical(a, b, simTimeSec, commandQueue, latencySampler);
                    }
                } else if (distHoriz > BenchmarkWorldModels.HORIZ_LOS_M + 50.0
                        || distVert >= BenchmarkWorldModels.VERT_LOS_M + 10.0) {
                    activeAcasPairs.remove(pairKey);
                }
            }
        }
    }

    void recordTickLatencyMs(double ms) {
        tickLatenciesMs.add(ms);
    }

    void recordAutoAtcExecLatencyMs(double ms) {
        autoAtcExecLatenciesMs.add(ms);
    }

    void recordAdvisedConflict(String conflictId) {
        if (conflictId != null && !conflictId.isBlank()) {
            advisedConflictKeys.add(conflictId);
        }
    }

    boolean hasAdvisedConflict(String conflictId) {
        return conflictId != null && advisedConflictKeys.contains(conflictId);
    }

    int getLayer1ResolvedCount() {
        return layer1ResolvedPairs.size();
    }

    void recordLayer1Resolution(String flightId, String partnerFlightId) {
        if (flightId == null || flightId.isBlank()) return;
        String partner = (partnerFlightId != null && !partnerFlightId.isBlank()) ? partnerFlightId : "adsb_or_other";
        String pair = BenchmarkWorldModels.canonicalPair(flightId, partner);
        layer1ResolvedPairs.add(pair);
        if (advisedConflictKeys.contains("pc-flight:" + flightId + "::flight:" + partner)
                || advisedConflictKeys.contains("pc-flight:" + partner + "::flight:" + flightId)) {
            cacheHitPairs.add(pair);
        }
    }

    RunMetrics summarize(List<UavSimState> uavs, int simTimeSec, List<Double> coldLlmLatenciesMs) {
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
                double remDist = BenchmarkWorldModels.haversineMeters(u.lat, u.lon, u.destLat, u.destLon);
                int estTotalSec = simTimeSec + (int) Math.ceil(remDist / u.cruiseSpeedMps);
                delays.add((double) Math.max(0, estTotalSec - u.nominalCompletionSec));
            }
            double remDirectM = u.completed ? 0.0 : BenchmarkWorldModels.haversineMeters(u.lat, u.lon, u.destLat, u.destLon);
            double totalEstDistM = u.actualDistanceM + remDirectM;
            double windFactor = 1.0 + BenchmarkWorldModels.K_WIND
                    * (params.windSpeedMs() / BenchmarkWorldModels.DEFAULT_WIND_TOLERANCE_MS);
            double remEnergyWh = u.completed ? 0.0
                    : (BenchmarkWorldModels.CRUISE_POWER_W * windFactor) * (remDirectM / u.cruiseSpeedMps) / 3600.0;
            double dWh = Math.max(0.0, (u.actualEnergyWh + remEnergyWh) - u.nominalEnergyWh);
            deltaWhs.add(dWh);
            deltaSocs.add((dWh / BenchmarkWorldModels.BATTERY_CAPACITY_WH) * 100.0);
            extraDistancesKm.add(Math.max(0.0, (totalEstDistM - u.nominalDistanceM) / 1000.0));
        }

        int layer1OnlyCount = 0;
        for (String p : layer1ResolvedPairs) {
            if (!acasTriggeredPairsEver.contains(p)) layer1OnlyCount++;
        }
        int totalManaged = layer1OnlyCount + acasRaTriggerCount;
        double interceptionPct = (params.mode() == AblationMode.BASELINE || params.mode() == AblationMode.ACAS_ONLY)
                ? 0.0
                : (totalManaged > 0 ? (layer1OnlyCount * 100.0) / totalManaged : 100.0);
        double cacheHitRatePct = layer1ResolvedPairs.isEmpty() || params.mode() != AblationMode.TWO_LAYER_HYBRID_AI
                ? 0.0
                : Math.min(100.0, (cacheHitPairs.size() * 100.0) / layer1ResolvedPairs.size());

        return new RunMetrics(
                params.scenarioTag(), params.mode(), params.uavCount(), params.seed(),
                params.windSpeedMs(), params.gpsNoiseSigmaM(), params.c2LatencyMaxSec(),
                params.uncertaintyTubeEnabled(), params.aStarEnabled(),
                nmacCount, losCount, nfzBreachCount, adsbBreachCount,
                layer1ResolvedPairs.size(), acasRaTriggerCount, interceptionPct,
                minObservedSeparationM >= 9990.0 ? 500.0 : minObservedSeparationM,
                BenchmarkWorldModels.mean(delays), BenchmarkConfig.percentile(delays, 95.0),
                BenchmarkWorldModels.mean(deltaWhs), BenchmarkWorldModels.mean(deltaSocs),
                BenchmarkWorldModels.mean(extraDistancesKm),
                uavs.isEmpty() ? 0.0 : (completedCount * 100.0) / uavs.size(),
                BenchmarkConfig.percentile(tickLatenciesMs, 50.0),
                BenchmarkConfig.percentile(tickLatenciesMs, 95.0),
                BenchmarkConfig.percentile(tickLatenciesMs, 99.0),
                BenchmarkConfig.percentile(autoAtcExecLatenciesMs, 50.0),
                BenchmarkConfig.percentile(autoAtcExecLatenciesMs, 95.0),
                BenchmarkConfig.percentile(coldLlmLatenciesMs, 50.0),
                cacheHitRatePct);
    }

    private void dispatchAcasCoordinatedVertical(
            UavSimState a, UavSimState b, int simTimeSec,
            PriorityQueue<QueuedCommand> commandQueue, IntSupplier latencySampler) {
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
        commandQueue.add(new QueuedCommand(
                simTimeSec + latencySampler.getAsInt(), climber.flight.id(), "SET_ALTITUDE",
                Map.of("targetAltitude", climberTarget), true));
        commandQueue.add(new QueuedCommand(
                simTimeSec + latencySampler.getAsInt(), descender.flight.id(), "SET_ALTITUDE",
                Map.of("targetAltitude", descenderTarget), true));
    }

    private static double[] computeCpa(TelemetryClientVm a, TelemetryClientVm b) {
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
        double vzRel = (b.verticalSpeed() != null ? b.verticalSpeed() : 0.0)
                - (a.verticalSpeed() != null ? a.verticalSpeed() : 0.0);

        double dvSq = vx * vx + vy * vy;
        double tcpa = Math.max(0.0, dvSq > 0.01 ? -((rx * vx + ry * vy) / dvSq) : 0.0);
        double dcpa = Math.hypot(rx + vx * tcpa, ry + vy * tcpa);
        double projVert = Math.abs((b.altitude() - a.altitude()) + vzRel * tcpa);
        return new double[] { tcpa, dcpa, projVert };
    }
}
