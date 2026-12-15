package com.utm.safety.emergency.application;

import com.utm.commonlibrary.exception.DuplicatedException;
import com.utm.contracts.common.DegradedData;
import com.utm.safety.emergency.api.viewmodel.client.AdsbAircraftBriefVm;
import com.utm.safety.emergency.api.viewmodel.client.TelemetryStreamVm;
import com.utm.safety.emergency.api.viewmodel.incident.EmergencyIncidentPostVm;
import com.utm.safety.emergency.application.port.AdsbFeedReader;
import com.utm.safety.emergency.application.port.EmergencyDetectorStateStore;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.AdsbAircraftPoint;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.BatteryDischargeEvaluationResult;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.SensorEvaluationResult;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.TelemetryAnomalyCandidate;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.TelemetrySample;
import com.utm.safety.emergency.domain.policy.TelemetryAnomalyDetector;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

@Component
@Slf4j
public class TelemetryAnomalyDetectionUseCase {

    private static final long ADSB_CACHE_TTL_MS = 5_000L;
    private static final Executor VIRTUAL_EXECUTOR = Executors.newVirtualThreadPerTaskExecutor();

    private record CachedAdsbGrid(Map<Long, List<AdsbAircraftPoint>> grid, long fetchedAtMs) {
    }

    private final EmergencyIncidentService emergencyIncidentService;
    private final AdsbFeedReader adsbFeedReader;
    private final EmergencyDetectorStateStore stateStore;
    private final TelemetryAnomalyDetector detector;

    private final AtomicReference<CachedAdsbGrid> adsbCache = new AtomicReference<>();
    private final AtomicBoolean adsbRefreshing = new AtomicBoolean(false);
    private final AtomicReference<CompletableFuture<Map<Long, List<AdsbAircraftPoint>>>> adsbColdLoad = new AtomicReference<>();

    public TelemetryAnomalyDetectionUseCase(
            EmergencyIncidentService emergencyIncidentService,
            ObjectProvider<AdsbFeedReader> adsbFeedReaderProvider,
            EmergencyDetectorStateStore stateStore,
            TelemetryAnomalyDetector detector) {
        this.emergencyIncidentService = emergencyIncidentService;
        this.adsbFeedReader = adsbFeedReaderProvider != null ? adsbFeedReaderProvider.getIfAvailable() : null;
        this.stateStore = stateStore;
        this.detector = detector;
    }

    public void processTelemetry(TelemetryStreamVm telemetry) {
        if (telemetry == null || telemetry.droneId() == null || telemetry.droneId().isBlank()) return;
        String mode = detector.normalizeFlightMode(telemetry.flightMode());
        if (detector.isIgnoredFlightMode(mode)) return;

        Instant sampleTime = telemetry.timestamp() != null ? telemetry.timestamp().toInstant() : Instant.now();
        String droneId = telemetry.droneId().trim();
        boolean activeManeuver = detector.isActiveEmergencyManeuver(mode);
        TelemetrySample sample = toSample(droneId, telemetry, sampleTime);

        AtomicReference<List<TelemetryAnomalyCandidate>> sensorCandidates = new AtomicReference<>(List.of());
        stateStore.updateSensorPersistence(droneId, prev -> {
            SensorEvaluationResult res = detector.evaluateSensorThresholds(sample, mode, activeManeuver, prev);
            sensorCandidates.set(res.anomalies());
            return res.updatedPersistence();
        });
        for (TelemetryAnomalyCandidate candidate : sensorCandidates.get()) {
            reportWithCooldown(droneId, telemetry, sampleTime, candidate);
        }

        if (adsbFeedReader != null && telemetry.latitude() != null && telemetry.longitude() != null) {
            CachedAdsbGrid snapshot = getAdsbSnapshot();
            if (snapshot != null && !snapshot.grid().isEmpty()) {
                TelemetryAnomalyCandidate adsbThreat = detector.evaluateAdsbProximity(sample, snapshot.grid());
                if (adsbThreat != null) {
                    reportWithCooldown(droneId, telemetry, sampleTime, adsbThreat);
                }
            }
        }

        if (telemetry.batteryPercentage() != null) {
            TelemetryAnomalyCandidate[] batteryCandidate = new TelemetryAnomalyCandidate[1];
            stateStore.updateBatteryWindow(droneId, prev -> {
                BatteryDischargeEvaluationResult res = detector.evaluateBatteryDischarge(sample, activeManeuver, prev);
                batteryCandidate[0] = res.anomaly();
                return res.updatedWindow();
            });
            if (batteryCandidate[0] != null) {
                reportWithCooldown(droneId, telemetry, sampleTime, batteryCandidate[0]);
            }
        }
    }

    public void evictStaleState() {
        stateStore.evictStaleState(
                Instant.now(),
                TelemetryAnomalyDetector.WINDOW_SECONDS,
                TelemetryAnomalyDetector.ALERT_COOLDOWN_SECONDS);
    }

    private void reportWithCooldown(
            String droneId, TelemetryStreamVm telemetry, Instant sampleTime, TelemetryAnomalyCandidate candidate) {
        if (stateStore.isCooldownActive(droneId, candidate.cooldownKey(), sampleTime,
                TelemetryAnomalyDetector.ALERT_COOLDOWN_SECONDS)) {
            return;
        }
        Map<String, Object> enrichedData = candidate.detectionData() != null
                ? new LinkedHashMap<>(candidate.detectionData()) : new LinkedHashMap<>();
        if (candidate.messageKey() != null && !candidate.messageKey().isBlank()) {
            enrichedData.put("messageKey", candidate.messageKey());
            enrichedData.put("messageParams", candidate.messageParams() != null
                    ? new LinkedHashMap<>(candidate.messageParams()) : Map.of());
        }
        try {
            emergencyIncidentService.createIncident(
                    new EmergencyIncidentPostVm(null, droneId, telemetry.flightId(), candidate.emergencyType(),
                            candidate.severity(), candidate.message(), enrichedData,
                            telemetry.latitude(), telemetry.longitude(), telemetry.getEffectiveAltitudeAgl()),
                    "telemetry-detector");
            stateStore.stampCooldown(droneId, candidate.cooldownKey(), sampleTime,
                    TelemetryAnomalyDetector.ALERT_COOLDOWN_SECONDS);
        } catch (DuplicatedException dup) {
            stateStore.stampCooldown(droneId, candidate.cooldownKey(), sampleTime,
                    TelemetryAnomalyDetector.ALERT_COOLDOWN_SECONDS);
        } catch (RuntimeException ex) {
            log.warn("Failed to create {} incident for drone {}; leaving cooldown unstamped: {}",
                    candidate.emergencyType(), droneId, ex.getMessage());
        }
    }

    private CachedAdsbGrid getAdsbSnapshot() {
        long nowMs = System.currentTimeMillis();
        CachedAdsbGrid cached = adsbCache.get();
        if (cached != null) {
            if ((nowMs - cached.fetchedAtMs()) >= ADSB_CACHE_TTL_MS && adsbRefreshing.compareAndSet(false, true)) {
                SecurityContext ctx = SecurityContextHolder.getContext();
                VIRTUAL_EXECUTOR.execute(() -> {
                    try {
                        SecurityContextHolder.setContext(ctx);
                        adsbCache.set(new CachedAdsbGrid(readAdsbGrid(), System.currentTimeMillis()));
                    } catch (Exception ex) {
                        adsbCache.set(new CachedAdsbGrid(cached.grid(), System.currentTimeMillis()));
                    } finally {
                        SecurityContextHolder.clearContext();
                        adsbRefreshing.set(false);
                    }
                });
            }
            return cached;
        }
        CompletableFuture<Map<Long, List<AdsbAircraftPoint>>> ownFuture = new CompletableFuture<>();
        if (adsbColdLoad.compareAndSet(null, ownFuture)) {
            try {
                Map<Long, List<AdsbAircraftPoint>> grid = readAdsbGrid();
                CachedAdsbGrid built = new CachedAdsbGrid(grid, System.currentTimeMillis());
                adsbCache.set(built);
                ownFuture.complete(grid);
                return built;
            } catch (RuntimeException ex) {
                CachedAdsbGrid empty = new CachedAdsbGrid(Map.of(), System.currentTimeMillis());
                adsbCache.set(empty);
                ownFuture.complete(Map.of());
                return empty;
            } finally {
                adsbColdLoad.compareAndSet(ownFuture, null);
            }
        }
        CompletableFuture<Map<Long, List<AdsbAircraftPoint>>> inFlight = adsbColdLoad.get();
        if (inFlight != null) inFlight.join();
        return adsbCache.get();
    }

    private Map<Long, List<AdsbAircraftPoint>> readAdsbGrid() {
        DegradedData<List<AdsbAircraftBriefVm>> feed = adsbFeedReader.getLiveAircraft();
        if (feed == null || !feed.isAvailable()) return Map.of();
        if (feed.isDegraded()) {
            log.warn("Degraded ADS-B feed read in emergency detector: status={}, sources={}",
                    feed.status(), feed.degradedSources());
        }
        List<AdsbAircraftPoint> points = feed.data().stream()
                .filter(ac -> ac != null && ac.latitude() != null && ac.longitude() != null)
                .map(ac -> new AdsbAircraftPoint(ac.hex(), ac.callsign(), ac.latitude(), ac.longitude(),
                        ac.effectiveAltitudeM(), ac.onGround()))
                .toList();
        return detector.buildAdsbSpatialGrid(points);
    }

    private static TelemetrySample toSample(String droneId, TelemetryStreamVm t, Instant sampleTime) {
        return new TelemetrySample(droneId, t.flightId(), t.latitude(), t.longitude(), t.altitude(),
                t.getEffectiveAltitudeAgl(), t.batteryPercentage(), t.signalStrength(), t.gpsHdop(),
                t.gpsSatellites(), t.verticalSpeed(), t.flightMode(), sampleTime);
    }
}
