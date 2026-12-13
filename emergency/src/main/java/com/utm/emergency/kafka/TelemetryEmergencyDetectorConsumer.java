package com.utm.emergency.kafka;

import static com.utm.emergency.kafka.TelemetryKafkaListenerConfig.TELEMETRY_LISTENER_CONTAINER_FACTORY;

import com.utm.commonlibrary.exception.DuplicatedException;
import com.utm.commonlibrary.kafka.cdc.BaseCdcConsumer;
import com.utm.commonlibrary.kafka.cdc.RetrySupportDql;
import com.utm.contracts.common.DegradedData;
import com.utm.emergency.model.enumeration.EmergencySeverity;
import com.utm.emergency.model.enumeration.EmergencyType;
import com.utm.emergency.service.AdsbFeedReader;
import com.utm.emergency.service.EmergencyIncidentService;
import com.utm.emergency.viewmodel.client.AdsbAircraftBriefVm;
import com.utm.emergency.viewmodel.client.TelemetryStreamVm;
import com.utm.emergency.viewmodel.incident.EmergencyIncidentPostVm;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.MessageHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Headers;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.scheduling.annotation.Scheduled;

@Slf4j
@Service
public class TelemetryEmergencyDetectorConsumer extends BaseCdcConsumer<String, TelemetryStreamVm> {

    private static final double EARTH_RADIUS_M = 6_371_000.0;
    private static final long WINDOW_SECONDS = 60L;
    private static final long RAPID_ONSET_WINDOW_SECONDS = 15L;
    private static final long MIN_OBSERVATION_SECONDS = 15L;
    private static final double RAPID_DISCHARGE_WARNING_PCT_PER_MIN = 2.0;
    private static final double RAPID_DISCHARGE_CRITICAL_PCT_PER_MIN = 5.0;
    private static final double MIN_DROP_DELTA_PCT = 2.5;
    private static final double AIRCRAFT_WARNING_DISTANCE_M = 1000.0;
    private static final double AIRCRAFT_CRITICAL_DISTANCE_M = 500.0;
    private static final double AIRCRAFT_VERTICAL_BUFFER_M = 150.0;
    private static final double ADSB_GRID_CELL_DEG = 0.01;
    private static final long ALERT_COOLDOWN_SECONDS = 120L;
    private static final long ADSB_CACHE_TTL_MS = 5_000L;
    private static final double MOTOR_FAILURE_DESCENT_MPS = -5.0;
    private static final int WARNING_PERSISTENCE_M = 2;
    private static final int WARNING_PERSISTENCE_N = 3;
    private static final double SIGNAL_WEAK_CLEAR_PCT = 55.0;
    private static final double GPS_DEGRADED_CLEAR_HDOP = 1.8;
    private static final int GPS_DEGRADED_CLEAR_SATS = 7;

    private static final Set<String> IGNORED_FLIGHT_MODES = Set.of(
            "LANDED", "IDLE", "CHARGING", "STANDBY");
    private static final Set<String> ACTIVE_EMERGENCY_MANEUVER_MODES = Set.of(
            "DIVERT", "RTL", "AUTO_RTL", "LANDING", "AUTO_LAND");
    private static final Set<String> COMMANDED_DESCENT_MODES = Set.of(
            "LANDING", "RTL", "DIVERT", "ALTITUDE_CHANGE", "EMERGENCY_STOP",
            "LANDED", "AUTO_LAND", "AUTO_PRECLAND", "AUTO_RTL", "STANDBY");

    private final EmergencyIncidentService emergencyIncidentService;
    private final AdsbFeedReader adsbFeedReader;
    private static final Executor VIRTUAL_EXECUTOR = Executors.newVirtualThreadPerTaskExecutor();

    private final Map<String, BatteryWindow> batteryWindows = new ConcurrentHashMap<>();
    private final Map<String, Instant> lastAlertedAt = new ConcurrentHashMap<>();
    private final Map<String, SensorPersistenceState> sensorPersistence = new ConcurrentHashMap<>();
    private final AtomicReference<CachedAdsbAircraft> adsbCache = new AtomicReference<>();
    private final AtomicBoolean adsbRefreshing = new AtomicBoolean(false);
    private final AtomicReference<CompletableFuture<List<AdsbAircraftBriefVm>>> adsbColdLoad = new AtomicReference<>();

    public TelemetryEmergencyDetectorConsumer(EmergencyIncidentService emergencyIncidentService) {
        this(emergencyIncidentService, null);
    }

    @Autowired
    public TelemetryEmergencyDetectorConsumer(
            EmergencyIncidentService emergencyIncidentService,
            @Autowired(required = false) AdsbFeedReader adsbFeedReader) {
        this.emergencyIncidentService = emergencyIncidentService;
        this.adsbFeedReader = adsbFeedReader;
    }

    @KafkaListener(
            id = "emergency-telemetry-detector",
            groupId = "${spring.kafka.consumer.group-id:emergency-service}",
            topics = "${utm.kafka.topic.telemetry-ingest:utm.telemetry.ingest}",
            containerFactory = TELEMETRY_LISTENER_CONTAINER_FACTORY
    )
    @RetrySupportDql(listenerContainerFactory = TELEMETRY_LISTENER_CONTAINER_FACTORY)
    public void processMessage(
            @Header(value = KafkaHeaders.RECEIVED_KEY, required = false) String key,
            @Payload(required = false) TelemetryStreamVm telemetry,
            @Headers MessageHeaders headers
    ) {
        processMessage(key, telemetry, headers, this::onTelemetryReceived);
    }

    public void onTelemetryReceived(String key, TelemetryStreamVm telemetry) {
        if (telemetry == null || telemetry.droneId() == null || telemetry.droneId().isBlank()) {
            return;
        }
        String mode = telemetry.flightMode() != null
                ? telemetry.flightMode().trim().toUpperCase(Locale.ROOT)
                : "";
        if (IGNORED_FLIGHT_MODES.contains(mode)) {
            return;
        }

        Instant sampleTime = telemetry.timestamp() != null ? telemetry.timestamp().toInstant() : Instant.now();
        String droneId = telemetry.droneId().trim();
        boolean activeEmergencyManeuver = ACTIVE_EMERGENCY_MANEUVER_MODES.contains(mode);

        evaluateInstantSensorThresholds(droneId, sampleTime, telemetry, mode, activeEmergencyManeuver);
        evaluateAdsbAircraftProximity(droneId, sampleTime, telemetry);

        if (telemetry.batteryPercentage() == null) {
            return;
        }

        BatteryWindow window = batteryWindows.computeIfAbsent(droneId, k -> new BatteryWindow());
        PendingRapidDischarge pending = null;
        window.lock.lock();
        try {
            window.record(sampleTime.getEpochSecond(), telemetry.batteryPercentage());
            SlopeWindowResult rapid = window.computeOlsSlope(RAPID_ONSET_WINDOW_SECONDS);
            SlopeWindowResult sustained = window.computeOlsSlope(WINDOW_SECONDS);
            SlopeWindowResult chosen = selectSevereDischarge(rapid, sustained);
            if (chosen != null) {
                boolean critical = chosen.ratePctPerMin() >= RAPID_DISCHARGE_CRITICAL_PCT_PER_MIN;
                if (critical || !activeEmergencyManeuver) {
                    String ck = droneId + (critical ? ":BATTERY_RAPID_DISCHARGE_CRIT" : ":BATTERY_RAPID_DISCHARGE_WARN");
                    if (!isCooldownActive(ck, sampleTime)) {
                        pending = new PendingRapidDischarge(
                                ck, critical, chosen.ratePctPerMin(), chosen.dropPct(),
                                chosen.elapsedSec(), chosen.latestBatteryPct());
                    }
                }
            }
        } finally {
            window.lock.unlock();
        }
        if (pending != null) {
            EmergencySeverity sev = pending.critical() ? EmergencySeverity.CRITICAL : EmergencySeverity.WARNING;
            double rRate = Math.round(pending.ratePctPerMin() * 10.0) / 10.0;
            double rDrop = Math.round(pending.dropPct() * 10.0) / 10.0;
            double rCur = Math.round(pending.currentBatteryPct() * 10.0) / 10.0;
            String msg = String.format("%s battery discharge detected: %.1f%%/min (dropped %.1f%% in %ds, current %.1f%%)",
                    pending.critical() ? "Rapid" : "Elevated", pending.ratePctPerMin(), pending.dropPct(), pending.elapsedSec(), pending.currentBatteryPct());
            log.warn("Emergency detector triggering battery_rapid_discharge ({}) for drone {}: {}", sev, droneId, msg);
            if (reportIncidentSafely(droneId, telemetry, EmergencyType.BATTERY_RAPID_DISCHARGE, sev, msg,
                    Map.of("dischargeRatePercentPerMin", rRate, "batteryPercentage", pending.currentBatteryPct(), "dropPercent", rDrop, "windowSeconds", pending.elapsedSec()),
                    pending.critical() ? "EMERGENCY_BATTERY_RAPID_DISCHARGE" : "EMERGENCY_BATTERY_ELEVATED_DISCHARGE",
                    Map.of("rate", rRate, "drop", rDrop, "sec", pending.elapsedSec(), "current", rCur))) {
                stampCooldown(pending.cooldownKey(), sampleTime);
            }
        }
    }

    @Scheduled(fixedDelay = 60_000L)
    void evictStaleDetectorState() {
        Instant now = Instant.now();
        long staleBatteryEpoch = now.getEpochSecond() - (WINDOW_SECONDS * 2L);
        batteryWindows.entrySet().removeIf(entry -> {
            BatteryWindow bw = entry.getValue();
            if (!bw.lock.tryLock()) {
                return false;
            }
            try {
                return bw.latestEpochSec < staleBatteryEpoch;
            } finally {
                bw.lock.unlock();
            }
        });
        Instant cooldownCutoff = now.minusSeconds(ALERT_COOLDOWN_SECONDS);
        lastAlertedAt.entrySet().removeIf(entry -> entry.getValue().isBefore(cooldownCutoff));
        long staleSensorEpoch = now.getEpochSecond() - (ALERT_COOLDOWN_SECONDS * 2L);
        sensorPersistence.entrySet().removeIf(entry -> entry.getValue().lastSeenEpochSec < staleSensorEpoch);
    }

    private static SlopeWindowResult selectSevereDischarge(SlopeWindowResult rapid, SlopeWindowResult sustained) {
        SlopeWindowResult best = null;
        if (isActionableDischarge(rapid)) {
            best = rapid;
        }
        if (isActionableDischarge(sustained)) {
            if (best == null || sustained.ratePctPerMin() > best.ratePctPerMin()) {
                best = sustained;
            }
        }
        return best;
    }

    private static boolean isActionableDischarge(SlopeWindowResult r) {
        return r != null
                && r.elapsedSec() >= MIN_OBSERVATION_SECONDS
                && r.dropPct() >= MIN_DROP_DELTA_PCT
                && r.ratePctPerMin() >= RAPID_DISCHARGE_WARNING_PCT_PER_MIN;
    }

    private void evaluateInstantSensorThresholds(
            String droneId,
            Instant sampleTime,
            TelemetryStreamVm telemetry,
            String mode,
            boolean activeEmergencyManeuver) {
        Double batt = telemetry.batteryPercentage();
        if (batt != null) {
            if (batt <= 5.0) {
                String ck = droneId + ":BATTERY_EMERGENCY";
                if (!isCooldownActive(ck, sampleTime) && reportIncidentSafely(
                        droneId, telemetry, EmergencyType.BATTERY_CRITICAL, EmergencySeverity.EMERGENCY,
                        String.format("Emergency battery exhaustion imminent: %.1f%% remaining", batt),
                        Map.of("batteryPercentage", batt),
                        "EMERGENCY_BATTERY_EXHAUSTION",
                        Map.of("pct", Math.round(batt * 10.0) / 10.0))) {
                    stampCooldown(ck, sampleTime);
                }
            } else if (batt <= 10.0) {
                String ck = droneId + ":BATTERY_CRITICAL";
                if (!isCooldownActive(ck, sampleTime) && reportIncidentSafely(
                        droneId, telemetry, EmergencyType.BATTERY_CRITICAL, EmergencySeverity.CRITICAL,
                        String.format("Critical low battery threshold breached: %.1f%% remaining", batt),
                        Map.of("batteryPercentage", batt),
                        "EMERGENCY_BATTERY_CRITICAL",
                        Map.of("pct", Math.round(batt * 10.0) / 10.0))) {
                    stampCooldown(ck, sampleTime);
                }
            } else if (!activeEmergencyManeuver && batt <= 20.0) {
                String ck = droneId + ":BATTERY_LOW";
                if (!isCooldownActive(ck, sampleTime) && reportIncidentSafely(
                        droneId, telemetry, EmergencyType.BATTERY_LOW, EmergencySeverity.WARNING,
                        String.format("Low battery warning: %.1f%% remaining", batt),
                        Map.of("batteryPercentage", batt),
                        "EMERGENCY_BATTERY_LOW",
                        Map.of("pct", Math.round(batt * 10.0) / 10.0))) {
                    stampCooldown(ck, sampleTime);
                }
            }
        }

        SensorPersistenceState persistence = sensorPersistence.computeIfAbsent(droneId, k -> new SensorPersistenceState());
        persistence.lastSeenEpochSec = sampleTime.getEpochSecond();

        Double signal = telemetry.signalStrength();
        if (signal != null) {
            if (signal < 20.0) {
                persistence.resetSignalWeak();
                String ck = droneId + ":SIGNAL_LOST";
                if (!isCooldownActive(ck, sampleTime) && reportIncidentSafely(
                        droneId, telemetry, EmergencyType.SIGNAL_LOST, EmergencySeverity.CRITICAL,
                        String.format("C2 link critically degraded / lost: signal %.1f%%", signal),
                        buildSensorData(telemetry, "signalStrength", signal),
                        "EMERGENCY_SIGNAL_LOST",
                        Map.of("signal", Math.round(signal * 10.0) / 10.0))) {
                    stampCooldown(ck, sampleTime);
                }
            } else if (signal < 50.0) {
                if (persistence.recordSignalWeakSample(true, false)) {
                    String ck = droneId + ":SIGNAL_WEAK";
                    if (!isCooldownActive(ck, sampleTime) && reportIncidentSafely(
                            droneId, telemetry, EmergencyType.SIGNAL_WEAK, EmergencySeverity.WARNING,
                            String.format("Weak C2 signal quality detected: %.1f%%", signal),
                            buildSensorData(telemetry, "signalStrength", signal),
                            "EMERGENCY_SIGNAL_WEAK",
                            Map.of("signal", Math.round(signal * 10.0) / 10.0))) {
                        stampCooldown(ck, sampleTime);
                    }
                }
            } else {
                persistence.recordSignalWeakSample(false, signal >= SIGNAL_WEAK_CLEAR_PCT);
            }
        }

        Double hdop = telemetry.gpsHdop();
        Integer sats = telemetry.gpsSatellites();
        if (hdop != null || sats != null) {
            boolean lost = (hdop != null && hdop > 5.0) || (sats != null && sats < 4);
            boolean degraded = !lost && ((hdop != null && hdop > 2.0) || (sats != null && sats < 6));
            boolean gpsHealthyClear = !lost && !degraded
                    && (hdop == null || hdop <= GPS_DEGRADED_CLEAR_HDOP)
                    && (sats == null || sats >= GPS_DEGRADED_CLEAR_SATS);
            if (lost) {
                persistence.resetGpsDegraded();
                String ck = droneId + ":GPS_LOST";
                if (!isCooldownActive(ck, sampleTime) && reportIncidentSafely(
                        droneId, telemetry, EmergencyType.GPS_LOST, EmergencySeverity.CRITICAL,
                        String.format("GPS fix lost (HDOP=%s, satellites=%s)", hdop, sats),
                        buildSensorData(telemetry, "gpsHdop", hdop),
                        "EMERGENCY_GPS_LOST",
                        Map.of("hdop", String.valueOf(hdop), "satellites", String.valueOf(sats)))) {
                    stampCooldown(ck, sampleTime);
                }
            } else if (degraded) {
                if (persistence.recordGpsDegradedSample(true, false)) {
                    String ck = droneId + ":GPS_DEGRADED";
                    if (!isCooldownActive(ck, sampleTime) && reportIncidentSafely(
                            droneId, telemetry, EmergencyType.GPS_DEGRADED, EmergencySeverity.WARNING,
                            String.format("GPS precision degraded (HDOP=%s, satellites=%s)", hdop, sats),
                            buildSensorData(telemetry, "gpsHdop", hdop),
                            "EMERGENCY_GPS_DEGRADED",
                            Map.of("hdop", String.valueOf(hdop), "satellites", String.valueOf(sats)))) {
                        stampCooldown(ck, sampleTime);
                    }
                }
            } else {
                persistence.recordGpsDegradedSample(false, gpsHealthyClear);
            }
        }

        Double vertSpeed = telemetry.verticalSpeed();
        Double alt = telemetry.getEffectiveAltitudeAgl();
        boolean commandedDescent = COMMANDED_DESCENT_MODES.contains(mode);
        if (!commandedDescent && vertSpeed != null && vertSpeed <= MOTOR_FAILURE_DESCENT_MPS && (alt == null || alt > 5.0)) {
            String ck = droneId + ":MOTOR_FAILURE";
            if (!isCooldownActive(ck, sampleTime)) {
                Map<String, Object> motorData = buildSensorData(telemetry, "verticalSpeed", vertSpeed);
                if (alt != null) {
                    motorData.put("altitude", alt);
                }
                if (reportIncidentSafely(droneId, telemetry, EmergencyType.MOTOR_FAILURE, EmergencySeverity.CRITICAL,
                        String.format("Rapid uncontrolled descent detected (%.1f m/s): suspected motor failure", vertSpeed),
                        motorData,
                        "EMERGENCY_MOTOR_FAILURE_DESCENT",
                        Map.of("vertSpeed", Math.round(vertSpeed * 10.0) / 10.0))) {
                    stampCooldown(ck, sampleTime);
                }
            }
        }
    }

    private void evaluateAdsbAircraftProximity(String droneId, Instant sampleTime, TelemetryStreamVm telemetry) {
        if (adsbFeedReader == null || telemetry.latitude() == null || telemetry.longitude() == null) {
            return;
        }
        CachedAdsbAircraft snapshot = getAdsbSnapshot();
        if (snapshot == null || snapshot.grid().isEmpty()) {
            return;
        }
        double droneLat = telemetry.latitude();
        double droneLon = telemetry.longitude();
        double droneAlt = telemetry.altitude() != null
                ? telemetry.altitude()
                : (telemetry.getEffectiveAltitudeAgl() != null ? telemetry.getEffectiveAltitudeAgl() : 0.0);

        long centerLatCell = toAdsbCell(droneLat);
        long centerLonCell = toAdsbCell(droneLon);
        AdsbAircraftBriefVm closestThreat = null;
        double closestDistM = AIRCRAFT_WARNING_DISTANCE_M;

        // Evaluate all 3x3 neighbor cells first so a further cooled-down warning aircraft never masks a closer imminent threat.
        for (long dLat = -1; dLat <= 1; dLat++) {
            for (long dLon = -1; dLon <= 1; dLon++) {
                List<AdsbAircraftBriefVm> bucket = snapshot.grid().get(packAdsbCell(centerLatCell + dLat, centerLonCell + dLon));
                if (bucket == null || bucket.isEmpty()) {
                    continue;
                }
                for (AdsbAircraftBriefVm ac : bucket) {
                    Double acAlt = ac.effectiveAltitudeM();
                    if (acAlt != null && Math.abs(acAlt - droneAlt) > AIRCRAFT_VERTICAL_BUFFER_M) {
                        continue;
                    }
                    double distM = haversineMeters(droneLat, droneLon, ac.latitude(), ac.longitude());
                    if (distM < closestDistM) {
                        closestDistM = distM;
                        closestThreat = ac;
                    }
                }
            }
        }

        if (closestThreat == null) {
            return;
        }
        boolean imminent = closestDistM < AIRCRAFT_CRITICAL_DISTANCE_M;
        String key = droneId + (imminent ? ":COLLISION_AIRCRAFT_EMG" : ":COLLISION_AIRCRAFT_CRIT");
        if (isCooldownActive(key, sampleTime)) {
            return;
        }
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
        if (telemetry.batteryPercentage() != null) {
            data.put("batteryPercentage", telemetry.batteryPercentage());
        }
        if (reportIncidentSafely(
                droneId,
                telemetry,
                EmergencyType.COLLISION_AIRCRAFT,
                severity,
                message,
                data,
                imminent ? "EMERGENCY_AIRCRAFT_PROXIMITY_CRITICAL" : "EMERGENCY_AIRCRAFT_PROXIMITY_WARNING",
                Map.of("callsign", callsign != null ? callsign : "", "distanceM", Math.round(closestDistM)))) {
            stampCooldown(key, sampleTime);
        }
    }

    private static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2.0) * Math.sin(dLat / 2.0)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                        * Math.sin(dLon / 2.0) * Math.sin(dLon / 2.0);
        return EARTH_RADIUS_M * 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(1.0 - a));
    }

    private Map<String, Object> buildSensorData(TelemetryStreamVm telemetry, String metricKey, Object metricVal) {
        Map<String, Object> map = new LinkedHashMap<>();
        if (metricVal != null) {
            map.put(metricKey, metricVal);
        }
        if (telemetry.batteryPercentage() != null) {
            map.put("batteryPercentage", telemetry.batteryPercentage());
        }
        if (telemetry.gpsSatellites() != null) {
            map.put("gpsSatellites", telemetry.gpsSatellites());
        }
        return map;
    }

    private boolean isCooldownActive(String cooldownKey, Instant sampleTime) {
        Instant lastSent = lastAlertedAt.get(cooldownKey);
        return lastSent != null && Duration.between(lastSent, sampleTime).getSeconds() < ALERT_COOLDOWN_SECONDS;
    }

    private void stampCooldown(String cooldownKey, Instant sampleTime) {
        lastAlertedAt.put(cooldownKey, sampleTime);
    }

    private boolean reportIncidentSafely(
            String droneId,
            TelemetryStreamVm telemetry,
            EmergencyType type,
            EmergencySeverity severity,
            String message,
            Map<String, Object> detectionData,
            String messageKey,
            Map<String, Object> messageParams) {
        Map<String, Object> enrichedData = detectionData != null
                ? new LinkedHashMap<>(detectionData)
                : new LinkedHashMap<>();
        if (messageKey != null && !messageKey.isBlank()) {
            enrichedData.put("messageKey", messageKey);
            enrichedData.put("messageParams", messageParams != null ? new LinkedHashMap<>(messageParams) : Map.of());
        }
        try {
            emergencyIncidentService.createIncident(
                    new EmergencyIncidentPostVm(
                            null,
                            droneId,
                            telemetry.flightId(),
                            type,
                            severity,
                            message,
                            enrichedData,
                            telemetry.latitude(),
                            telemetry.longitude(),
                            telemetry.getEffectiveAltitudeAgl()),
                    "telemetry-detector");
            return true;
        } catch (DuplicatedException dup) {
            log.debug("Skipping duplicate {} incident for drone {}: {}", type, droneId, dup.getMessage());
            return true;
        } catch (RuntimeException ex) {
            log.warn("Failed to create {} incident for drone {}; leaving cooldown unstamped for retry: {}",
                    type, droneId, ex.getMessage());
            return false;
        }
    }

    private CachedAdsbAircraft getAdsbSnapshot() {
        long nowMs = System.currentTimeMillis();
        CachedAdsbAircraft cached = adsbCache.get();
        if (cached != null) {
            if ((nowMs - cached.fetchedAtMs()) >= ADSB_CACHE_TTL_MS && adsbRefreshing.compareAndSet(false, true)) {
                SecurityContext ctx = SecurityContextHolder.getContext();
                VIRTUAL_EXECUTOR.execute(() -> {
                    try {
                        SecurityContextHolder.setContext(ctx);
                        List<AdsbAircraftBriefVm> fetched = readAdsbAircraftList();
                        adsbCache.set(CachedAdsbAircraft.from(fetched, System.currentTimeMillis()));
                    } catch (Exception ex) {
                        log.debug("Background ADS-B cache refresh failed: {}", ex.getMessage());
                        adsbCache.set(new CachedAdsbAircraft(cached.aircraft(), cached.grid(), System.currentTimeMillis()));
                    } finally {
                        SecurityContextHolder.clearContext();
                        adsbRefreshing.set(false);
                    }
                });
            }
            return cached;
        }
        CompletableFuture<List<AdsbAircraftBriefVm>> ownFuture = new CompletableFuture<>();
        if (adsbColdLoad.compareAndSet(null, ownFuture)) {
            try {
                List<AdsbAircraftBriefVm> safe = readAdsbAircraftList();
                CachedAdsbAircraft built = CachedAdsbAircraft.from(safe, System.currentTimeMillis());
                adsbCache.set(built);
                ownFuture.complete(safe);
                return built;
            } catch (RuntimeException ex) {
                List<AdsbAircraftBriefVm> empty = List.of();
                CachedAdsbAircraft built = CachedAdsbAircraft.from(empty, System.currentTimeMillis());
                adsbCache.set(built);
                ownFuture.complete(empty);
                log.debug("Initial ADS-B cache load failed: {}", ex.getMessage());
                return built;
            } finally {
                adsbColdLoad.compareAndSet(ownFuture, null);
            }
        }
        CompletableFuture<List<AdsbAircraftBriefVm>> inFlight = adsbColdLoad.get();
        if (inFlight != null) {
            inFlight.join();
        }
        return adsbCache.get();
    }

    private List<AdsbAircraftBriefVm> readAdsbAircraftList() {
        DegradedData<List<AdsbAircraftBriefVm>> feed = adsbFeedReader.getLiveAircraft();
        if (feed == null) {
            return List.of();
        }
        if (feed.isDegraded()) {
            log.warn("Degraded ADS-B feed read in emergency detector: status={}, sources={}, asOf={}",
                    feed.status(), feed.degradedSources(), feed.asOf());
        }
        return feed.isAvailable() ? feed.data() : List.of();
    }

    private static long toAdsbCell(double deg) {
        return (long) Math.floor(deg / ADSB_GRID_CELL_DEG);
    }

    private static long packAdsbCell(long latCell, long lonCell) {
        return (latCell << 32) ^ (lonCell & 0xFFFFFFFFL);
    }

    private record SlopeWindowResult(double ratePctPerMin, double dropPct, long elapsedSec, double latestBatteryPct) {
    }

    private static final class BatteryWindow {
        private static final int RING_SLOTS = 61;
        final ReentrantLock lock = new ReentrantLock();
        final long[] epochSec = new long[RING_SLOTS];
        final double[] soc = new double[RING_SLOTS];
        long latestEpochSec = Long.MIN_VALUE;

        BatteryWindow() {
            java.util.Arrays.fill(epochSec, Long.MIN_VALUE);
        }

        void record(long sec, double batteryPct) {
            if (latestEpochSec != Long.MIN_VALUE && sec < latestEpochSec - WINDOW_SECONDS) {
                return;
            }
            int slot = Math.floorMod(sec, RING_SLOTS);
            if (sec >= latestEpochSec) {
                latestEpochSec = sec;
                epochSec[slot] = sec;
                soc[slot] = batteryPct;
            } else if (epochSec[slot] <= sec) {
                epochSec[slot] = sec;
                soc[slot] = batteryPct;
            }
        }

        SlopeWindowResult computeOlsSlope(long windowSeconds) {
            if (latestEpochSec == Long.MIN_VALUE) {
                return null;
            }
            long cutoff = latestEpochSec - windowSeconds;
            int count = 0;
            double sumX = 0.0;
            double sumY = 0.0;
            long minSec = Long.MAX_VALUE;
            long maxSec = Long.MIN_VALUE;
            double oldestSoc = 0.0;
            double newestSoc = 0.0;

            for (int i = 0; i < RING_SLOTS; i++) {
                long t = epochSec[i];
                if (t < cutoff || t > latestEpochSec) {
                    continue;
                }
                double x = t - latestEpochSec;
                double y = soc[i];
                count++;
                sumX += x;
                sumY += y;
                if (t < minSec) {
                    minSec = t;
                    oldestSoc = y;
                }
                if (t > maxSec) {
                    maxSec = t;
                    newestSoc = y;
                }
            }
            if (count < 2 || maxSec <= minSec) {
                return null;
            }
            double meanX = sumX / count;
            double meanY = sumY / count;
            double covXY = 0.0;
            double varX = 0.0;
            for (int i = 0; i < RING_SLOTS; i++) {
                long t = epochSec[i];
                if (t < cutoff || t > latestEpochSec) {
                    continue;
                }
                double dx = (t - latestEpochSec) - meanX;
                double dy = soc[i] - meanY;
                covXY += dx * dy;
                varX += dx * dx;
            }
            if (varX <= 0.0) {
                return null;
            }
            double dischargePctPerSec = -(covXY / varX);
            return new SlopeWindowResult(
                    dischargePctPerSec * 60.0,
                    oldestSoc - newestSoc,
                    maxSec - minSec,
                    newestSoc);
        }
    }

    private static final class SensorPersistenceState {
        volatile long lastSeenEpochSec;
        private int signalWeakMask = 0;
        private boolean signalWeakLatched = false;
        private int gpsDegradedMask = 0;
        private boolean gpsDegradedLatched = false;

        synchronized boolean recordSignalWeakSample(boolean breach, boolean healthyClear) {
            if (healthyClear) {
                resetSignalWeak();
                return false;
            }
            signalWeakMask = ((signalWeakMask << 1) | (breach ? 1 : 0)) & ((1 << WARNING_PERSISTENCE_N) - 1);
            if (!signalWeakLatched && Integer.bitCount(signalWeakMask) >= WARNING_PERSISTENCE_M) {
                signalWeakLatched = true;
                return true;
            }
            return signalWeakLatched && breach;
        }

        synchronized void resetSignalWeak() {
            signalWeakMask = 0;
            signalWeakLatched = false;
        }

        synchronized boolean recordGpsDegradedSample(boolean breach, boolean healthyClear) {
            if (healthyClear) {
                resetGpsDegraded();
                return false;
            }
            gpsDegradedMask = ((gpsDegradedMask << 1) | (breach ? 1 : 0)) & ((1 << WARNING_PERSISTENCE_N) - 1);
            if (!gpsDegradedLatched && Integer.bitCount(gpsDegradedMask) >= WARNING_PERSISTENCE_M) {
                gpsDegradedLatched = true;
                return true;
            }
            return gpsDegradedLatched && breach;
        }

        synchronized void resetGpsDegraded() {
            gpsDegradedMask = 0;
            gpsDegradedLatched = false;
        }
    }

    private record PendingRapidDischarge(
            String cooldownKey, boolean critical, double ratePctPerMin,
            double dropPct, long elapsedSec, double currentBatteryPct) {}

    private record CachedAdsbAircraft(
            List<AdsbAircraftBriefVm> aircraft,
            Map<Long, List<AdsbAircraftBriefVm>> grid,
            long fetchedAtMs) {
        static CachedAdsbAircraft from(List<AdsbAircraftBriefVm> aircraft, long fetchedAtMs) {
            Map<Long, List<AdsbAircraftBriefVm>> map = new HashMap<>();
            if (aircraft != null) {
                for (AdsbAircraftBriefVm ac : aircraft) {
                    if (ac == null || Boolean.TRUE.equals(ac.onGround())
                            || ac.latitude() == null || ac.longitude() == null) {
                        continue;
                    }
                    long cellKey = packAdsbCell(toAdsbCell(ac.latitude()), toAdsbCell(ac.longitude()));
                    map.computeIfAbsent(cellKey, k -> new ArrayList<>(4)).add(ac);
                }
            }
            return new CachedAdsbAircraft(aircraft != null ? aircraft : List.of(), map, fetchedAtMs);
        }
    }
}
