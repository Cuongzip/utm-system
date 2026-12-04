package com.utm.intelligence.benchmark;

import com.utm.intelligence.viewmodel.client.AdsbAircraftClientVm;
import com.utm.intelligence.viewmodel.client.AirspaceZoneClientVm;
import com.utm.intelligence.viewmodel.client.FlightClientVm;
import com.utm.intelligence.viewmodel.client.GeoJsonPolygonClientVm;
import com.utm.intelligence.viewmodel.client.GeoJsonRouteVm;
import com.utm.intelligence.viewmodel.client.MetarReportClientVm;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public final class BenchmarkScenarioGenerator {

    private static final double MIN_LAT = 10.725;
    private static final double MAX_LAT = 10.855;
    private static final double MIN_LON = 106.625;
    private static final double MAX_LON = 106.785;
    private static final double METERS_PER_DEG_LAT = 111_320.0;
    private static final double COS_HCMC_LAT = Math.cos(Math.toRadians(10.79));
    private static final double METERS_PER_DEG_LON = 111_320.0 * COS_HCMC_LAT;
    private static final double DEFAULT_SPEED_MPS = 15.0;

    public record FlightSeedSpec(
            FlightClientVm flight,
            double startLat,
            double startLon,
            double startAltM,
            double cruiseSpeedMps,
            double initialBatteryPct
    ) {
    }

    public record DynamicNfzSpec(
            AirspaceZoneClientVm zone,
            int activateAtSec
    ) {
    }

    public record GeneratedScenario(
            List<FlightSeedSpec> flights,
            List<AdsbAircraftClientVm> adsbAircraft,
            List<DynamicNfzSpec> nfzZones,
            List<MetarReportClientVm> metarReports
    ) {
    }

    private BenchmarkScenarioGenerator() {
    }

    public static GeneratedScenario generate(BenchmarkConfig.ScenarioParams params) {
        Random rng = new Random(params.seed() * 6364136223846793005L + params.uavCount() * 1442695040888963407L);
        List<FlightSeedSpec> flights = new ArrayList<>(params.uavCount());
        List<DynamicNfzSpec> nfzZones = params.enableDynamicNfz() ? createNfzZones(rng) : List.of();

        int junctionCount = params.uavCount() <= 12 ? 2 : (params.uavCount() <= 30 ? 3 : 4);
        int legsPerJunction = params.uavCount() <= 12 ? 3 : 4;

        double[][] junctionCenters = {
                {10.775, 106.685},
                {10.805, 106.725},
                {10.765, 106.730},
                {10.815, 106.675}
        };

        int flightIdx = 0;
        for (int j = 0; j < junctionCount && flightIdx < params.uavCount(); j++) {
            double jLat = junctionCenters[j][0] + (rng.nextDouble() - 0.5) * 0.008;
            double jLon = junctionCenters[j][1] + (rng.nextDouble() - 0.5) * 0.008;
            double baseAlt = 88.0 + (j % 3) * 6.0;
            double commonT = 65.0 + j * 8.0 + rng.nextDouble() * 12.0;

            for (int leg = 0; leg < legsPerJunction && flightIdx < params.uavCount(); leg++) {
                flightIdx++;
                double angleDeg = (360.0 / legsPerJunction) * leg + (rng.nextDouble() - 0.5) * 28.0;
                double rad = Math.toRadians(angleDeg);
                double speed = DEFAULT_SPEED_MPS;

                double approachDist = speed * (commonT + (rng.nextDouble() - 0.5) * 5.0);
                double startLat = jLat - (Math.cos(rad) * approachDist) / METERS_PER_DEG_LAT;
                double startLon = jLon - (Math.sin(rad) * approachDist) / METERS_PER_DEG_LON;

                double departDist = 1400.0 + rng.nextDouble() * 500.0;
                double endLat = jLat + (Math.cos(rad) * departDist) / METERS_PER_DEG_LAT;
                double endLon = jLon + (Math.sin(rad) * departDist) / METERS_PER_DEG_LON;

                double alt = baseAlt + (rng.nextDouble() - 0.5) * 8.0;
                String fType = pickFlightType(rng);
                double soc = pickInitialSoc(rng);
                String id = String.format("flt-j%d-%03d", j, flightIdx);
                String num = String.format("FL-J%d-%03d", j, flightIdx);
                String droneId = String.format("drn-%03d", flightIdx);

                FlightClientVm vm = new FlightClientVm(
                        id, num, droneId, "hub-dep-" + (leg % 4), "hub-arr-" + ((leg + 2) % 4),
                        "active", alt, 140.0,
                        new GeoJsonRouteVm("LineString", List.of(
                                List.of(round6(startLon), round6(startLat), alt),
                                List.of(round6(endLon), round6(endLat), alt))),
                        fType);
                flights.add(new FlightSeedSpec(vm, startLat, startLon, alt, speed, soc));
            }
        }

        // For harsh component-ablation runs, stage a 4-UAV vertically-congested corridor adjacent to primary NFZ
        if (!nfzZones.isEmpty() && flightIdx + 4 <= params.uavCount()) {
            DynamicNfzSpec primaryNfz = nfzZones.getFirst();
            List<List<Double>> ring = primaryNfz.zone().geometry().coordinates().getFirst();
            double cLat = (ring.get(0).get(1) + ring.get(2).get(1)) / 2.0;
            double cLon = (ring.get(0).get(0) + ring.get(2).get(0)) / 2.0;
            double corridorLat = cLat - 300.0 / METERS_PER_DEG_LAT;
            double westLon = cLon - 1425.0 / METERS_PER_DEG_LON;
            double eastLon = cLon + 1425.0 / METERS_PER_DEG_LON;
            double farWestLon = cLon - 1600.0 / METERS_PER_DEG_LON;
            double farEastLon = cLon + 1600.0 / METERS_PER_DEG_LON;

            double[][] corridorSpecs = {
                    {corridorLat, westLon, corridorLat, farEastLon, 92.0},
                    {corridorLat, eastLon, corridorLat, farWestLon, 92.0},
                    {corridorLat, westLon, corridorLat, farEastLon, 132.0},
                    {corridorLat, westLon, corridorLat, farEastLon, 52.0}
            };
            for (int p = 0; p < corridorSpecs.length && flightIdx < params.uavCount(); p++) {
                flightIdx++;
                double startLat = corridorSpecs[p][0];
                double startLon = corridorSpecs[p][1];
                double endLat = corridorSpecs[p][2];
                double endLon = corridorSpecs[p][3];
                double alt = corridorSpecs[p][4];
                String id = String.format("flt-nfz-%03d", flightIdx);
                FlightClientVm vm = new FlightClientVm(
                        id, String.format("FL-NFZ-%03d", flightIdx), String.format("drn-%03d", flightIdx),
                        "hub-nfz-a", "hub-nfz-b", "active", alt, 140.0,
                        new GeoJsonRouteVm("LineString", List.of(
                                List.of(round6(startLon), round6(startLat), alt),
                                List.of(round6(endLon), round6(endLat), alt))),
                        "delivery");
                flights.add(new FlightSeedSpec(vm, startLat, startLon, alt, DEFAULT_SPEED_MPS, 85.0));
            }
        }

        double[] altLayers = {78.0, 88.0, 96.0, 106.0, 115.0};
        while (flightIdx < params.uavCount()) {
            flightIdx++;
            double startLat = MIN_LAT + rng.nextDouble() * (MAX_LAT - MIN_LAT);
            double startLon = MIN_LON + rng.nextDouble() * (MAX_LON - MIN_LON);
            if (isInsideAnyNfz(startLat, startLon, nfzZones)) {
                startLat = MIN_LAT + 0.004 + rng.nextDouble() * 0.015;
                startLon = MIN_LON + 0.004 + rng.nextDouble() * 0.015;
            }
            double headingRad = rng.nextDouble() * Math.PI * 2.0;
            double legDist = 2000.0 + rng.nextDouble() * 900.0;
            double endLat = clamp(startLat + (Math.cos(headingRad) * legDist) / METERS_PER_DEG_LAT, 10.70, 10.89);
            double endLon = clamp(startLon + (Math.sin(headingRad) * legDist) / METERS_PER_DEG_LON, 106.59, 106.82);

            double alt = altLayers[rng.nextInt(altLayers.length)] + (rng.nextDouble() - 0.5) * 4.0;
            double speed = 13.5 + rng.nextDouble() * 3.0;
            String fType = pickFlightType(rng);
            double soc = pickInitialSoc(rng);

            String id = String.format("flt-bg-%03d", flightIdx);
            FlightClientVm vm = new FlightClientVm(
                    id, String.format("FL-BG-%03d", flightIdx), String.format("drn-%03d", flightIdx),
                    "hub-a", "hub-b", "active", alt, 140.0,
                    new GeoJsonRouteVm("LineString", List.of(
                            List.of(round6(startLon), round6(startLat), alt),
                            List.of(round6(endLon), round6(endLat), alt))),
                    fType);
            flights.add(new FlightSeedSpec(vm, startLat, startLon, alt, speed, soc));
        }

        List<AdsbAircraftClientVm> adsbList = new ArrayList<>();
        for (int a = 0; a < params.adsbCount(); a++) {
            double trackDeg = a % 2 == 0 ? 68.0 : 245.0;
            double speedMs = 62.0 + rng.nextDouble() * 12.0;
            double speedKt = speedMs / 0.514444;
            double altM = 95.0 + (a % 2) * 18.0;
            double altFt = altM / 0.3048;
            double centerLat = (a % 2 == 0) ? 10.785 : 10.805;
            double centerLon = 106.705;
            double backDist = speedMs * (75.0 + a * 35.0);
            double rad = Math.toRadians(trackDeg);
            double acLat = centerLat - (Math.cos(rad) * backDist) / METERS_PER_DEG_LAT;
            double acLon = centerLon - (Math.sin(rad) * backDist) / METERS_PER_DEG_LON;
            adsbList.add(new AdsbAircraftClientVm(
                    String.format("888%03d", a + 1),
                    String.format("HVN%03d", 210 + a),
                    round6(acLat),
                    round6(acLon),
                    altFt,
                    speedKt,
                    trackDeg,
                    0.0,
                    false));
        }

        List<MetarReportClientVm> metars = List.of(
                new MetarReportClientVm("VVTS", 10.818, 106.652, params.windSpeedMs(), params.windGustMs()));

        return new GeneratedScenario(List.copyOf(flights), List.copyOf(adsbList), List.copyOf(nfzZones), metars);
    }

    private static List<DynamicNfzSpec> createNfzZones(Random rng) {
        double[][] centers = {
                {10.790 + (rng.nextDouble() - 0.5) * 0.004, 106.705 + (rng.nextDouble() - 0.5) * 0.004},
                {10.752 + (rng.nextDouble() - 0.5) * 0.004, 106.665 + (rng.nextDouble() - 0.5) * 0.004}
        };
        List<DynamicNfzSpec> list = new ArrayList<>();
        for (int i = 0; i < centers.length; i++) {
            double lat = centers[i][0];
            double lon = centers[i][1];
            double dLat = 200.0 / METERS_PER_DEG_LAT;
            double dLon = 200.0 / METERS_PER_DEG_LON;
            List<List<Double>> ring = List.of(
                    List.of(round6(lon - dLon), round6(lat - dLat)),
                    List.of(round6(lon + dLon), round6(lat - dLat)),
                    List.of(round6(lon + dLon), round6(lat + dLat)),
                    List.of(round6(lon - dLon), round6(lat + dLat)),
                    List.of(round6(lon - dLon), round6(lat - dLat)));
            AirspaceZoneClientVm zone = new AirspaceZoneClientVm(
                    "nfz-sim-" + (i + 1),
                    "NFZ-SIM-" + (i + 1),
                    "Simulated Pop-Up NFZ " + (i + 1),
                    "no_fly_zone",
                    0.0,
                    150.0,
                    "ACTIVE",
                    new GeoJsonPolygonClientVm("Polygon", List.of(ring)));
            list.add(new DynamicNfzSpec(zone, i == 0 ? 5 : 20));
        }
        return list;
    }

    private static boolean isInsideAnyNfz(double lat, double lon, List<DynamicNfzSpec> zones) {
        for (DynamicNfzSpec spec : zones) {
            List<List<Double>> ring = spec.zone().geometry().coordinates().getFirst();
            double minLon = Math.min(ring.get(0).get(0), ring.get(2).get(0)) - 0.0025;
            double maxLon = Math.max(ring.get(0).get(0), ring.get(2).get(0)) + 0.0025;
            double minLat = Math.min(ring.get(0).get(1), ring.get(2).get(1)) - 0.0025;
            double maxLat = Math.max(ring.get(0).get(1), ring.get(2).get(1)) + 0.0025;
            if (lat >= minLat && lat <= maxLat && lon >= minLon && lon <= maxLon) {
                return true;
            }
        }
        return false;
    }

    private static String pickFlightType(Random rng) {
        double p = rng.nextDouble();
        if (p < 0.60) {
            return "delivery";
        }
        if (p < 0.85) {
            return "surveillance";
        }
        return "inspection";
    }

    private static double pickInitialSoc(Random rng) {
        return rng.nextDouble() < 0.15
                ? 26.0 + rng.nextDouble() * 8.0
                : 78.0 + rng.nextDouble() * 18.0;
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static double round6(double v) {
        return Math.round(v * 1_000_000.0) / 1_000_000.0;
    }
}
