package com.utm.registry.airspace.application;

import com.utm.registry.airspace.api.viewmodel.check.AirspaceCheckPathVm;
import com.utm.registry.airspace.api.viewmodel.check.AirspaceCheckPointVm;
import com.utm.registry.airspace.api.viewmodel.check.AirspacePathConflictVm;
import com.utm.registry.airspace.api.viewmodel.client.OpenaipFeedClientVm.OpenaipAirspaceItemVm;
import com.utm.registry.airspace.domain.engine.Ed269RestrictionPolicy;
import com.utm.registry.airspace.domain.model.AirspaceReason;
import com.utm.registry.airspace.domain.model.AirspaceRestriction;
import com.utm.registry.airspace.domain.model.AirspaceZoneType;
import com.utm.registry.airspace.domain.model.EvaluatedViolation;
import com.utm.registry.airspace.domain.model.ParametricInterval;
import com.utm.registry.airspace.domain.model.VerticalReferenceType;
import com.utm.registry.airspace.infrastructure.cache.AirspaceZoneSnapshots.CachedExternalZone;
import com.utm.registry.airspace.infrastructure.cache.AirspaceZoneSnapshots.CachedLocalZone;
import com.utm.registry.airspace.infrastructure.cache.AirspaceZoneSnapshots.ExternalZonesSnapshot;
import com.utm.registry.airspace.infrastructure.cache.AirspaceZoneSnapshots.LocalZonesSnapshot;
import com.utm.registry.airspace.infrastructure.persistence.entity.AirspaceZone;
import org.springframework.stereotype.Component;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Component
public class AirspaceAnalyticalPathEvaluator {

    private static final double GROUND_TERMINAL_EXEMPT_RADIUS_M = 120.0;

    private final SpatialCalculationService spatialCalculationService;
    private final Ed269RestrictionPolicy restrictionPolicy;

    public AirspaceAnalyticalPathEvaluator(
            SpatialCalculationService spatialCalculationService,
            Ed269RestrictionPolicy restrictionPolicy) {
        this.spatialCalculationService = spatialCalculationService;
        this.restrictionPolicy = restrictionPolicy;
    }

    public List<AirspacePathConflictVm> evaluate(
            AirspaceCheckPathVm checkPathVm, LocalZonesSnapshot localSnapshot, ExternalZonesSnapshot externalSnapshot) {
        List<AirspaceCheckPointVm> rawPoints = checkPathVm.points();
        List<AirspacePathConflictVm> violations = new ArrayList<>();
        byte[] effectiveCache = new byte[localSnapshot.zones().size()];
        ZonedDateTime windowStart = checkPathVm.windowStart();
        ZonedDateTime windowEnd = checkPathVm.windowEnd();

        if (rawPoints.size() == 1) {
            checkSinglePoint(rawPoints.getFirst(), localSnapshot, externalSnapshot, effectiveCache,
                    windowStart, windowEnd, violations);
            return violations;
        }
        AirspaceCheckPointVm groundStart = isGroundTerminal(rawPoints.getFirst()) ? rawPoints.getFirst() : null;
        AirspaceCheckPointVm groundEnd = isGroundTerminal(rawPoints.getLast()) ? rawPoints.getLast() : null;
        double cumulativeDistance = 0.0;

        for (int seg = 0; seg < rawPoints.size() - 1; seg++) {
            AirspaceCheckPointVm p1 = rawPoints.get(seg);
            AirspaceCheckPointVm p2 = rawPoints.get(seg + 1);
            if (p1 == null || p2 == null || p1.lat() == null || p1.lon() == null
                    || p2.lat() == null || p2.lon() == null) {
                continue;
            }
            double alt1 = p1.alt() != null ? p1.alt() : 0.0;
            double alt2 = p2.alt() != null ? p2.alt() : 0.0;
            double segLen = spatialCalculationService.calculateDistanceMeters(p1.lat(), p1.lon(), p2.lat(), p2.lon());
            double[] segBbox = new double[]{
                    Math.min(p1.lat(), p2.lat()), Math.max(p1.lat(), p2.lat()),
                    Math.min(p1.lon(), p2.lon()), Math.max(p1.lon(), p2.lon())};
            evaluateLocalSegment(seg, p1.lat(), p1.lon(), alt1, p2.lat(), p2.lon(), alt2, segLen, cumulativeDistance,
                    segBbox, localSnapshot, effectiveCache, windowStart, windowEnd, groundStart, groundEnd, violations);
            evaluateExternalSegment(seg, p1.lat(), p1.lon(), alt1, p2.lat(), p2.lon(), alt2, segLen, cumulativeDistance,
                    segBbox, externalSnapshot, violations);
            cumulativeDistance += segLen;
        }
        return violations;
    }

    private void checkSinglePoint(
            AirspaceCheckPointVm pt, LocalZonesSnapshot localSnapshot, ExternalZonesSnapshot externalSnapshot,
            byte[] effectiveCache, ZonedDateTime windowStart, ZonedDateTime windowEnd,
            List<AirspacePathConflictVm> violations) {
        if (pt == null || pt.lat() == null || pt.lon() == null) return;
        double lat = pt.lat();
        double lon = pt.lon();
        double alt = pt.alt() != null ? pt.alt() : 0.0;
        Boolean lazyInsideHub = null;

        for (CachedLocalZone cz : localSnapshot.allGrid().queryPoint(lat, lon, CachedLocalZone::orderIndex)) {
            if (cz.polygon() == null || !isZoneEffectiveCached(cz, effectiveCache, windowStart, windowEnd)) continue;
            if (!restrictionPolicy.canPointViolateByAltitude(cz.policyProfile(), alt)
                    || !SpatialCalculationService.isPointInPolygon(lat, lon, cz.polygon())) continue;
            boolean insideHub = false;
            if (restrictionPolicy.isHubCorridorFloorCandidate(cz.policyProfile(), alt)) {
                if (lazyInsideHub == null) {
                    lazyInsideHub = isPointInsideHubZone(lat, lon, alt, localSnapshot, effectiveCache, windowStart, windowEnd);
                }
                insideHub = lazyInsideHub;
            }
            Optional<EvaluatedViolation> vOpt = restrictionPolicy.evaluateZonePoint(
                    cz.policyProfile(), alt, insideHub, false, true);
            vOpt.ifPresent(v -> violations.add(toLocalConflict(cz.zone(), v, lat, lon, alt, 0, 0.0)));
        }
        for (CachedExternalZone ce : externalSnapshot.grid().queryPoint(lat, lon, CachedExternalZone::orderIndex)) {
            if (ce.polygon() != null && alt >= ce.floor() && alt <= ce.ceiling()
                    && SpatialCalculationService.isPointInPolygon(lat, lon, ce.polygon())) {
                violations.add(toExternalConflict(ce, lat, lon, alt, 0, 0.0));
            }
        }
    }

    private void evaluateLocalSegment(
            int seg, double lat1, double lon1, double alt1, double lat2, double lon2, double alt2,
            double segLen, double cumulativeDist, double[] segBbox, LocalZonesSnapshot localSnapshot,
            byte[] effectiveCache, ZonedDateTime windowStart, ZonedDateTime windowEnd,
            AirspaceCheckPointVm groundStart, AirspaceCheckPointVm groundEnd, List<AirspacePathConflictVm> violations) {
        for (CachedLocalZone cz : localSnapshot.allGrid().queryBbox(
                segBbox[0], segBbox[1], segBbox[2], segBbox[3], localSnapshot.zones(), CachedLocalZone::orderIndex)) {
            if (cz.polygon() == null || !SpatialCalculationService.doBoundingBoxesIntersect(segBbox, cz.bbox())
                    || !isZoneEffectiveCached(cz, effectiveCache, windowStart, windowEnd)) continue;
            AirspacePathConflictVm conflict = evaluateLocalZoneSegment(
                    cz, seg, lat1, lon1, alt1, lat2, lon2, alt2, segLen, cumulativeDist, segBbox,
                    localSnapshot, effectiveCache, windowStart, windowEnd, groundStart, groundEnd);
            if (conflict != null) violations.add(conflict);
        }
    }

    private void evaluateExternalSegment(
            int seg, double lat1, double lon1, double alt1, double lat2, double lon2, double alt2,
            double segLen, double cumulativeDist, double[] segBbox, ExternalZonesSnapshot externalSnapshot,
            List<AirspacePathConflictVm> violations) {
        for (CachedExternalZone ce : externalSnapshot.grid().queryBbox(
                segBbox[0], segBbox[1], segBbox[2], segBbox[3], externalSnapshot.zones(), CachedExternalZone::orderIndex)) {
            if (ce.polygon() == null || !SpatialCalculationService.doBoundingBoxesIntersect(segBbox, ce.bbox())) continue;
            ParametricInterval altIv = SpatialCalculationService.solveLinearAltitudeInterval(
                    alt1, alt2, ce.floor(), ce.ceiling(), false, false);
            if (altIv == null) continue;
            List<ParametricInterval> hits = SpatialCalculationService.clipSegmentToPolygon(
                    lat1, lon1, lat2, lon2, altIv.start(), altIv.end(), ce.polygon());
            if (!hits.isEmpty()) {
                double t = hits.getFirst().start();
                violations.add(toExternalConflict(ce, lat1 + t * (lat2 - lat1), lon1 + t * (lon2 - lon1),
                        alt1 + t * (alt2 - alt1), seg, Math.round((cumulativeDist + t * segLen) * 100.0) / 100.0));
            }
        }
    }

    private AirspacePathConflictVm evaluateLocalZoneSegment(
            CachedLocalZone cz, int segIndex, double lat1, double lon1, double alt1,
            double lat2, double lon2, double alt2, double segLen, double cumulativeDist, double[] segBbox,
            LocalZonesSnapshot localSnapshot, byte[] effectiveCache, ZonedDateTime windowStart,
            ZonedDateTime windowEnd, AirspaceCheckPointVm groundStart, AirspaceCheckPointVm groundEnd) {
        AirspaceZone zone = cz.zone();
        AirspaceRestriction restriction = cz.effectiveRestriction();
        Double floor = cz.effectiveFloor();
        Double ceiling = cz.effectiveCeiling();
        if (restriction != AirspaceRestriction.NO_RESTRICTION) {
            double lo = (floor != null && floor > 0.0) ? floor : Double.NEGATIVE_INFINITY;
            double hi = (ceiling != null && ceiling > 0.0) ? ceiling : Double.POSITIVE_INFINITY;
            ParametricInterval altIv = SpatialCalculationService.solveLinearAltitudeInterval(alt1, alt2, lo, hi, false, false);
            if (altIv == null) return null;
            List<ParametricInterval> hits = SpatialCalculationService.clipSegmentToPolygon(
                    lat1, lon1, lat2, lon2, altIv.start(), altIv.end(), cz.polygon());
            if (hits.isEmpty()) return null;
            double t = hits.getFirst().start();
            return buildLocalConflict(cz, t, lat1, lon1, alt1, lat2, lon2, alt2, segIndex, cumulativeDist, segLen,
                    restrictionPolicy.severityForRestriction(restriction),
                    restrictionPolicy.messageForRestrictedIntersection(restriction, zone.getName(), false));
        }
        double bestT = Double.POSITIVE_INFINITY;
        String bestMsg = null;
        if (ceiling != null) {
            ParametricInterval iv = SpatialCalculationService.solveLinearAltitudeInterval(
                    alt1, alt2, ceiling, Double.POSITIVE_INFINITY, true, false);
            List<ParametricInterval> hits = iv != null ? SpatialCalculationService.clipSegmentToPolygon(
                    lat1, lon1, lat2, lon2, iv.start(), iv.end(), cz.polygon()) : List.of();
            if (!hits.isEmpty()) {
                bestT = restrictionPolicy.pickStrictViolationT(hits.getFirst(), alt1, alt2, ceiling, true);
                bestMsg = String.format("Trajectory altitude (%.1fm) exceeds ceiling limit (%.1fm) in zone '%s'",
                        alt1 + bestT * (alt2 - alt1), ceiling, zone.getName());
            }
        }
        if (zone.getZoneType() == AirspaceZoneType.HUB_CORRIDOR && floor != null && floor > 0.0) {
            ParametricInterval iv = SpatialCalculationService.solveLinearAltitudeInterval(
                    alt1, alt2, Double.NEGATIVE_INFINITY, floor, false, true);
            List<ParametricInterval> hits = iv != null ? SpatialCalculationService.clipSegmentToPolygon(
                    lat1, lon1, lat2, lon2, iv.start(), iv.end(), cz.polygon()) : List.of();
            if (!hits.isEmpty()) {
                hits = subtractPermissiveHubsAndTerminals(hits, lat1, lon1, alt1, lat2, lon2, alt2, segBbox,
                        localSnapshot, effectiveCache, windowStart, windowEnd, groundStart, groundEnd);
            }
            if (!hits.isEmpty()) {
                double tHit = restrictionPolicy.pickStrictViolationT(hits.getFirst(), alt1, alt2, floor, false);
                if (tHit < bestT) {
                    bestT = tHit;
                    bestMsg = String.format("Trajectory altitude (%.1fm) falls below floor limit (%.1fm) in zone '%s'",
                            alt1 + bestT * (alt2 - alt1), floor, zone.getName());
                }
            }
        }
        return bestMsg == null ? null : buildLocalConflict(
                cz, bestT, lat1, lon1, alt1, lat2, lon2, alt2, segIndex, cumulativeDist, segLen, "warning", bestMsg);
    }

    private List<ParametricInterval> subtractPermissiveHubsAndTerminals(
            List<ParametricInterval> remaining, double lat1, double lon1, double alt1, double lat2, double lon2,
            double alt2, double[] segBbox, LocalZonesSnapshot localSnapshot, byte[] effectiveCache,
            ZonedDateTime windowStart, ZonedDateTime windowEnd, AirspaceCheckPointVm groundStart,
            AirspaceCheckPointVm groundEnd) {
        List<ParametricInterval> cur = remaining;
        if (!localSnapshot.hubZones().isEmpty()) {
            for (CachedLocalZone hz : localSnapshot.hubZoneGrid().queryBbox(
                    segBbox[0], segBbox[1], segBbox[2], segBbox[3], localSnapshot.hubZones(), CachedLocalZone::orderIndex)) {
                if (cur.isEmpty()) return List.of();
                if (hz.polygon() == null || !SpatialCalculationService.doBoundingBoxesIntersect(segBbox, hz.bbox())
                        || !isZoneEffectiveCached(hz, effectiveCache, windowStart, windowEnd)) continue;
                double hLo = hz.effectiveFloor() != null ? hz.effectiveFloor() : Double.NEGATIVE_INFINITY;
                double hHi = hz.effectiveCeiling() != null ? hz.effectiveCeiling() : Double.POSITIVE_INFINITY;
                ParametricInterval hIv = SpatialCalculationService.solveLinearAltitudeInterval(alt1, alt2, hLo, hHi, false, false);
                if (hIv == null) continue;
                List<ParametricInterval> hubHits = SpatialCalculationService.clipSegmentToPolygon(
                        lat1, lon1, lat2, lon2, hIv.start(), hIv.end(), hz.polygon());
                if (!hubHits.isEmpty()) cur = SpatialCalculationService.subtractIntervals(cur, hubHits);
            }
        }
        cur = subtractTerminalCircle(cur, lat1, lon1, lat2, lon2, groundStart);
        return subtractTerminalCircle(cur, lat1, lon1, lat2, lon2, groundEnd);
    }

    private List<ParametricInterval> subtractTerminalCircle(
            List<ParametricInterval> cur, double lat1, double lon1, double lat2, double lon2, AirspaceCheckPointVm term) {
        if (cur.isEmpty() || term == null || term.lat() == null || term.lon() == null) return cur;
        ParametricInterval iv = SpatialCalculationService.solveCircleIntersectionInterval(
                lat1, lon1, lat2, lon2, term.lat(), term.lon(), GROUND_TERMINAL_EXEMPT_RADIUS_M);
        return iv != null ? SpatialCalculationService.subtractIntervals(cur, List.of(iv)) : cur;
    }

    private boolean isPointInsideHubZone(
            double lat, double lon, double alt, LocalZonesSnapshot snapshot, byte[] effectiveCache,
            ZonedDateTime windowStart, ZonedDateTime windowEnd) {
        if (snapshot.hubZones().isEmpty()) return false;
        for (CachedLocalZone cz : snapshot.hubZoneGrid().queryPoint(lat, lon, CachedLocalZone::orderIndex)) {
            if (cz.polygon() == null || !isZoneEffectiveCached(cz, effectiveCache, windowStart, windowEnd)) continue;
            if ((cz.effectiveFloor() != null && alt < cz.effectiveFloor())
                    || (cz.effectiveCeiling() != null && alt > cz.effectiveCeiling())) continue;
            if (SpatialCalculationService.isPointInPolygon(lat, lon, cz.polygon())) return true;
        }
        return false;
    }

    private boolean isZoneEffectiveCached(
            CachedLocalZone cz, byte[] effectiveCache, ZonedDateTime windowStart, ZonedDateTime windowEnd) {
        int idx = cz.orderIndex();
        byte cached = effectiveCache[idx];
        if (cached != 0) return cached == 2;
        boolean effective = restrictionPolicy.isEffectiveInWindow(
                cz.zone().getEffectiveStart(), cz.zone().getEffectiveEnd(),
                cz.parsedSchedule(), windowStart, windowEnd, ZonedDateTime.now());
        effectiveCache[idx] = (byte) (effective ? 2 : 1);
        return effective;
    }

    private static boolean isGroundTerminal(AirspaceCheckPointVm pt) {
        return pt != null && pt.alt() != null && pt.alt() <= 2.0;
    }

    private static AirspacePathConflictVm buildLocalConflict(
            CachedLocalZone cz, double t, double lat1, double lon1, double alt1, double lat2, double lon2, double alt2,
            int seg, double cumDist, double segLen, String severity, String message) {
        AirspaceZone z = cz.zone();
        return new AirspacePathConflictVm(
                z.getId(), z.getName(), z.getZoneType().getValue(), cz.effectiveFloor(), cz.effectiveCeiling(), "local",
                severity, new AirspaceCheckPointVm(lat1 + t * (lat2 - lat1), lon1 + t * (lon2 - lon1), alt1 + t * (alt2 - alt1)),
                seg, Math.round((cumDist + t * segLen) * 100.0) / 100.0, message,
                cz.effectiveRestriction().getValue(), cz.effectiveReason().getValue(), cz.verticalReference().getValue());
    }

    private static AirspacePathConflictVm toLocalConflict(
            AirspaceZone z, EvaluatedViolation v, double lat, double lon, double alt, int seg, double distM) {
        return new AirspacePathConflictVm(
                z.getId(), z.getName(), z.getZoneType().getValue(), v.floor(), v.ceiling(), "local", v.severity(),
                new AirspaceCheckPointVm(lat, lon, alt), seg, distM, v.reason(),
                v.restriction().getValue(), v.zoneReason().getValue(), v.verticalReference().getValue());
    }

    private static AirspacePathConflictVm toExternalConflict(
            CachedExternalZone ce, double lat, double lon, double alt, int seg, double distM) {
        OpenaipAirspaceItemVm ext = ce.item();
        return new AirspacePathConflictVm(
                ext.id(), ext.name(), ext.type() != null ? ext.type().toLowerCase(Locale.ROOT) : "restricted",
                ce.floor(), ce.ceiling(), "openaip", ce.severity(), new AirspaceCheckPointVm(lat, lon, alt), seg, distM,
                String.format("Trajectory intersects openAIP %s airspace '%s'", ext.type(), ext.name()),
                ce.restriction().getValue(), AirspaceReason.AIR_TRAFFIC.getValue(), VerticalReferenceType.AMSL.getValue());
    }
}
