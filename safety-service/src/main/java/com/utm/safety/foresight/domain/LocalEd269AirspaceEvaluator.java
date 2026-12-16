package com.utm.safety.foresight.domain;

import com.utm.safety.foresight.domain.Ed269ScheduleEvaluator.ParsedSchedule;
import com.utm.safety.foresight.domain.Wgs84PolygonGeometry.FlattenedPolygon;
import com.utm.safety.foresight.domain.Wgs84PolygonGeometry.ParametricInterval;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.RestrictedZone;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class LocalEd269AirspaceEvaluator {

    private static final double GROUND_TERMINAL_EXEMPT_RADIUS_M = 120.0;

    public enum Restriction {
        PROHIBITED,
        REQ_AUTHORISATION,
        CONDITIONAL,
        NO_RESTRICTION
    }

    public record PathPoint3D(double lat, double lon, double alt) {
    }

    public record LocalViolation(
            String zoneId,
            String zoneType,
            String restriction,
            String verticalReference,
            String severity,
            int segmentIndex,
            double lat,
            double lon,
            double alt) {
    }

    public record LocalPathCheckResult(
            boolean safe,
            boolean hasUnflattenedGeometry,
            List<LocalViolation> violations) {
    }

    public record CompiledZone(
            int orderIndex,
            String id,
            String normalizedZoneType,
            Restriction restriction,
            String verticalReference,
            Double effectiveFloor,
            Double effectiveCeiling,
            ZonedDateTime effectiveStart,
            ZonedDateTime effectiveEnd,
            ParsedSchedule schedule,
            FlattenedPolygon polygon,
            boolean hubZone,
            boolean hubCorridor) {
    }

    public record CompiledSnapshot(
            List<CompiledZone> zones,
            List<CompiledZone> hubZones,
            boolean hasUnflattenedGeometry,
            double minLat,
            double maxLat,
            double minLon,
            double maxLon) {
        public static final CompiledSnapshot EMPTY = new CompiledSnapshot(
                List.of(), List.of(), false,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY);
    }

    public CompiledSnapshot compile(List<RestrictedZone> activeZones) {
        if (activeZones == null || activeZones.isEmpty()) {
            return CompiledSnapshot.EMPTY;
        }
        List<CompiledZone> zones = new ArrayList<>(activeZones.size());
        List<CompiledZone> hubs = new ArrayList<>();
        boolean hasUnflattened = false;
        double minLat = Double.POSITIVE_INFINITY;
        double maxLat = Double.NEGATIVE_INFINITY;
        double minLon = Double.POSITIVE_INFINITY;
        double maxLon = Double.NEGATIVE_INFINITY;

        for (RestrictedZone zone : activeZones) {
            if (zone == null) continue;
            if (zone.status() != null && !zone.status().isBlank()
                    && !"active".equalsIgnoreCase(zone.status().trim())) {
                continue;
            }
            FlattenedPolygon polygon = Wgs84PolygonGeometry.flattenPolygon(zone.rings());
            if (polygon == null) {
                if (Wgs84PolygonGeometry.hasRawPolygonCoordinates(zone.rings())) {
                    hasUnflattened = true;
                }
                continue;
            }
            String normType = Ed269ZonePolicy.normalizeZoneType(zone.zoneType());
            Restriction restriction = Ed269ZonePolicy.resolveEffectiveRestriction(zone.restriction(), normType, zone.rules());
            String verticalRef = Ed269ZonePolicy.resolveVerticalReference(zone.verticalReference());
            Double effFloor = Ed269ZonePolicy.resolveEffectiveFloor(zone.altitudeFloor(), zone.rules());
            Double effCeiling = Ed269ZonePolicy.resolveEffectiveCeiling(zone.altitudeCeiling(), zone.rules());
            ParsedSchedule schedule = Ed269ScheduleEvaluator.parseSchedule(zone.schedule());
            boolean hubZone = "hub_zone".equals(normType);
            boolean hubCorridor = "hub_corridor".equals(normType);

            CompiledZone compiled = new CompiledZone(
                    zones.size(), zone.id(), normType, restriction, verticalRef,
                    effFloor, effCeiling, zone.effectiveStart(), zone.effectiveEnd(),
                    schedule, polygon, hubZone, hubCorridor);
            zones.add(compiled);
            if (hubZone) hubs.add(compiled);
            double[] bbox = polygon.bbox();
            if (bbox[0] < minLat) minLat = bbox[0];
            if (bbox[1] > maxLat) maxLat = bbox[1];
            if (bbox[2] < minLon) minLon = bbox[2];
            if (bbox[3] > maxLon) maxLon = bbox[3];
        }
        return new CompiledSnapshot(
                List.copyOf(zones),
                hubs.isEmpty() ? List.of() : List.copyOf(hubs),
                hasUnflattened, minLat, maxLat, minLon, maxLon);
    }

    public LocalPathCheckResult evaluatePath(
            CompiledSnapshot snapshot,
            List<PathPoint3D> points,
            ZonedDateTime windowStart,
            ZonedDateTime windowEnd,
            ZonedDateTime fallbackNow,
            boolean stopAtFirstBlocking) {
        if (snapshot == null || points == null || points.isEmpty()) {
            return new LocalPathCheckResult(true, snapshot != null && snapshot.hasUnflattenedGeometry(), List.of());
        }
        if (snapshot.hasUnflattenedGeometry()) {
            return new LocalPathCheckResult(true, true, List.of());
        }
        if (snapshot.zones().isEmpty()) {
            return new LocalPathCheckResult(true, false, List.of());
        }
        byte[] effectiveCache = new byte[snapshot.zones().size()];
        List<LocalViolation> violations = null;

        if (points.size() == 1) {
            PathPoint3D pt = points.getFirst();
            if (pt != null) {
                violations = evaluateSinglePoint(
                        pt, snapshot, effectiveCache, windowStart, windowEnd, fallbackNow, stopAtFirstBlocking);
            }
            return toResult(violations);
        }

        PathPoint3D groundStart = isGroundTerminal(points.getFirst()) ? points.getFirst() : null;
        PathPoint3D groundEnd = isGroundTerminal(points.getLast()) ? points.getLast() : null;

        for (int seg = 0; seg < points.size() - 1; seg++) {
            PathPoint3D p1 = points.get(seg);
            PathPoint3D p2 = points.get(seg + 1);
            if (p1 == null || p2 == null) continue;
            double sMinLat = Math.min(p1.lat(), p2.lat());
            double sMaxLat = Math.max(p1.lat(), p2.lat());
            double sMinLon = Math.min(p1.lon(), p2.lon());
            double sMaxLon = Math.max(p1.lon(), p2.lon());
            if (sMaxLat < snapshot.minLat() || sMinLat > snapshot.maxLat()
                    || sMaxLon < snapshot.minLon() || sMinLon > snapshot.maxLon()) {
                continue;
            }
            for (CompiledZone cz : snapshot.zones()) {
                if (!Wgs84PolygonGeometry.doBoundingBoxesIntersect(sMinLat, sMaxLat, sMinLon, sMaxLon, cz.polygon().bbox())
                        || !isZoneEffectiveCached(cz, effectiveCache, windowStart, windowEnd, fallbackNow)) {
                    continue;
                }
                LocalViolation v = evaluateZoneSegment(
                        cz, seg, p1.lat(), p1.lon(), p1.alt(), p2.lat(), p2.lon(), p2.alt(),
                        sMinLat, sMaxLat, sMinLon, sMaxLon, snapshot, effectiveCache,
                        windowStart, windowEnd, fallbackNow, groundStart, groundEnd);
                if (v != null) {
                    if (violations == null) violations = new ArrayList<>(4);
                    violations.add(v);
                    if (stopAtFirstBlocking && Ed269ZonePolicy.isBlockingSeverity(v.severity())) {
                        return new LocalPathCheckResult(false, false, violations);
                    }
                }
            }
        }
        return toResult(violations);
    }

    private List<LocalViolation> evaluateSinglePoint(
            PathPoint3D pt, CompiledSnapshot snapshot, byte[] effectiveCache,
            ZonedDateTime windowStart, ZonedDateTime windowEnd, ZonedDateTime fallbackNow,
            boolean stopAtFirstBlocking) {
        double lat = pt.lat();
        double lon = pt.lon();
        double alt = pt.alt();
        if (lat < snapshot.minLat() || lat > snapshot.maxLat()
                || lon < snapshot.minLon() || lon > snapshot.maxLon()) {
            return null;
        }
        Boolean lazyInsideHub = null;
        List<LocalViolation> violations = null;
        for (CompiledZone cz : snapshot.zones()) {
            if (!isZoneEffectiveCached(cz, effectiveCache, windowStart, windowEnd, fallbackNow)) continue;
            if (!Ed269ZonePolicy.canPointViolateByAltitude(cz, alt)
                    || !Wgs84PolygonGeometry.isPointInPolygon(lat, lon, cz.polygon())) {
                continue;
            }
            boolean insideHub = false;
            if (Ed269ZonePolicy.isHubCorridorFloorCandidate(cz, alt)) {
                if (lazyInsideHub == null) {
                    lazyInsideHub = isPointInsideHubZone(
                            lat, lon, alt, snapshot, effectiveCache, windowStart, windowEnd, fallbackNow);
                }
                insideHub = lazyInsideHub;
            }
            String severity = Ed269ZonePolicy.evaluatePointSeverity(cz, alt, insideHub);
            if (severity != null) {
                if (violations == null) violations = new ArrayList<>(4);
                violations.add(new LocalViolation(
                        cz.id(), cz.normalizedZoneType(), cz.restriction().name().toLowerCase(Locale.ROOT),
                        cz.verticalReference(), severity, 0, lat, lon, alt));
                if (stopAtFirstBlocking && Ed269ZonePolicy.isBlockingSeverity(severity)) {
                    return violations;
                }
            }
        }
        return violations;
    }

    private LocalViolation evaluateZoneSegment(
            CompiledZone cz, int segIndex,
            double lat1, double lon1, double alt1, double lat2, double lon2, double alt2,
            double sMinLat, double sMaxLat, double sMinLon, double sMaxLon,
            CompiledSnapshot snapshot, byte[] effectiveCache,
            ZonedDateTime windowStart, ZonedDateTime windowEnd, ZonedDateTime fallbackNow,
            PathPoint3D groundStart, PathPoint3D groundEnd) {
        Restriction restriction = cz.restriction();
        Double floor = cz.effectiveFloor();
        Double ceiling = cz.effectiveCeiling();
        if (restriction != Restriction.NO_RESTRICTION) {
            double lo = (floor != null && floor > 0.0) ? floor : Double.NEGATIVE_INFINITY;
            double hi = (ceiling != null && ceiling > 0.0) ? ceiling : Double.POSITIVE_INFINITY;
            ParametricInterval altIv = Wgs84PolygonGeometry.solveLinearAltitudeInterval(alt1, alt2, lo, hi, false, false);
            if (altIv == null) return null;
            List<ParametricInterval> hits = Wgs84PolygonGeometry.clipSegmentToPolygon(
                    lat1, lon1, lat2, lon2, altIv.start(), altIv.end(), cz.polygon());
            if (hits.isEmpty()) return null;
            double t = hits.getFirst().start();
            String severity = restriction == Restriction.PROHIBITED ? "critical" : "warning";
            return new LocalViolation(
                    cz.id(), cz.normalizedZoneType(), restriction.name().toLowerCase(Locale.ROOT),
                    cz.verticalReference(), severity, segIndex,
                    lat1 + t * (lat2 - lat1), lon1 + t * (lon2 - lon1), alt1 + t * (alt2 - alt1));
        }
        double bestT = Double.POSITIVE_INFINITY;
        if (ceiling != null) {
            ParametricInterval iv = Wgs84PolygonGeometry.solveLinearAltitudeInterval(
                    alt1, alt2, ceiling, Double.POSITIVE_INFINITY, true, false);
            List<ParametricInterval> hits = iv != null ? Wgs84PolygonGeometry.clipSegmentToPolygon(
                    lat1, lon1, lat2, lon2, iv.start(), iv.end(), cz.polygon()) : List.of();
            if (!hits.isEmpty()) {
                bestT = Ed269ZonePolicy.pickStrictViolationT(hits.getFirst(), alt1, alt2, ceiling, true);
            }
        }
        if (cz.hubCorridor() && floor != null && floor > 0.0) {
            ParametricInterval iv = Wgs84PolygonGeometry.solveLinearAltitudeInterval(
                    alt1, alt2, Double.NEGATIVE_INFINITY, floor, false, true);
            List<ParametricInterval> hits = iv != null ? Wgs84PolygonGeometry.clipSegmentToPolygon(
                    lat1, lon1, lat2, lon2, iv.start(), iv.end(), cz.polygon()) : List.of();
            if (!hits.isEmpty()) {
                hits = subtractPermissiveHubsAndTerminals(hits, lat1, lon1, alt1, lat2, lon2, alt2,
                        sMinLat, sMaxLat, sMinLon, sMaxLon, snapshot, effectiveCache,
                        windowStart, windowEnd, fallbackNow, groundStart, groundEnd);
            }
            if (!hits.isEmpty()) {
                double tHit = Ed269ZonePolicy.pickStrictViolationT(hits.getFirst(), alt1, alt2, floor, false);
                if (tHit < bestT) bestT = tHit;
            }
        }
        if (!Double.isFinite(bestT)) return null;
        return new LocalViolation(
                cz.id(), cz.normalizedZoneType(), "no_restriction",
                cz.verticalReference(), "warning", segIndex,
                lat1 + bestT * (lat2 - lat1), lon1 + bestT * (lon2 - lon1), alt1 + bestT * (alt2 - alt1));
    }

    private List<ParametricInterval> subtractPermissiveHubsAndTerminals(
            List<ParametricInterval> remaining, double lat1, double lon1, double alt1,
            double lat2, double lon2, double alt2,
            double sMinLat, double sMaxLat, double sMinLon, double sMaxLon,
            CompiledSnapshot snapshot, byte[] effectiveCache,
            ZonedDateTime windowStart, ZonedDateTime windowEnd, ZonedDateTime fallbackNow,
            PathPoint3D groundStart, PathPoint3D groundEnd) {
        List<ParametricInterval> cur = remaining;
        if (!snapshot.hubZones().isEmpty()) {
            for (CompiledZone hz : snapshot.hubZones()) {
                if (cur.isEmpty()) return List.of();
                if (!Wgs84PolygonGeometry.doBoundingBoxesIntersect(sMinLat, sMaxLat, sMinLon, sMaxLon, hz.polygon().bbox())
                        || !isZoneEffectiveCached(hz, effectiveCache, windowStart, windowEnd, fallbackNow)) {
                    continue;
                }
                double hLo = hz.effectiveFloor() != null ? hz.effectiveFloor() : Double.NEGATIVE_INFINITY;
                double hHi = hz.effectiveCeiling() != null ? hz.effectiveCeiling() : Double.POSITIVE_INFINITY;
                ParametricInterval hIv = Wgs84PolygonGeometry.solveLinearAltitudeInterval(alt1, alt2, hLo, hHi, false, false);
                if (hIv == null) continue;
                List<ParametricInterval> hubHits = Wgs84PolygonGeometry.clipSegmentToPolygon(
                        lat1, lon1, lat2, lon2, hIv.start(), hIv.end(), hz.polygon());
                if (!hubHits.isEmpty()) cur = Wgs84PolygonGeometry.subtractIntervals(cur, hubHits);
            }
        }
        cur = subtractTerminalCircle(cur, lat1, lon1, lat2, lon2, groundStart);
        return subtractTerminalCircle(cur, lat1, lon1, lat2, lon2, groundEnd);
    }

    private static List<ParametricInterval> subtractTerminalCircle(
            List<ParametricInterval> cur, double lat1, double lon1, double lat2, double lon2, PathPoint3D term) {
        if (cur.isEmpty() || term == null) return cur;
        ParametricInterval iv = Wgs84PolygonGeometry.solveCircleIntersectionInterval(
                lat1, lon1, lat2, lon2, term.lat(), term.lon(), GROUND_TERMINAL_EXEMPT_RADIUS_M);
        return iv != null ? Wgs84PolygonGeometry.subtractIntervals(cur, List.of(iv)) : cur;
    }

    private static boolean isPointInsideHubZone(
            double lat, double lon, double alt, CompiledSnapshot snapshot, byte[] effectiveCache,
            ZonedDateTime windowStart, ZonedDateTime windowEnd, ZonedDateTime fallbackNow) {
        for (CompiledZone cz : snapshot.hubZones()) {
            if (!isZoneEffectiveCached(cz, effectiveCache, windowStart, windowEnd, fallbackNow)) continue;
            if ((cz.effectiveFloor() != null && alt < cz.effectiveFloor())
                    || (cz.effectiveCeiling() != null && alt > cz.effectiveCeiling())) continue;
            if (Wgs84PolygonGeometry.isPointInPolygon(lat, lon, cz.polygon())) return true;
        }
        return false;
    }

    private static boolean isZoneEffectiveCached(
            CompiledZone cz, byte[] effectiveCache,
            ZonedDateTime windowStart, ZonedDateTime windowEnd, ZonedDateTime fallbackNow) {
        int idx = cz.orderIndex();
        byte cached = effectiveCache[idx];
        if (cached != 0) return cached == 2;
        boolean effective = Ed269ScheduleEvaluator.isEffectiveInWindow(
                cz.effectiveStart(), cz.effectiveEnd(), cz.schedule(), windowStart, windowEnd, fallbackNow);
        effectiveCache[idx] = (byte) (effective ? 2 : 1);
        return effective;
    }

    private static LocalPathCheckResult toResult(List<LocalViolation> violations) {
        if (violations == null || violations.isEmpty()) {
            return new LocalPathCheckResult(true, false, List.of());
        }
        boolean safe = true;
        for (LocalViolation v : violations) {
            if (Ed269ZonePolicy.isBlockingSeverity(v.severity())) {
                safe = false;
                break;
            }
        }
        return new LocalPathCheckResult(safe, false, violations);
    }

    private static boolean isGroundTerminal(PathPoint3D pt) {
        return pt != null && pt.alt() <= 2.0;
    }
}
