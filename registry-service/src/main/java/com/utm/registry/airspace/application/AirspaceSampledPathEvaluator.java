package com.utm.registry.airspace.application;

import com.utm.registry.airspace.api.viewmodel.check.AirspaceCheckPathVm;
import com.utm.registry.airspace.api.viewmodel.check.AirspaceCheckPointVm;
import com.utm.registry.airspace.api.viewmodel.check.AirspacePathConflictVm;
import com.utm.registry.airspace.api.viewmodel.client.OpenaipFeedClientVm.OpenaipAirspaceItemVm;
import com.utm.registry.airspace.api.viewmodel.zone.GeoJsonPolygonVm;
import com.utm.registry.airspace.domain.engine.Ed269RestrictionPolicy;
import com.utm.registry.airspace.domain.model.AirspaceReason;
import com.utm.registry.airspace.domain.model.AirspaceRestriction;
import com.utm.registry.airspace.domain.model.EvaluatedViolation;
import com.utm.registry.airspace.domain.model.SampledPathPoint;
import com.utm.registry.airspace.domain.model.VerticalReferenceType;
import com.utm.registry.airspace.infrastructure.cache.AirspaceZoneSnapshots.CachedExternalZone;
import com.utm.registry.airspace.infrastructure.cache.AirspaceZoneSnapshots.CachedLocalZone;
import com.utm.registry.airspace.infrastructure.cache.AirspaceZoneSnapshots.ExternalZonesSnapshot;
import com.utm.registry.airspace.infrastructure.cache.AirspaceZoneSnapshots.LocalZonesSnapshot;
import com.utm.registry.airspace.infrastructure.persistence.entity.AirspaceZone;
import org.springframework.stereotype.Component;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

@Component
public class AirspaceSampledPathEvaluator {

    private static final double GROUND_TERMINAL_EXEMPT_RADIUS_M = 120.0;

    private final SpatialCalculationService spatialCalculationService;
    private final Ed269RestrictionPolicy restrictionPolicy;

    public AirspaceSampledPathEvaluator(
            SpatialCalculationService spatialCalculationService,
            Ed269RestrictionPolicy restrictionPolicy) {
        this.spatialCalculationService = spatialCalculationService;
        this.restrictionPolicy = restrictionPolicy;
    }

    public List<AirspacePathConflictVm> evaluate(
            AirspaceCheckPathVm checkPathVm, LocalZonesSnapshot localSnapshot, ExternalZonesSnapshot externalSnapshot) {
        double[] routeBbox = SpatialCalculationService.computePolylineBoundingBox(checkPathVm.points());
        List<CachedLocalZone> effectiveZones = filterEffectiveLocalZones(
                localSnapshot, routeBbox, checkPathVm.windowStart(), checkPathVm.windowEnd());
        List<CachedExternalZone> externalZones = filterExternalZones(externalSnapshot, routeBbox);
        if (effectiveZones.isEmpty() && externalZones.isEmpty()) {
            return List.of();
        }

        List<AirspacePathConflictVm> violations = new ArrayList<>();
        Set<String> reportedPairs = new HashSet<>();
        List<SampledPathPoint> sampledPoints = spatialCalculationService.samplePolyline(
                checkPathVm.points(), checkPathVm.spacingM());

        for (SampledPathPoint pt : sampledPoints) {
            evaluateSampledPoint(pt, checkPathVm.points(), effectiveZones, externalZones, reportedPairs, violations);
        }
        evaluateRawSegments(checkPathVm.points(), effectiveZones, reportedPairs, violations);
        return violations;
    }

    private List<CachedLocalZone> filterEffectiveLocalZones(
            LocalZonesSnapshot localSnapshot, double[] routeBbox, ZonedDateTime windowStart, ZonedDateTime windowEnd) {
        List<CachedLocalZone> result = new ArrayList<>();
        ZonedDateTime now = ZonedDateTime.now();
        for (CachedLocalZone cz : localSnapshot.zones()) {
            if (routeBbox != null && cz.bbox() != null
                    && !SpatialCalculationService.doBoundingBoxesIntersect(routeBbox, cz.bbox())) {
                continue;
            }
            if (restrictionPolicy.isEffectiveInWindow(
                    cz.zone().getEffectiveStart(), cz.zone().getEffectiveEnd(),
                    cz.parsedSchedule(), windowStart, windowEnd, now)) {
                result.add(cz);
            }
        }
        return result;
    }

    private List<CachedExternalZone> filterExternalZones(ExternalZonesSnapshot externalSnapshot, double[] routeBbox) {
        List<CachedExternalZone> result = new ArrayList<>();
        for (CachedExternalZone ce : externalSnapshot.zones()) {
            if (routeBbox != null && ce.bbox() != null
                    && !SpatialCalculationService.doBoundingBoxesIntersect(routeBbox, ce.bbox())) {
                continue;
            }
            result.add(ce);
        }
        return result;
    }

    private void evaluateSampledPoint(
            SampledPathPoint pt, List<AirspaceCheckPointVm> terminalPoints,
            List<CachedLocalZone> effectiveZones, List<CachedExternalZone> externalZones,
            Set<String> reportedPairs, List<AirspacePathConflictVm> violations) {
        Boolean lazyInsideHub = null;
        Boolean lazyNearTerminal = null;

        for (CachedLocalZone cz : effectiveZones) {
            AirspaceZone zone = cz.zone();
            String pairKey = pt.segmentIndex() + ":" + zone.getId();
            if (reportedPairs.contains(pairKey)) continue;
            if (cz.bbox() != null && !SpatialCalculationService.isPointInBoundingBox(pt.lat(), pt.lon(), cz.bbox())) {
                continue;
            }
            if (!isPointInPolygon(pt.lat(), pt.lon(), cz.vm().geometry(), cz.bbox())) {
                continue;
            }
            boolean insideHub = false;
            boolean nearTerminal = false;
            if (restrictionPolicy.isHubCorridorFloorCandidate(cz.policyProfile(), pt.alt())) {
                if (lazyInsideHub == null) {
                    lazyInsideHub = isPointInsidePermissiveHubZone(pt.lat(), pt.lon(), pt.alt(), effectiveZones);
                }
                insideHub = lazyInsideHub;
                if (!insideHub) {
                    if (lazyNearTerminal == null) {
                        lazyNearTerminal = isNearGroundTerminalEndpoint(pt.lat(), pt.lon(), terminalPoints);
                    }
                    nearTerminal = lazyNearTerminal;
                }
            }
            Optional<EvaluatedViolation> violationOpt = restrictionPolicy.evaluateZonePoint(
                    cz.policyProfile(), pt.alt(), insideHub, nearTerminal, true);
            if (violationOpt.isPresent()) {
                EvaluatedViolation v = violationOpt.get();
                reportedPairs.add(pairKey);
                violations.add(new AirspacePathConflictVm(
                        zone.getId(), zone.getName(), zone.getZoneType().getValue(), v.floor(), v.ceiling(),
                        "local", v.severity(), new AirspaceCheckPointVm(pt.lat(), pt.lon(), pt.alt()),
                        pt.segmentIndex(), Math.round(pt.distanceFromStartM() * 100.0) / 100.0,
                        v.reason(), v.restriction().getValue(), v.zoneReason().getValue(),
                        v.verticalReference().getValue()));
            }
        }

        for (CachedExternalZone ce : externalZones) {
            OpenaipAirspaceItemVm ext = ce.item();
            String pairKey = pt.segmentIndex() + ":openaip:" + ext.id();
            if (reportedPairs.contains(pairKey) || pt.alt() < ce.floor() || pt.alt() > ce.ceiling()) continue;
            if (ce.bbox() != null && !SpatialCalculationService.isPointInBoundingBox(pt.lat(), pt.lon(), ce.bbox())) {
                continue;
            }
            if (isPointInPolygon(pt.lat(), pt.lon(), ext.geometry(), ce.bbox())) {
                reportedPairs.add(pairKey);
                violations.add(new AirspacePathConflictVm(
                        ext.id(), ext.name(), ext.type() != null ? ext.type().toLowerCase(Locale.ROOT) : "restricted",
                        ce.floor(), ce.ceiling(), "openaip", ce.severity(),
                        new AirspaceCheckPointVm(pt.lat(), pt.lon(), pt.alt()), pt.segmentIndex(),
                        Math.round(pt.distanceFromStartM() * 100.0) / 100.0,
                        String.format("Trajectory intersects openAIP %s airspace '%s'", ext.type(), ext.name()),
                        ce.restriction().getValue(), AirspaceReason.AIR_TRAFFIC.getValue(),
                        VerticalReferenceType.AMSL.getValue()));
            }
        }
    }

    private void evaluateRawSegments(
            List<AirspaceCheckPointVm> rawPoints, List<CachedLocalZone> effectiveZones,
            Set<String> reportedPairs, List<AirspacePathConflictVm> violations) {
        if (rawPoints == null || rawPoints.size() < 2) {
            return;
        }
        double cumulativeDistance = 0.0;
        for (int seg = 0; seg < rawPoints.size() - 1; seg++) {
            AirspaceCheckPointVm p1 = rawPoints.get(seg);
            AirspaceCheckPointVm p2 = rawPoints.get(seg + 1);
            double segLen = spatialCalculationService.calculateDistanceMeters(p1.lat(), p1.lon(), p2.lat(), p2.lon());
            double[] segBbox = new double[]{
                    Math.min(p1.lat(), p2.lat()), Math.max(p1.lat(), p2.lat()),
                    Math.min(p1.lon(), p2.lon()), Math.max(p1.lon(), p2.lon())};
            for (CachedLocalZone cz : effectiveZones) {
                AirspaceZone zone = cz.zone();
                AirspaceRestriction restriction = cz.effectiveRestriction();
                if (restriction == AirspaceRestriction.NO_RESTRICTION || reportedPairs.contains(seg + ":" + zone.getId())) {
                    continue;
                }
                if (cz.bbox() != null && !SpatialCalculationService.doBoundingBoxesIntersect(segBbox, cz.bbox())) {
                    continue;
                }
                Double floor = cz.effectiveFloor();
                Double ceiling = cz.effectiveCeiling();
                boolean belowFloor = floor != null && floor > 0.0 && Math.max(p1.alt(), p2.alt()) < floor;
                boolean aboveCeiling = ceiling != null && ceiling > 0.0 && Math.min(p1.alt(), p2.alt()) > ceiling;
                if (belowFloor || aboveCeiling) continue;

                boolean intersects = cz.bbox() != null
                        ? spatialCalculationService.doesSegmentIntersectPolygon(
                                p1.lat(), p1.lon(), p2.lat(), p2.lon(), cz.vm().geometry(), cz.bbox())
                        : spatialCalculationService.doesSegmentIntersectPolygon(
                                p1.lat(), p1.lon(), p2.lat(), p2.lon(), cz.vm().geometry());
                if (intersects) {
                    reportedPairs.add(seg + ":" + zone.getId());
                    violations.add(new AirspacePathConflictVm(
                            zone.getId(), zone.getName(), zone.getZoneType().getValue(), floor, ceiling, "local",
                            restrictionPolicy.severityForRestriction(restriction),
                            new AirspaceCheckPointVm((p1.lat() + p2.lat()) / 2.0, (p1.lon() + p2.lon()) / 2.0, (p1.alt() + p2.alt()) / 2.0),
                            seg, Math.round((cumulativeDistance + segLen / 2.0) * 100.0) / 100.0,
                            restrictionPolicy.messageForRestrictedIntersection(restriction, zone.getName(), true),
                            restriction.getValue(), cz.effectiveReason().getValue(), cz.verticalReference().getValue()));
                }
            }
            cumulativeDistance += segLen;
        }
    }

    private boolean isPointInsidePermissiveHubZone(
            double lat, double lon, double alt, List<CachedLocalZone> activeZones) {
        for (CachedLocalZone cz : activeZones) {
            if (!cz.isHubZone()) continue;
            if ((cz.effectiveFloor() != null && alt < cz.effectiveFloor())
                    || (cz.effectiveCeiling() != null && alt > cz.effectiveCeiling())) continue;
            if (cz.bbox() != null && !SpatialCalculationService.isPointInBoundingBox(lat, lon, cz.bbox())) continue;
            boolean inside = cz.polygon() != null
                    ? SpatialCalculationService.isPointInPolygon(lat, lon, cz.polygon())
                    : isPointInPolygon(lat, lon, cz.vm().geometry(), cz.bbox());
            if (inside) return true;
        }
        return false;
    }

    private boolean isNearGroundTerminalEndpoint(double lat, double lon, List<AirspaceCheckPointVm> rawPoints) {
        if (rawPoints == null || rawPoints.size() < 2) return false;
        AirspaceCheckPointVm start = rawPoints.getFirst();
        if (start != null && start.alt() != null && start.alt() <= 2.0
                && spatialCalculationService.calculateDistanceMeters(lat, lon, start.lat(), start.lon()) <= GROUND_TERMINAL_EXEMPT_RADIUS_M) {
            return true;
        }
        AirspaceCheckPointVm end = rawPoints.getLast();
        return end != null && end.alt() != null && end.alt() <= 2.0
                && spatialCalculationService.calculateDistanceMeters(lat, lon, end.lat(), end.lon()) <= GROUND_TERMINAL_EXEMPT_RADIUS_M;
    }

    private boolean isPointInPolygon(double lat, double lon, GeoJsonPolygonVm geometry, double[] bbox) {
        return bbox != null
                ? spatialCalculationService.isPointInPolygon(lat, lon, geometry, bbox)
                : spatialCalculationService.isPointInPolygon(lat, lon, geometry);
    }
}
