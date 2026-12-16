import { AIRSPACE_ZONE_TYPE, DEFAULT_VERTICAL_REFERENCE, type AirspaceZone } from "@/types";
import {
    evaluateAltitudePenetration,
    isZonePermissive,
    resolveZoneAltitudeBounds,
} from "./altitudeIntersection";
import {
    METERS_PER_DEG_LAT,
    XY_AABB_EPS,
    collectRingIntersections,
    extractOverlappingPolygons,
    isPointInZone,
    projectToLocalMeters,
    type XY,
} from "./segmentPolygonIntersect";

export interface RouteDistanceSegment {
    point: {
        latitude: number;
        longitude: number;
        altitude: number;
    };
    distance: number;
}

export interface AirspaceCrossingBand {
    zoneId: string;
    zoneName: string;
    zoneType: string;
    restriction?: string;
    verticalReference?: string;
    startDistanceM: number;
    endDistanceM: number;
    floorM: number;
    ceilingM: number;
    isPenetrated: boolean;
}

interface ProjectedRoutePoint {
    xy: XY;
    alt: number;
    dist: number;
}

interface RouteSegmentBox {
    prev: ProjectedRoutePoint;
    curr: ProjectedRoutePoint;
    segLen: number;
    minX: number;
    maxX: number;
    minY: number;
    maxY: number;
}

export function computeAirspaceCrossings(
    segments: RouteDistanceSegment[],
    zones: AirspaceZone[]
): AirspaceCrossingBand[] {
    if (!segments || segments.length < 2 || !zones || zones.length === 0) {
        return [];
    }

    const refLat = segments[0].point.latitude;
    const refLng = segments[0].point.longitude;
    const cosLat = Math.cos((refLat * Math.PI) / 180);
    const metersPerDegLng = METERS_PER_DEG_LAT * cosLat;

    let routeMinLat = Number.POSITIVE_INFINITY;
    let routeMaxLat = Number.NEGATIVE_INFINITY;
    let routeMinLng = Number.POSITIVE_INFINITY;
    let routeMaxLng = Number.NEGATIVE_INFINITY;

    const projectedRoute: ProjectedRoutePoint[] = new Array(segments.length);
    for (let i = 0; i < segments.length; i++) {
        const s = segments[i];
        const lat = s.point.latitude;
        const lng = s.point.longitude;
        if (lat < routeMinLat) routeMinLat = lat;
        if (lat > routeMaxLat) routeMaxLat = lat;
        if (lng < routeMinLng) routeMinLng = lng;
        if (lng > routeMaxLng) routeMaxLng = lng;

        projectedRoute[i] = {
            xy: projectToLocalMeters(lat, lng, refLat, refLng, metersPerDegLng),
            alt: s.point.altitude,
            dist: s.distance,
        };
    }

    const totalRouteDist = projectedRoute[projectedRoute.length - 1].dist;
    const routeSegs: RouteSegmentBox[] = [];
    for (let i = 1; i < projectedRoute.length; i++) {
        const prev = projectedRoute[i - 1];
        const curr = projectedRoute[i];
        const segLen = curr.dist - prev.dist;
        if (segLen <= 0.1) continue;
        routeSegs.push({
            prev,
            curr,
            segLen,
            minX: prev.xy.x < curr.xy.x ? prev.xy.x : curr.xy.x,
            maxX: prev.xy.x > curr.xy.x ? prev.xy.x : curr.xy.x,
            minY: prev.xy.y < curr.xy.y ? prev.xy.y : curr.xy.y,
            maxY: prev.xy.y > curr.xy.y ? prev.xy.y : curr.xy.y,
        });
    }

    if (routeSegs.length === 0) return [];

    const bands: AirspaceCrossingBand[] = [];

    for (const zone of zones) {
        const zonePolys = extractOverlappingPolygons(
            zone.geometry,
            routeMinLat,
            routeMaxLat,
            routeMinLng,
            routeMaxLng,
            refLat,
            refLng,
            metersPerDegLng
        );
        if (zonePolys.length === 0) continue;

        let zoneMinX = zonePolys[0].minX;
        let zoneMaxX = zonePolys[0].maxX;
        let zoneMinY = zonePolys[0].minY;
        let zoneMaxY = zonePolys[0].maxY;
        for (let p = 1; p < zonePolys.length; p++) {
            const poly = zonePolys[p];
            if (poly.minX < zoneMinX) zoneMinX = poly.minX;
            if (poly.maxX > zoneMaxX) zoneMaxX = poly.maxX;
            if (poly.minY < zoneMinY) zoneMinY = poly.minY;
            if (poly.maxY > zoneMaxY) zoneMaxY = poly.maxY;
        }

        const { floorM, ceilingM } = resolveZoneAltitudeBounds(
            zone.altitudeFloor,
            zone.altitudeCeiling
        );
        const zoneType = zone.zoneType ?? AIRSPACE_ZONE_TYPE.WARNING;
        const restriction = zone.restriction;
        const verticalReference = zone.verticalReference ?? DEFAULT_VERTICAL_REFERENCE;
        const zoneName = (zone.name || zone.code || "Airspace Zone").trim();
        const isPermissiveZone = isZonePermissive(zoneType, restriction);
        const isHubCorridorWithFloor =
            zoneType.toLowerCase() === AIRSPACE_ZONE_TYPE.HUB_CORRIDOR && floorM > 0;

        let openBand: AirspaceCrossingBand | null = null;
        let prevInside: boolean | null = null;

        const recordInsideSubSegment = (seg: RouteSegmentBox, t0: number, t1: number): void => {
            const startD = seg.prev.dist + seg.segLen * t0;
            const endD = seg.prev.dist + seg.segLen * t1;
            const alt0 = seg.prev.alt + (seg.curr.alt - seg.prev.alt) * t0;
            const alt1 = seg.prev.alt + (seg.curr.alt - seg.prev.alt) * t1;
            const penetrated = evaluateAltitudePenetration({
                alt0,
                alt1,
                floorM,
                ceilingM,
                isPermissiveZone,
                isHubCorridorWithFloor,
                startD,
                endD,
                totalRouteDist,
            });

            if (openBand && Math.abs(openBand.endDistanceM - startD) <= 2) {
                openBand.endDistanceM = endD;
                openBand.isPenetrated = openBand.isPenetrated || penetrated;
            } else {
                if (openBand) bands.push(openBand);
                openBand = {
                    zoneId: zone.id,
                    zoneName,
                    zoneType,
                    restriction,
                    verticalReference,
                    startDistanceM: startD,
                    endDistanceM: endD,
                    floorM,
                    ceilingM,
                    isPenetrated: penetrated,
                };
            }
        };

        for (let i = 0; i < routeSegs.length; i++) {
            const seg = routeSegs[i];
            if (
                seg.maxX < zoneMinX - XY_AABB_EPS ||
                seg.minX > zoneMaxX + XY_AABB_EPS ||
                seg.maxY < zoneMinY - XY_AABB_EPS ||
                seg.minY > zoneMaxY + XY_AABB_EPS
            ) {
                prevInside = false;
                continue;
            }

            const tParams: number[] = [0, 1];
            for (let p = 0; p < zonePolys.length; p++) {
                const poly = zonePolys[p];
                if (
                    seg.maxX < poly.minX - XY_AABB_EPS ||
                    seg.minX > poly.maxX + XY_AABB_EPS ||
                    seg.maxY < poly.minY - XY_AABB_EPS ||
                    seg.minY > poly.maxY + XY_AABB_EPS
                ) {
                    continue;
                }
                collectRingIntersections(
                    seg.prev.xy,
                    seg.curr.xy,
                    seg.minX,
                    seg.maxX,
                    seg.minY,
                    seg.maxY,
                    poly.outer.ring,
                    tParams
                );
                for (let h = 0; h < poly.holes.length; h++) {
                    const hole = poly.holes[h];
                    if (
                        seg.maxX < hole.minX - XY_AABB_EPS ||
                        seg.minX > hole.maxX + XY_AABB_EPS ||
                        seg.maxY < hole.minY - XY_AABB_EPS ||
                        seg.minY > hole.maxY + XY_AABB_EPS
                    ) {
                        continue;
                    }
                    collectRingIntersections(
                        seg.prev.xy,
                        seg.curr.xy,
                        seg.minX,
                        seg.maxX,
                        seg.minY,
                        seg.maxY,
                        hole.ring,
                        tParams
                    );
                }
            }

            if (tParams.length === 2) {
                if (prevInside === null) {
                    const midXY: XY = {
                        x: (seg.prev.xy.x + seg.curr.xy.x) * 0.5,
                        y: (seg.prev.xy.y + seg.curr.xy.y) * 0.5,
                    };
                    prevInside = isPointInZone(midXY, zonePolys);
                }
                if (prevInside) {
                    recordInsideSubSegment(seg, 0, 1);
                }
                continue;
            }

            let maxHitT = -1;
            for (let k = 2; k < tParams.length; k++) {
                if (tParams[k] > maxHitT) maxHitT = tParams[k];
            }

            tParams.sort((a, b) => a - b);
            const uniqueT: number[] = [tParams[0]];
            for (let k = 1; k < tParams.length; k++) {
                if (tParams[k] - uniqueT[uniqueT.length - 1] > 1e-4) {
                    uniqueT.push(tParams[k]);
                }
            }

            let lastSubInside = false;
            for (let k = 0; k < uniqueT.length - 1; k++) {
                const t0 = uniqueT[k];
                const t1 = uniqueT[k + 1];
                const tMid = (t0 + t1) * 0.5;
                const midXY: XY = {
                    x: seg.prev.xy.x + (seg.curr.xy.x - seg.prev.xy.x) * tMid,
                    y: seg.prev.xy.y + (seg.curr.xy.y - seg.prev.xy.y) * tMid,
                };

                lastSubInside = isPointInZone(midXY, zonePolys);
                if (lastSubInside) {
                    recordInsideSubSegment(seg, t0, t1);
                }
            }

            // Reset parity when a segment terminates on an edge so the next segment re-evaluates.
            prevInside = maxHitT >= 1 - 1e-4 ? null : lastSubInside;
        }

        if (openBand) {
            bands.push(openBand);
        }
    }

    return bands;
}
