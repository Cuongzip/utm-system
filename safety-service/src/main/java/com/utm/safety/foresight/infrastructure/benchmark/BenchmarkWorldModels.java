package com.utm.safety.foresight.infrastructure.benchmark;

import com.utm.safety.foresight.infrastructure.benchmark.BenchmarkScenarioGenerator.FlightSeedSpec;
import com.utm.safety.foresight.api.viewmodel.client.AdsbAircraftClientVm;
import com.utm.safety.foresight.api.viewmodel.client.AirspaceZoneClientVm;
import com.utm.safety.foresight.api.viewmodel.client.FlightClientVm;
import com.utm.safety.foresight.api.viewmodel.client.TelemetryClientVm;
import com.utm.starter.math.GeoMath;

import java.util.List;
import java.util.Map;
import java.util.Random;

final class BenchmarkWorldModels {

    static final double CRUISE_POWER_W = 200.0;
    static final double HOVER_POWER_W = 250.0;
    static final double CLIMB_EXCESS_W = 185.0;
    static final double CLIMB_RATE_MPS = 4.5;
    static final double DESCENT_RATE_MPS = 3.5;
    static final double DEFAULT_WIND_TOLERANCE_MS = 12.0;
    static final double K_WIND = 0.40;
    static final double BATTERY_CAPACITY_WH = 500.0;

    static final double HORIZ_LOS_M = 150.0;
    static final double VERT_LOS_M = 30.0;
    static final double HORIZ_NMAC_M = 50.0;
    static final double VERT_NMAC_M = 15.0;
    static final double ACAS_RA_TCPA_SEC = 18.0;
    static final double ACAS_RA_MAX_DIST_M = 500.0;
    static final double ADSB_MIN_HORIZ_M = 500.0;
    static final double ADSB_MIN_VERT_M = 150.0;

    private BenchmarkWorldModels() {
    }

    record QueuedCommand(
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

    static final class UavSimState {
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
            this.nominalEnergyWh = (CRUISE_POWER_W * windFactor) * (this.nominalDistanceM / this.cruiseSpeedMps) / 3600.0;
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

    static final class AdsbSimState {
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

    static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        return GeoMath.haversineMeters(lat1, lon1, lat2, lon2);
    }

    static double bearingDeg(double lat1, double lon1, double lat2, double lon2) {
        double y = Math.sin(Math.toRadians(lon2 - lon1)) * Math.cos(Math.toRadians(lat2));
        double x = Math.cos(Math.toRadians(lat1)) * Math.sin(Math.toRadians(lat2))
                - Math.sin(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                        * Math.cos(Math.toRadians(lon2 - lon1));
        return (Math.toDegrees(Math.atan2(y, x)) + 360.0) % 360.0;
    }

    static boolean isAnyZoneViolated(double lat, double lon, double alt, List<AirspaceZoneClientVm> zones) {
        for (AirspaceZoneClientVm z : zones) {
            double floor = z.altitudeFloor() != null ? z.altitudeFloor() : 0.0;
            double ceiling = z.altitudeCeiling() != null ? z.altitudeCeiling() : Double.MAX_VALUE;
            if (alt >= floor && alt <= ceiling && isPointInZone(lat, lon, z)) {
                return true;
            }
        }
        return false;
    }

    static boolean isPointInZone(double lat, double lon, AirspaceZoneClientVm zone) {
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
            double xi = ring.get(i).get(0), yi = ring.get(i).get(1);
            double xj = ring.get(j).get(0), yj = ring.get(j).get(1);
            boolean intersect = ((yi > lat) != (yj > lat))
                    && (lon < (xj - xi) * (lat - yi) / ((yj - yi) + 1e-12) + xi);
            if (intersect) inside = !inside;
        }
        return inside;
    }

    static String canonicalPair(String a, String b) {
        return a.compareTo(b) <= 0 ? a + "::" + b : b + "::" + a;
    }

    static double mean(List<Double> list) {
        if (list == null || list.isEmpty()) return 0.0;
        double s = 0.0;
        for (double v : list) s += v;
        return s / list.size();
    }
}
