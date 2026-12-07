package com.utm.emergency.kafka;

import static com.utm.emergency.kafka.TelemetryKafkaListenerConfig.TELEMETRY_LISTENER_CONTAINER_FACTORY;

import com.utm.commonlibrary.exception.DuplicatedException;
import com.utm.commonlibrary.kafka.cdc.BaseCdcConsumer;
import com.utm.commonlibrary.kafka.cdc.RetrySupportDql;
import com.utm.emergency.model.enumeration.EmergencySeverity;
import com.utm.emergency.model.enumeration.EmergencyType;
import com.utm.emergency.service.EmergencyIncidentService;
import com.utm.emergency.service.client.WeatherAisClientService;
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
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

@Slf4j
@Service
public class TelemetryEmergencyDetectorConsumer extends BaseCdcConsumer<String, TelemetryStreamVm> {

    private static final double EARTH_RADIUS_M = 6_371_000.0;
    private static final long WINDOW_SECONDS = 60L;
    private static final long MIN_OBSERVATION_SECONDS = 15L;
    private static final double RAPID_DISCHARGE_WARNING_PCT_PER_MIN = 2.0;
    private static final double RAPID_DISCHARGE_CRITICAL_PCT_PER_MIN = 5.0;
    private static final double MIN_DROP_DELTA_PCT = 2.5;
    private static final double AIRCRAFT_WARNING_DISTANCE_M = 1000.0;
    private static final double AIRCRAFT_CRITICAL_DISTANCE_M = 500.0;
    private static final double AIRCRAFT_VERTICAL_BUFFER_M = 150.0;
    private static final long ALERT_COOLDOWN_SECONDS = 120L;
    private static final long ADSB_CACHE_TTL_MS = 5_000L;
    private static final double MOTOR_FAILURE_DESCENT_MPS = -5.0;

    private final EmergencyIncidentService emergencyIncidentService;
    private final WeatherAisClientService weatherAisClientService;
    private final Map<String, Deque<BatterySample>> batteryWindows = new ConcurrentHashMap<>();
    private final Map<String, Instant> lastAlertedAt = new ConcurrentHashMap<>();
    private final AtomicReference<CachedAdsbAircraft> adsbCache = new AtomicReference<>();

    public TelemetryEmergencyDetectorConsumer(EmergencyIncidentService emergencyIncidentService) {
        this(emergencyIncidentService, null);
    }

    @Autowired
    public TelemetryEmergencyDetectorConsumer(
            EmergencyIncidentService emergencyIncidentService,
            @Autowired(required = false) WeatherAisClientService weatherAisClientService) {
        this.emergencyIncidentService = emergencyIncidentService;
        this.weatherAisClientService = weatherAisClientService;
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
        if ("LANDED".equals(mode) || "IDLE".equals(mode) || "CHARGING".equals(mode) || "STANDBY".equals(mode)) {
            return;
        }

        Instant sampleTime = telemetry.timestamp() != null ? telemetry.timestamp().toInstant() : Instant.now();
        String droneId = telemetry.droneId().trim();
        boolean activeEmergencyManeuver = "DIVERT".equals(mode)
                || "RTL".equals(mode)
                || "AUTO_RTL".equals(mode)
                || "LANDING".equals(mode)
                || "AUTO_LAND".equals(mode);

        evaluateInstantSensorThresholds(droneId, sampleTime, telemetry, activeEmergencyManeuver);
        evaluateAdsbAircraftProximity(droneId, sampleTime, telemetry);

        if (telemetry.batteryPercentage() == null) {
            return;
        }

        if (batteryWindows.size() > 500) {
            Instant staleCutoff = sampleTime.minusSeconds(WINDOW_SECONDS * 2L);
            batteryWindows.entrySet().removeIf(entry -> {
                Deque<BatterySample> d = entry.getValue();
                synchronized (d) {
                    return d.isEmpty() || d.peekLast().timestamp().isBefore(staleCutoff);
                }
            });
        }
        Deque<BatterySample> window = batteryWindows.computeIfAbsent(droneId, k -> new ArrayDeque<>());
        synchronized (window) {
            window.addLast(new BatterySample(sampleTime, telemetry.batteryPercentage()));
            Instant cutoff = sampleTime.minusSeconds(WINDOW_SECONDS);
            while (!window.isEmpty() && window.peekFirst().timestamp().isBefore(cutoff)) {
                window.pollFirst();
            }
            if (window.size() < 2) {
                return;
            }

            BatterySample oldest = window.peekFirst();
            BatterySample newest = window.peekLast();
            long elapsedSec = Duration.between(oldest.timestamp(), newest.timestamp()).getSeconds();
            if (elapsedSec < MIN_OBSERVATION_SECONDS) {
                return;
            }

            double dropPct = oldest.batteryPercentage() - newest.batteryPercentage();
            if (dropPct < MIN_DROP_DELTA_PCT) {
                return;
            }

            double ratePctPerMin = (dropPct / elapsedSec) * 60.0;
            if (ratePctPerMin < RAPID_DISCHARGE_WARNING_PCT_PER_MIN) {
                return;
            }

            boolean critical = ratePctPerMin >= RAPID_DISCHARGE_CRITICAL_PCT_PER_MIN;
            if (!critical && activeEmergencyManeuver) {
                return;
            }
            String cooldownKey = droneId + (critical ? ":BATTERY_RAPID_DISCHARGE_CRIT" : ":BATTERY_RAPID_DISCHARGE_WARN");
            if (isOnCooldown(cooldownKey, sampleTime)) {
                return;
            }

            EmergencySeverity sev = critical ? EmergencySeverity.CRITICAL : EmergencySeverity.WARNING;
            String message = String.format(
                    "%s battery discharge detected: %.1f%%/min (dropped %.1f%% in %ds, current %.1f%%)",
                    critical ? "Rapid" : "Elevated", ratePctPerMin, dropPct, elapsedSec, newest.batteryPercentage());
            log.warn("Emergency detector triggering battery_rapid_discharge ({}) for drone {}: {}", sev, droneId, message);

            reportIncidentSafely(
                    droneId,
                    telemetry,
                    EmergencyType.BATTERY_RAPID_DISCHARGE,
                    sev,
                    message,
                    Map.of(
                            "dischargeRatePercentPerMin", Math.round(ratePctPerMin * 10.0) / 10.0,
                            "batteryPercentage", newest.batteryPercentage(),
                            "dropPercent", Math.round(dropPct * 10.0) / 10.0,
                            "windowSeconds", elapsedSec),
                    critical ? "EMERGENCY_BATTERY_RAPID_DISCHARGE" : "EMERGENCY_BATTERY_ELEVATED_DISCHARGE",
                    Map.of(
                            "rate", Math.round(ratePctPerMin * 10.0) / 10.0,
                            "drop", Math.round(dropPct * 10.0) / 10.0,
                            "sec", elapsedSec,
                            "current", Math.round(newest.batteryPercentage() * 10.0) / 10.0));
        }
    }

    private void evaluateInstantSensorThresholds(
            String droneId,
            Instant sampleTime,
            TelemetryStreamVm telemetry,
            boolean activeEmergencyManeuver) {
        Double batt = telemetry.batteryPercentage();
        if (batt != null) {
            if (batt <= 5.0 && !isOnCooldown(droneId + ":BATTERY_EMERGENCY", sampleTime)) {
                reportIncidentSafely(droneId, telemetry, EmergencyType.BATTERY_CRITICAL, EmergencySeverity.EMERGENCY,
                        String.format("Emergency battery exhaustion imminent: %.1f%% remaining", batt),
                        Map.of("batteryPercentage", batt),
                        "EMERGENCY_BATTERY_EXHAUSTION",
                        Map.of("pct", Math.round(batt * 10.0) / 10.0));
            } else if (batt <= 10.0 && batt > 5.0 && !isOnCooldown(droneId + ":BATTERY_CRITICAL", sampleTime)) {
                reportIncidentSafely(droneId, telemetry, EmergencyType.BATTERY_CRITICAL, EmergencySeverity.CRITICAL,
                        String.format("Critical low battery threshold breached: %.1f%% remaining", batt),
                        Map.of("batteryPercentage", batt),
                        "EMERGENCY_BATTERY_CRITICAL",
                        Map.of("pct", Math.round(batt * 10.0) / 10.0));
            } else if (!activeEmergencyManeuver && batt <= 20.0 && batt > 10.0
                    && !isOnCooldown(droneId + ":BATTERY_LOW", sampleTime)) {
                reportIncidentSafely(droneId, telemetry, EmergencyType.BATTERY_LOW, EmergencySeverity.WARNING,
                        String.format("Low battery warning: %.1f%% remaining", batt),
                        Map.of("batteryPercentage", batt),
                        "EMERGENCY_BATTERY_LOW",
                        Map.of("pct", Math.round(batt * 10.0) / 10.0));
            }
        }

        Double signal = telemetry.signalStrength();
        if (signal != null) {
            if (signal < 20.0 && !isOnCooldown(droneId + ":SIGNAL_LOST", sampleTime)) {
                reportIncidentSafely(droneId, telemetry, EmergencyType.SIGNAL_LOST, EmergencySeverity.CRITICAL,
                        String.format("C2 link critically degraded / lost: signal %.1f%%", signal),
                        buildSensorData(telemetry, "signalStrength", signal),
                        "EMERGENCY_SIGNAL_LOST",
                        Map.of("signal", Math.round(signal * 10.0) / 10.0));
            } else if (signal >= 20.0 && signal < 50.0 && !isOnCooldown(droneId + ":SIGNAL_WEAK", sampleTime)) {
                reportIncidentSafely(droneId, telemetry, EmergencyType.SIGNAL_WEAK, EmergencySeverity.WARNING,
                        String.format("Weak C2 signal quality detected: %.1f%%", signal),
                        buildSensorData(telemetry, "signalStrength", signal),
                        "EMERGENCY_SIGNAL_WEAK",
                        Map.of("signal", Math.round(signal * 10.0) / 10.0));
            }
        }

        Double hdop = telemetry.gpsHdop();
        Integer sats = telemetry.gpsSatellites();
        if (hdop != null || sats != null) {
            boolean lost = (hdop != null && hdop > 5.0) || (sats != null && sats < 4);
            boolean degraded = !lost && ((hdop != null && hdop > 2.0) || (sats != null && sats < 6));
            if (lost && !isOnCooldown(droneId + ":GPS_LOST", sampleTime)) {
                reportIncidentSafely(droneId, telemetry, EmergencyType.GPS_LOST, EmergencySeverity.CRITICAL,
                        String.format("GPS fix lost (HDOP=%s, satellites=%s)", hdop, sats),
                        buildSensorData(telemetry, "gpsHdop", hdop),
                        "EMERGENCY_GPS_LOST",
                        Map.of("hdop", String.valueOf(hdop), "satellites", String.valueOf(sats)));
            } else if (degraded && !isOnCooldown(droneId + ":GPS_DEGRADED", sampleTime)) {
                reportIncidentSafely(droneId, telemetry, EmergencyType.GPS_DEGRADED, EmergencySeverity.WARNING,
                        String.format("GPS precision degraded (HDOP=%s, satellites=%s)", hdop, sats),
                        buildSensorData(telemetry, "gpsHdop", hdop),
                        "EMERGENCY_GPS_DEGRADED",
                        Map.of("hdop", String.valueOf(hdop), "satellites", String.valueOf(sats)));
            }
        }

        Double vertSpeed = telemetry.verticalSpeed();
        Double alt = telemetry.getEffectiveAltitudeAgl();
        String mode = telemetry.flightMode() != null ? telemetry.flightMode().trim().toUpperCase() : "";
        boolean commandedDescent = "LANDING".equals(mode)
                || "RTL".equals(mode)
                || "DIVERT".equals(mode)
                || "ALTITUDE_CHANGE".equals(mode)
                || "EMERGENCY_STOP".equals(mode)
                || "LANDED".equals(mode)
                || "AUTO_LAND".equals(mode)
                || "AUTO_PRECLAND".equals(mode)
                || "AUTO_RTL".equals(mode)
                || "STANDBY".equals(mode);
        if (!commandedDescent && vertSpeed != null && vertSpeed <= MOTOR_FAILURE_DESCENT_MPS && (alt == null || alt > 5.0)
                && !isOnCooldown(droneId + ":MOTOR_FAILURE", sampleTime)) {
            Map<String, Object> motorData = buildSensorData(telemetry, "verticalSpeed", vertSpeed);
            if (alt != null) {
                motorData.put("altitude", alt);
            }
            reportIncidentSafely(droneId, telemetry, EmergencyType.MOTOR_FAILURE, EmergencySeverity.CRITICAL,
                    String.format("Rapid uncontrolled descent detected (%.1f m/s): suspected motor failure", vertSpeed),
                    motorData,
                    "EMERGENCY_MOTOR_FAILURE_DESCENT",
                    Map.of("vertSpeed", Math.round(vertSpeed * 10.0) / 10.0));
        }
    }

    private void evaluateAdsbAircraftProximity(String droneId, Instant sampleTime, TelemetryStreamVm telemetry) {
        if (weatherAisClientService == null || telemetry.latitude() == null || telemetry.longitude() == null) {
            return;
        }
        long nowMs = System.currentTimeMillis();
        CachedAdsbAircraft cached = adsbCache.get();
        List<AdsbAircraftBriefVm> aircraft;
        if (cached != null && (nowMs - cached.fetchedAtMs()) < ADSB_CACHE_TTL_MS) {
            aircraft = cached.aircraft();
        } else {
            List<AdsbAircraftBriefVm> fetched = weatherAisClientService.getLiveAircraft();
            aircraft = fetched != null ? fetched : List.of();
            adsbCache.set(new CachedAdsbAircraft(aircraft, nowMs));
        }
        if (aircraft.isEmpty()) {
            return;
        }
        double droneAlt = telemetry.altitude() != null
                ? telemetry.altitude()
                : (telemetry.getEffectiveAltitudeAgl() != null ? telemetry.getEffectiveAltitudeAgl() : 0.0);
        for (AdsbAircraftBriefVm ac : aircraft) {
            if (ac == null || Boolean.TRUE.equals(ac.onGround()) || ac.latitude() == null || ac.longitude() == null) {
                continue;
            }
            Double acAlt = ac.effectiveAltitudeM();
            if (acAlt != null && Math.abs(acAlt - droneAlt) > AIRCRAFT_VERTICAL_BUFFER_M) {
                continue;
            }
            double distM = haversineMeters(telemetry.latitude(), telemetry.longitude(), ac.latitude(), ac.longitude());
            if (distM >= AIRCRAFT_WARNING_DISTANCE_M) {
                continue;
            }
            boolean imminent = distM < AIRCRAFT_CRITICAL_DISTANCE_M;
            String key = droneId + (imminent ? ":COLLISION_AIRCRAFT_EMG" : ":COLLISION_AIRCRAFT_CRIT");
            if (isOnCooldown(key, sampleTime)) {
                return;
            }
            String callsign = ac.callsign() != null && !ac.callsign().isBlank() ? ac.callsign().trim() : ac.hex();
            EmergencySeverity severity = imminent ? EmergencySeverity.EMERGENCY : EmergencySeverity.CRITICAL;
            String message = imminent
                    ? String.format("AIRCRAFT PROXIMITY ALERT: %s at %.0fm", callsign, distM)
                    : String.format("Manned aircraft %s detected within %.0fm", callsign, distM);
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("distanceM", Math.round(distM * 10.0) / 10.0);
            data.put("threatType", "aircraft");
            data.put("aircraftCallsign", callsign != null ? callsign : "");
            if (ac.hex() != null) {
                data.put("aircraftHex", ac.hex());
            }
            if (telemetry.batteryPercentage() != null) {
                data.put("batteryPercentage", telemetry.batteryPercentage());
            }
            reportIncidentSafely(
                    droneId,
                    telemetry,
                    EmergencyType.COLLISION_AIRCRAFT,
                    severity,
                    message,
                    data,
                    imminent ? "EMERGENCY_AIRCRAFT_PROXIMITY_CRITICAL" : "EMERGENCY_AIRCRAFT_PROXIMITY_WARNING",
                    Map.of("callsign", callsign != null ? callsign : "", "distanceM", Math.round(distM)));
            return;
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

    private boolean isOnCooldown(String cooldownKey, Instant sampleTime) {
        if (lastAlertedAt.size() > 500) {
            Instant expiryCutoff = sampleTime.minusSeconds(ALERT_COOLDOWN_SECONDS);
            lastAlertedAt.entrySet().removeIf(entry -> entry.getValue().isBefore(expiryCutoff));
        }
        Instant lastSent = lastAlertedAt.get(cooldownKey);
        if (lastSent != null && Duration.between(lastSent, sampleTime).getSeconds() < ALERT_COOLDOWN_SECONDS) {
            return true;
        }
        lastAlertedAt.put(cooldownKey, sampleTime);
        return false;
    }

    private void reportIncidentSafely(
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
        } catch (DuplicatedException dup) {
            log.debug("Skipping duplicate {} incident for drone {}: {}", type, droneId, dup.getMessage());
        }
    }

    private record BatterySample(Instant timestamp, double batteryPercentage) {
    }

    private record CachedAdsbAircraft(List<AdsbAircraftBriefVm> aircraft, long fetchedAtMs) {
    }
}
