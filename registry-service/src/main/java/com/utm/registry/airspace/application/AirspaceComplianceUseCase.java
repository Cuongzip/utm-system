package com.utm.registry.airspace.application;

import com.utm.registry.airspace.api.viewmodel.check.AirspaceCheckBatchResultVm;
import com.utm.registry.airspace.api.viewmodel.check.AirspaceCheckBatchVm;
import com.utm.registry.airspace.api.viewmodel.check.AirspaceCheckPathResultVm;
import com.utm.registry.airspace.api.viewmodel.check.AirspaceCheckPathVm;
import com.utm.registry.airspace.api.viewmodel.check.AirspaceCheckResultVm;
import com.utm.registry.airspace.api.viewmodel.check.AirspaceCheckVm;
import com.utm.registry.airspace.api.viewmodel.check.AirspacePathConflictVm;
import com.utm.registry.airspace.api.viewmodel.check.AirspaceViolationVm;
import com.utm.registry.airspace.api.viewmodel.client.OpenaipFeedClientVm.OpenaipAirspaceItemVm;
import com.utm.registry.airspace.api.viewmodel.zone.GeoJsonPolygonVm;
import com.utm.registry.airspace.domain.engine.Ed269RestrictionPolicy;
import com.utm.registry.airspace.domain.model.AirspaceReason;
import com.utm.registry.airspace.domain.model.EvaluatedViolation;
import com.utm.registry.airspace.domain.model.VerticalReferenceType;
import com.utm.registry.airspace.infrastructure.cache.AirspacePolygonCache;
import com.utm.registry.airspace.infrastructure.cache.AirspaceZoneSnapshots.CachedExternalZone;
import com.utm.registry.airspace.infrastructure.cache.AirspaceZoneSnapshots.CachedLocalZone;
import com.utm.registry.airspace.infrastructure.cache.AirspaceZoneSnapshots.ExternalZonesSnapshot;
import com.utm.registry.airspace.infrastructure.cache.AirspaceZoneSnapshots.LocalZonesSnapshot;
import com.utm.registry.airspace.infrastructure.persistence.entity.AirspaceZone;
import com.utm.contracts.constants.MessageCode;
import com.utm.contracts.exception.BadRequestException;
import org.springframework.stereotype.Service;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Service
public class AirspaceComplianceUseCase {

    private final AirspacePolygonCache polygonCache;
    private final SpatialCalculationService spatialCalculationService;
    private final Ed269RestrictionPolicy restrictionPolicy;
    private final AirspaceAnalyticalPathEvaluator analyticalPathEvaluator;
    private final AirspaceSampledPathEvaluator sampledPathEvaluator;

    public AirspaceComplianceUseCase(
            AirspacePolygonCache polygonCache,
            SpatialCalculationService spatialCalculationService,
            Ed269RestrictionPolicy restrictionPolicy,
            AirspaceAnalyticalPathEvaluator analyticalPathEvaluator,
            AirspaceSampledPathEvaluator sampledPathEvaluator) {
        this.polygonCache = polygonCache;
        this.spatialCalculationService = spatialCalculationService;
        this.restrictionPolicy = restrictionPolicy;
        this.analyticalPathEvaluator = analyticalPathEvaluator;
        this.sampledPathEvaluator = sampledPathEvaluator;
    }

    public AirspaceCheckResultVm checkPoint(AirspaceCheckVm checkVm) {
        LocalZonesSnapshot localSnapshot = polygonCache.getActiveLocalZonesSnapshot(
                spatialCalculationService::flattenPolygon, spatialCalculationService::computeBoundingBox);
        ExternalZonesSnapshot externalSnapshot = polygonCache.getExternalAirspacesSnapshot(
                spatialCalculationService::flattenPolygon, spatialCalculationService::computeBoundingBox);
        return evaluatePoint(checkVm, localSnapshot, externalSnapshot,
                checkVm.checkTime() != null ? checkVm.checkTime() : ZonedDateTime.now());
    }

    public AirspaceCheckBatchResultVm checkPointsBatch(AirspaceCheckBatchVm batchVm) {
        if (batchVm == null || batchVm.points() == null || batchVm.points().isEmpty()) {
            return new AirspaceCheckBatchResultVm(List.of());
        }
        LocalZonesSnapshot localSnapshot = polygonCache.getActiveLocalZonesSnapshot(
                spatialCalculationService::flattenPolygon, spatialCalculationService::computeBoundingBox);
        ExternalZonesSnapshot externalSnapshot = polygonCache.getExternalAirspacesSnapshot(
                spatialCalculationService::flattenPolygon, spatialCalculationService::computeBoundingBox);
        List<AirspaceCheckVm> points = batchVm.points();
        List<AirspaceCheckResultVm> results = new ArrayList<>(points.size());
        if (localSnapshot.zones().isEmpty() && externalSnapshot.zones().isEmpty()) {
            AirspaceCheckResultVm clear = new AirspaceCheckResultVm(true, List.of());
            for (int i = 0; i < points.size(); i++) {
                results.add(clear);
            }
            return new AirspaceCheckBatchResultVm(results);
        }
        ZonedDateTime defaultCheckTime = ZonedDateTime.now();
        for (AirspaceCheckVm point : points) {
            ZonedDateTime checkTime = point.checkTime() != null ? point.checkTime() : defaultCheckTime;
            results.add(evaluatePoint(point, localSnapshot, externalSnapshot, checkTime));
        }
        return new AirspaceCheckBatchResultVm(results);
    }

    private AirspaceCheckResultVm evaluatePoint(
            AirspaceCheckVm checkVm,
            LocalZonesSnapshot localSnapshot,
            ExternalZonesSnapshot externalSnapshot,
            ZonedDateTime checkTime) {
        List<AirspaceViolationVm> violations = new ArrayList<>();
        boolean safe = true;

        double lat = checkVm.lat();
        double lon = checkVm.lon();
        Double alt = checkVm.alt();
        Boolean lazyInsideHub = null;

        for (CachedLocalZone cz : localSnapshot.allGrid().queryPoint(lat, lon, CachedLocalZone::orderIndex)) {
            AirspaceZone zone = cz.zone();
            if (!restrictionPolicy.isEffectiveAt(
                    zone.getEffectiveStart(), zone.getEffectiveEnd(), cz.parsedSchedule(), checkTime)) {
                continue;
            }
            if (cz.bbox() != null && !SpatialCalculationService.isPointInBoundingBox(lat, lon, cz.bbox())) {
                continue;
            }
            boolean insidePolygon;
            if (cz.polygon() != null) {
                if (!restrictionPolicy.canPointViolateByAltitude(cz.policyProfile(), alt)) {
                    continue;
                }
                insidePolygon = SpatialCalculationService.isPointInPolygon(lat, lon, cz.polygon());
            } else {
                insidePolygon = isPointInPolygon(lat, lon, cz.vm().geometry(), cz.bbox());
            }
            if (!insidePolygon) {
                continue;
            }
            boolean insideHub = false;
            if (restrictionPolicy.isHubCorridorFloorCandidate(cz.policyProfile(), alt)) {
                if (lazyInsideHub == null) {
                    lazyInsideHub = isPointInsidePermissiveHubZone(lat, lon, alt, localSnapshot, checkTime);
                }
                insideHub = lazyInsideHub;
            }
            Optional<EvaluatedViolation> violationOpt = restrictionPolicy.evaluateZonePoint(
                    cz.policyProfile(), alt, insideHub, false, false);
            if (violationOpt.isPresent()) {
                EvaluatedViolation v = violationOpt.get();
                safe = false;
                violations.add(new AirspaceViolationVm(
                        zone.getId(), zone.getName(), zone.getZoneType().getValue(),
                        v.floor(), v.ceiling(), "local", v.severity(), v.reason(),
                        v.restriction().getValue(), v.zoneReason().getValue(), v.verticalReference().getValue()));
            }
        }

        double effectiveAlt = alt != null ? alt : 0.0;
        for (CachedExternalZone ce : externalSnapshot.grid().queryPoint(lat, lon, CachedExternalZone::orderIndex)) {
            if (effectiveAlt < ce.floor() || effectiveAlt > ce.ceiling()) {
                continue;
            }
            if (ce.bbox() != null && !SpatialCalculationService.isPointInBoundingBox(lat, lon, ce.bbox())) {
                continue;
            }
            OpenaipAirspaceItemVm ext = ce.item();
            boolean insideExternal = ce.polygon() != null
                    ? SpatialCalculationService.isPointInPolygon(lat, lon, ce.polygon())
                    : isPointInPolygon(lat, lon, ext.geometry(), ce.bbox());
            if (insideExternal) {
                String sev = ce.severity();
                if ("critical".equalsIgnoreCase(sev) || "warning".equalsIgnoreCase(sev)) {
                    safe = false;
                }
                violations.add(new AirspaceViolationVm(
                        ext.id(), ext.name(), ext.type() != null ? ext.type().toLowerCase(Locale.ROOT) : "restricted",
                        ce.floor(), ce.ceiling(), "openaip", sev,
                        String.format("Point intersects openAIP %s airspace '%s'", ext.type(), ext.name()),
                        ce.restriction().getValue(), AirspaceReason.AIR_TRAFFIC.getValue(),
                        VerticalReferenceType.AMSL.getValue()));
            }
        }
        return new AirspaceCheckResultVm(safe, violations);
    }

    public AirspaceCheckPathResultVm checkPath(AirspaceCheckPathVm checkPathVm) {
        if (!restrictionPolicy.isEffectiveWindowValid(checkPathVm.windowStart(), checkPathVm.windowEnd())) {
            throw new BadRequestException(MessageCode.INVALID_EFFECTIVE_WINDOW);
        }
        if (checkPathVm.points() == null || checkPathVm.points().isEmpty()) {
            return new AirspaceCheckPathResultVm(true, List.of());
        }
        LocalZonesSnapshot localSnapshot = polygonCache.getActiveLocalZonesSnapshot(
                spatialCalculationService::flattenPolygon, spatialCalculationService::computeBoundingBox);
        ExternalZonesSnapshot externalSnapshot = polygonCache.getExternalAirspacesSnapshot(
                spatialCalculationService::flattenPolygon, spatialCalculationService::computeBoundingBox);
        if (localSnapshot.zones().isEmpty() && externalSnapshot.zones().isEmpty()) {
            return new AirspaceCheckPathResultVm(true, List.of());
        }

        List<AirspacePathConflictVm> violations = (localSnapshot.hasUnflattenedGeometry()
                || externalSnapshot.hasUnflattenedGeometry())
                ? sampledPathEvaluator.evaluate(checkPathVm, localSnapshot, externalSnapshot)
                : analyticalPathEvaluator.evaluate(checkPathVm, localSnapshot, externalSnapshot);
        boolean safe = violations.stream()
                .noneMatch(v -> "critical".equalsIgnoreCase(v.severity()) || "warning".equalsIgnoreCase(v.severity()));
        return new AirspaceCheckPathResultVm(safe, violations);
    }

    public boolean isZoneEffective(AirspaceZone zone, ZonedDateTime now) {
        return restrictionPolicy.isEffectiveAt(
                zone.getEffectiveStart(), zone.getEffectiveEnd(),
                restrictionPolicy.parseSchedule(zone.getSchedule()), now);
    }

    public boolean isZoneEffectiveInWindow(AirspaceZone zone, ZonedDateTime windowStart, ZonedDateTime windowEnd) {
        return restrictionPolicy.isEffectiveInWindow(
                zone.getEffectiveStart(), zone.getEffectiveEnd(),
                restrictionPolicy.parseSchedule(zone.getSchedule()), windowStart, windowEnd, ZonedDateTime.now());
    }

    private boolean isPointInsidePermissiveHubZone(
            Double lat, Double lon, Double alt, LocalZonesSnapshot snapshot, ZonedDateTime checkTime) {
        if (lat == null || lon == null || snapshot.hubZones().isEmpty()) {
            return false;
        }
        double effectiveAlt = alt != null ? alt : 0.0;
        for (CachedLocalZone cz : snapshot.hubZoneGrid().queryPoint(lat, lon, CachedLocalZone::orderIndex)) {
            if (checkTime != null && !restrictionPolicy.isEffectiveAt(
                    cz.zone().getEffectiveStart(), cz.zone().getEffectiveEnd(), cz.parsedSchedule(), checkTime)) {
                continue;
            }
            if ((cz.effectiveFloor() != null && effectiveAlt < cz.effectiveFloor())
                    || (cz.effectiveCeiling() != null && effectiveAlt > cz.effectiveCeiling())) {
                continue;
            }
            if (cz.bbox() != null && !SpatialCalculationService.isPointInBoundingBox(lat, lon, cz.bbox())) {
                continue;
            }
            boolean inside = cz.polygon() != null
                    ? SpatialCalculationService.isPointInPolygon(lat, lon, cz.polygon())
                    : isPointInPolygon(lat, lon, cz.vm().geometry(), cz.bbox());
            if (inside) {
                return true;
            }
        }
        return false;
    }

    private boolean isPointInPolygon(double lat, double lon, GeoJsonPolygonVm geometry, double[] bbox) {
        return bbox != null
                ? spatialCalculationService.isPointInPolygon(lat, lon, geometry, bbox)
                : spatialCalculationService.isPointInPolygon(lat, lon, geometry);
    }
}
