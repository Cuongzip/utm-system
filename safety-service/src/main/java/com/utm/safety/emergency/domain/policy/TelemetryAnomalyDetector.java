package com.utm.safety.emergency.domain.policy;

import com.utm.safety.emergency.domain.model.EmergencyDomainModels.AdsbAircraftPoint;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.BatteryDischargeEvaluationResult;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.BatterySlopeResult;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.BatteryWindowSnapshot;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.MutableBatteryRing;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.SensorEvaluationResult;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.SensorPersistenceSnapshot;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.TelemetryAnomalyCandidate;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.TelemetrySample;
import com.utm.safety.emergency.domain.model.EmergencySeverity;
import com.utm.safety.emergency.domain.model.EmergencyType;
import com.utm.starter.math.GeoMath;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class TelemetryAnomalyDetector {

    public static final long WINDOW_SECONDS = 60L;
    public static final long ALERT_COOLDOWN_SECONDS = 120L;

    private static final long RAPID_ONSET_WINDOW_SECONDS = 15L;
    private static final long MIN_OBSERVATION_SECONDS = 15L;
    private static final double RAPID_DISCHARGE_WARNING_PCT_PER_MIN = 2.0;
    private static final double RAPID_DISCHARGE_CRITICAL_PCT_PER_MIN = 5.0;
    private static final double MIN_DROP_DELTA_PCT = 2.5;
    private static final double AIRCRAFT_WARNING_DISTANCE_M = 1000.0;
    private static final double AIRCRAFT_CRITICAL_DISTANCE_M = 500.0;
    private static final double AIRCRAFT_VERTICAL_BUFFER_M = 150.0;
    private static final double ADSB_GRID_CELL_DEG = 0.01;
    private static final double MOTOR_FAILURE_DESCENT_MPS = -5.0;
    private static final int WARNING_PERSISTENCE_M = 2;
    private static final int WARNING_PERSISTENCE_N = 3;
    private static final double SIGNAL_WEAK_CLEAR_PCT = 55.0;
    private static final double GPS_DEGRADED_CLEAR_HDOP = 1.8;
    private static final int GPS_DEGRADED_CLEAR_SATS = 7;

    private static final Set<String> IGNORED_FLIGHT_MODES = Set.of("LANDED", "IDLE", "CHARGING", "STANDBY");
    private static final Set<String> ACTIVE_EMERGENCY_MANEUVER_MODES = Set.of(
            "DIVERT", "RTL", "AUTO_RTL", "LANDING", "AUTO_LAND");
    private static final Set<String> COMMANDED_DESCENT_MODES = Set.of(
            "LANDING", "RTL", "DIVERT", "ALTITUDE_CHANGE", "EMERGENCY_STOP",
            "LANDED", "AUTO_LAND", "AUTO_PRECLAND", "AUTO_RTL", "STANDBY");

    public String normalizeFlightMode(String rawMode) {
        return rawMode != null ? rawMode.trim().toUpperCase(Locale.ROOT) : "";
    }

    public boolean isIgnoredFlightMode(String normalizedMode) {
        return IGNORED_FLIGHT_MODES.contains(normalizedMode);
    }

    public boolean isActiveEmergencyManeuver(String normalizedMode) {
        return ACTIVE_EMERGENCY_MANEUVER_MODES.contains(normalizedMode);
    }

    public SensorEvaluationResult evaluateSensorThresholds(
            TelemetrySample sample,
            String normalizedMode,
            boolean activeEmergencyManeuver,
            SensorPersistenceSnapshot previousPersistence) {
        List<TelemetryAnomalyCandidate> anomalies = null;
        String droneId = sample.droneId();
        Double batt = sample.batteryPercentage();
        if (batt != null) {
            double pct = Math.round(batt * 10.0) / 10.0;
            if (batt <= 5.0) {
                anomalies = addAnomaly(anomalies, anomaly(droneId + ":BATTERY_EMERGENCY", EmergencyType.BATTERY_CRITICAL, EmergencySeverity.EMERGENCY,
                        String.format("Emergency battery exhaustion imminent: %.1f%% remaining", batt),
                        Map.of("batteryPercentage", batt), "EMERGENCY_BATTERY_EXHAUSTION", Map.of("pct", pct)));
            } else if (batt <= 10.0) {
                anomalies = addAnomaly(anomalies, anomaly(droneId + ":BATTERY_CRITICAL", EmergencyType.BATTERY_CRITICAL, EmergencySeverity.CRITICAL,
                        String.format("Critical low battery threshold breached: %.1f%% remaining", batt),
                        Map.of("batteryPercentage", batt), "EMERGENCY_BATTERY_CRITICAL", Map.of("pct", pct)));
            } else if (!activeEmergencyManeuver && batt <= 20.0) {
                anomalies = addAnomaly(anomalies, anomaly(droneId + ":BATTERY_LOW", EmergencyType.BATTERY_LOW, EmergencySeverity.WARNING,
                        String.format("Low battery warning: %.1f%% remaining", batt),
                        Map.of("batteryPercentage", batt), "EMERGENCY_BATTERY_LOW", Map.of("pct", pct)));
            }
        }

        SensorPersistenceSnapshot p = previousPersistence != null ? previousPersistence : SensorPersistenceSnapshot.empty();
        int sigMask = p.signalWeakMask();
        boolean sigLatched = p.signalWeakLatched();
        int gpsMask = p.gpsDegradedMask();
        boolean gpsLatched = p.gpsDegradedLatched();

        Double signal = sample.signalStrength();
        if (signal != null) {
            if (signal < 20.0) {
                sigMask = 0; sigLatched = false;
                anomalies = addAnomaly(anomalies, anomaly(droneId + ":SIGNAL_LOST", EmergencyType.SIGNAL_LOST, EmergencySeverity.CRITICAL,
                        String.format("C2 link critically degraded / lost: signal %.1f%%", signal),
                        buildSensorData(sample, "signalStrength", signal), "EMERGENCY_SIGNAL_LOST",
                        Map.of("signal", Math.round(signal * 10.0) / 10.0)));
            } else if (signal < 50.0) {
                sigMask = nextMask(sigMask, true);
                if (sigLatched || Integer.bitCount(sigMask) >= WARNING_PERSISTENCE_M) {
                    sigLatched = true;
                    anomalies = addAnomaly(anomalies, anomaly(droneId + ":SIGNAL_WEAK", EmergencyType.SIGNAL_WEAK, EmergencySeverity.WARNING,
                            String.format("Weak C2 signal quality detected: %.1f%%", signal),
                            buildSensorData(sample, "signalStrength", signal), "EMERGENCY_SIGNAL_WEAK",
                            Map.of("signal", Math.round(signal * 10.0) / 10.0)));
                }
            } else if (signal >= SIGNAL_WEAK_CLEAR_PCT) { sigMask = 0; sigLatched = false; }
            else { sigMask = nextMask(sigMask, false); }
        }

        Double hdop = sample.gpsHdop();
        Integer sats = sample.gpsSatellites();
        if (hdop != null || sats != null) {
            boolean lost = (hdop != null && hdop > 5.0) || (sats != null && sats < 4);
            boolean degraded = !lost && ((hdop != null && hdop > 2.0) || (sats != null && sats < 6));
            if (lost) {
                gpsMask = 0; gpsLatched = false;
                anomalies = addAnomaly(anomalies, anomaly(droneId + ":GPS_LOST", EmergencyType.GPS_LOST, EmergencySeverity.CRITICAL,
                        String.format("GPS fix lost (HDOP=%s, satellites=%s)", hdop, sats),
                        buildSensorData(sample, "gpsHdop", hdop), "EMERGENCY_GPS_LOST",
                        Map.of("hdop", String.valueOf(hdop), "satellites", String.valueOf(sats))));
            } else if (degraded) {
                gpsMask = nextMask(gpsMask, true);
                if (gpsLatched || Integer.bitCount(gpsMask) >= WARNING_PERSISTENCE_M) {
                    gpsLatched = true;
                    anomalies = addAnomaly(anomalies, anomaly(droneId + ":GPS_DEGRADED", EmergencyType.GPS_DEGRADED, EmergencySeverity.WARNING,
                            String.format("GPS precision degraded (HDOP=%s, satellites=%s)", hdop, sats),
                            buildSensorData(sample, "gpsHdop", hdop), "EMERGENCY_GPS_DEGRADED",
                            Map.of("hdop", String.valueOf(hdop), "satellites", String.valueOf(sats))));
                }
            } else if ((hdop == null || hdop <= GPS_DEGRADED_CLEAR_HDOP) && (sats == null || sats >= GPS_DEGRADED_CLEAR_SATS)) {
                gpsMask = 0; gpsLatched = false;
            } else {
                gpsMask = nextMask(gpsMask, false);
            }
        }

        Double vertSpeed = sample.verticalSpeed();
        Double alt = sample.altitudeAgl();
        if (!COMMANDED_DESCENT_MODES.contains(normalizedMode)
                && vertSpeed != null && vertSpeed <= MOTOR_FAILURE_DESCENT_MPS
                && (alt == null || alt > 5.0)) {
            Map<String, Object> motorData = buildSensorData(sample, "verticalSpeed", vertSpeed);
            if (alt != null) motorData.put("altitude", alt);
            anomalies = addAnomaly(anomalies, new TelemetryAnomalyCandidate(
                    droneId + ":MOTOR_FAILURE", EmergencyType.MOTOR_FAILURE, EmergencySeverity.CRITICAL,
                    String.format("Rapid uncontrolled descent detected (%.1f m/s): suspected motor failure", vertSpeed),
                    motorData, "EMERGENCY_MOTOR_FAILURE_DESCENT",
                    Map.of("vertSpeed", Math.round(vertSpeed * 10.0) / 10.0)));
        }

        long epochSec = sample.sampleTime().getEpochSecond();
        SensorPersistenceSnapshot updated = (previousPersistence != null && p.lastSeenEpochSec() == epochSec
                && sigMask == p.signalWeakMask() && sigLatched == p.signalWeakLatched()
                && gpsMask == p.gpsDegradedMask() && gpsLatched == p.gpsDegradedLatched())
                ? previousPersistence
                : new SensorPersistenceSnapshot(epochSec, sigMask, sigLatched, gpsMask, gpsLatched);
        return new SensorEvaluationResult(updated, anomalies != null ? anomalies : List.of());
    }

    public BatteryDischargeEvaluationResult evaluateBatteryDischarge(
            TelemetrySample sample,
            boolean activeEmergencyManeuver,
            BatteryWindowSnapshot previousWindow) {
        BatteryWindowSnapshot base = previousWindow != null ? previousWindow : BatteryWindowSnapshot.empty();
        if (sample.batteryPercentage() == null) {
            return new BatteryDischargeEvaluationResult(base, null);
        }
        BatteryWindowSnapshot updated = recordBatterySample(
                base, sample.sampleTime().getEpochSecond(), sample.batteryPercentage());
        return new BatteryDischargeEvaluationResult(updated, evaluateBatteryArrays(
                sample.droneId(), activeEmergencyManeuver, updated.epochSec(), updated.soc(), updated.latestEpochSec()));
    }

    public TelemetryAnomalyCandidate evaluateBatteryDischargeInPlace(
            TelemetrySample sample,
            boolean activeEmergencyManeuver,
            MutableBatteryRing ring) {
        if (sample.batteryPercentage() == null || ring == null) {
            return null;
        }
        ring.recordSample(sample.sampleTime().getEpochSecond(), sample.batteryPercentage(), WINDOW_SECONDS);
        return evaluateBatteryArrays(
                sample.droneId(), activeEmergencyManeuver, ring.epochSec(), ring.soc(), ring.latestEpochSec());
    }

    private static TelemetryAnomalyCandidate evaluateBatteryArrays(
            String droneId, boolean activeEmergencyManeuver, long[] epochs, double[] soc, long latestEpochSec) {
        BatterySlopeResult rapid = computeActionableOlsSlope(epochs, soc, latestEpochSec, RAPID_ONSET_WINDOW_SECONDS);
        BatterySlopeResult sustained = computeActionableOlsSlope(epochs, soc, latestEpochSec, WINDOW_SECONDS);
        BatterySlopeResult chosen = rapid;
        if (sustained != null && (chosen == null || sustained.ratePctPerMin() > chosen.ratePctPerMin())) {
            chosen = sustained;
        }
        if (chosen == null) return null;
        boolean critical = chosen.ratePctPerMin() >= RAPID_DISCHARGE_CRITICAL_PCT_PER_MIN;
        if (!critical && activeEmergencyManeuver) return null;
        EmergencySeverity sev = critical ? EmergencySeverity.CRITICAL : EmergencySeverity.WARNING;
        double rRate = Math.round(chosen.ratePctPerMin() * 10.0) / 10.0;
        double rDrop = Math.round(chosen.dropPct() * 10.0) / 10.0;
        double rCur = Math.round(chosen.latestBatteryPct() * 10.0) / 10.0;
        String msg = String.format("%s battery discharge detected: %.1f%%/min (dropped %.1f%% in %ds, current %.1f%%)",
                critical ? "Rapid" : "Elevated", chosen.ratePctPerMin(), chosen.dropPct(),
                chosen.elapsedSec(), chosen.latestBatteryPct());
        return new TelemetryAnomalyCandidate(
                droneId + (critical ? ":BATTERY_RAPID_DISCHARGE_CRIT" : ":BATTERY_RAPID_DISCHARGE_WARN"),
                EmergencyType.BATTERY_RAPID_DISCHARGE, sev, msg,
                Map.of("dischargeRatePercentPerMin", rRate, "batteryPercentage", chosen.latestBatteryPct(),
                        "dropPercent", rDrop, "windowSeconds", chosen.elapsedSec()),
                critical ? "EMERGENCY_BATTERY_RAPID_DISCHARGE" : "EMERGENCY_BATTERY_ELEVATED_DISCHARGE",
                Map.of("rate", rRate, "drop", rDrop, "sec", chosen.elapsedSec(), "current", rCur));
    }

    public Map<Long, List<AdsbAircraftPoint>> buildAdsbSpatialGrid(List<AdsbAircraftPoint> aircraft) {
        Map<Long, List<AdsbAircraftPoint>> grid = new HashMap<>();
        if (aircraft == null) {
            return grid;
        }
        for (AdsbAircraftPoint ac : aircraft) {
            if (ac == null || Boolean.TRUE.equals(ac.onGround())) {
                continue;
            }
            long cellKey = packAdsbCell(toAdsbCell(ac.latitude()), toAdsbCell(ac.longitude()));
            grid.computeIfAbsent(cellKey, k -> new ArrayList<>(4)).add(ac);
        }
        return grid;
    }

    public TelemetryAnomalyCandidate evaluateAdsbProximity(
            TelemetrySample sample,
            Map<Long, List<AdsbAircraftPoint>> spatialGrid) {
        if (sample.latitude() == null || sample.longitude() == null
                || spatialGrid == null || spatialGrid.isEmpty()) {
            return null;
        }
        double droneLat = sample.latitude();
        double droneLon = sample.longitude();
        double droneAlt = sample.altitudeMsl() != null
                ? sample.altitudeMsl()
                : (sample.altitudeAgl() != null ? sample.altitudeAgl() : 0.0);

        long centerLatCell = toAdsbCell(droneLat);
        long centerLonCell = toAdsbCell(droneLon);
        AdsbAircraftPoint closestThreat = null;
        double closestDistM = AIRCRAFT_WARNING_DISTANCE_M;

        for (long dLat = -1; dLat <= 1; dLat++) {
            for (long dLon = -1; dLon <= 1; dLon++) {
                List<AdsbAircraftPoint> bucket = spatialGrid.get(packAdsbCell(centerLatCell + dLat, centerLonCell + dLon));
                if (bucket == null || bucket.isEmpty()) {
                    continue;
                }
                for (AdsbAircraftPoint ac : bucket) {
                    if (ac.effectiveAltitudeM() != null
                            && Math.abs(ac.effectiveAltitudeM() - droneAlt) > AIRCRAFT_VERTICAL_BUFFER_M) {
                        continue;
                    }
                    double distM = GeoMath.haversineMeters(droneLat, droneLon, ac.latitude(), ac.longitude());
                    if (distM < closestDistM) {
                        closestDistM = distM;
                        closestThreat = ac;
                    }
                }
            }
        }
        if (closestThreat == null) {
            return null;
        }
        boolean imminent = closestDistM < AIRCRAFT_CRITICAL_DISTANCE_M;
        String callsign = closestThreat.callsign() != null && !closestThreat.callsign().isBlank()
                ? closestThreat.callsign().trim()
                : closestThreat.hex();
        EmergencySeverity severity = imminent ? EmergencySeverity.EMERGENCY : EmergencySeverity.CRITICAL;
        String message = imminent
                ? String.format("AIRCRAFT PROXIMITY ALERT: %s at %.0fm", callsign, closestDistM)
                : String.format("Manned aircraft %s detected within %.0fm", callsign, closestDistM);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("distanceM", Math.round(closestDistM * 10.0) / 10.0);
        data.put("threatType", "aircraft");
        data.put("aircraftCallsign", callsign != null ? callsign : "");
        if (closestThreat.hex() != null) {
            data.put("aircraftHex", closestThreat.hex());
        }
        if (sample.batteryPercentage() != null) {
            data.put("batteryPercentage", sample.batteryPercentage());
        }
        return new TelemetryAnomalyCandidate(
                sample.droneId() + (imminent ? ":COLLISION_AIRCRAFT_EMG" : ":COLLISION_AIRCRAFT_CRIT"),
                EmergencyType.COLLISION_AIRCRAFT, severity, message, data,
                imminent ? "EMERGENCY_AIRCRAFT_PROXIMITY_CRITICAL" : "EMERGENCY_AIRCRAFT_PROXIMITY_WARNING",
                Map.of("callsign", callsign != null ? callsign : "", "distanceM", Math.round(closestDistM)));
    }

    private static TelemetryAnomalyCandidate anomaly(
            String key, EmergencyType type, EmergencySeverity severity, String msg,
            Map<String, Object> data, String msgKey, Map<String, Object> params) {
        return new TelemetryAnomalyCandidate(key, type, severity, msg, data, msgKey, params);
    }

    private static int nextMask(int prevMask, boolean breach) {
        return ((prevMask << 1) | (breach ? 1 : 0)) & ((1 << WARNING_PERSISTENCE_N) - 1);
    }

    private static BatteryWindowSnapshot recordBatterySample(BatteryWindowSnapshot base, long sec, double batteryPct) {
        if (base.latestEpochSec() != Long.MIN_VALUE && sec < base.latestEpochSec() - WINDOW_SECONDS) {
            return base;
        }
        long[] epochs = Arrays.copyOf(base.epochSec(), BatteryWindowSnapshot.RING_SLOTS);
        double[] soc = Arrays.copyOf(base.soc(), BatteryWindowSnapshot.RING_SLOTS);
        long latest = base.latestEpochSec();
        int slot = Math.floorMod(sec, BatteryWindowSnapshot.RING_SLOTS);
        if (sec >= latest) {
            latest = sec;
            epochs[slot] = sec;
            soc[slot] = batteryPct;
        } else if (epochs[slot] <= sec) {
            epochs[slot] = sec;
            soc[slot] = batteryPct;
        }
        return new BatteryWindowSnapshot(epochs, soc, latest);
    }

    private static List<TelemetryAnomalyCandidate> addAnomaly(
            List<TelemetryAnomalyCandidate> list, TelemetryAnomalyCandidate item) {
        if (list == null) list = new ArrayList<>(2);
        list.add(item);
        return list;
    }

    private static BatterySlopeResult computeActionableOlsSlope(
            long[] epochs, double[] soc, long latestEpochSec, long windowSeconds) {
        if (latestEpochSec == Long.MIN_VALUE) return null;
        long cutoff = latestEpochSec - windowSeconds;
        int count = 0;
        double sumX = 0.0, sumY = 0.0, oldestSoc = 0.0, newestSoc = 0.0;
        long minSec = Long.MAX_VALUE, maxSec = Long.MIN_VALUE;
        for (int i = 0; i < BatteryWindowSnapshot.RING_SLOTS; i++) {
            long t = epochs[i];
            if (t < cutoff || t > latestEpochSec) continue;
            double y = soc[i];
            count++;
            sumX += (t - latestEpochSec);
            sumY += y;
            if (t < minSec) { minSec = t; oldestSoc = y; }
            if (t > maxSec) { maxSec = t; newestSoc = y; }
        }
        long elapsed = maxSec - minSec;
        double drop = oldestSoc - newestSoc;
        if (count < 2 || elapsed < MIN_OBSERVATION_SECONDS || drop < MIN_DROP_DELTA_PCT) return null;
        double meanX = sumX / count, meanY = sumY / count, covXY = 0.0, varX = 0.0;
        for (int i = 0; i < BatteryWindowSnapshot.RING_SLOTS; i++) {
            long t = epochs[i];
            if (t < cutoff || t > latestEpochSec) continue;
            double dx = (t - latestEpochSec) - meanX;
            covXY += dx * (soc[i] - meanY);
            varX += dx * dx;
        }
        if (varX <= 0.0) return null;
        double rate = -(covXY / varX) * 60.0;
        return rate >= RAPID_DISCHARGE_WARNING_PCT_PER_MIN ? new BatterySlopeResult(rate, drop, elapsed, newestSoc) : null;
    }

    private static Map<String, Object> buildSensorData(TelemetrySample sample, String metricKey, Object metricVal) {
        Map<String, Object> map = new LinkedHashMap<>();
        if (metricVal != null) {
            map.put(metricKey, metricVal);
        }
        if (sample.batteryPercentage() != null) {
            map.put("batteryPercentage", sample.batteryPercentage());
        }
        if (sample.gpsSatellites() != null) {
            map.put("gpsSatellites", sample.gpsSatellites());
        }
        return map;
    }

    private static long toAdsbCell(double deg) { return (long) Math.floor(deg / ADSB_GRID_CELL_DEG); }
    private static long packAdsbCell(long latCell, long lonCell) { return (latCell << 32) ^ (lonCell & 0xFFFFFFFFL); }
}
