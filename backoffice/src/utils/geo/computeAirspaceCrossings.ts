import {
    AIRSPACE_RESTRICTION,
    AIRSPACE_ZONE_TYPE,
    DEFAULT_VERTICAL_REFERENCE,
    type AirspaceZone,
} from "@/types";

interface RouteDistanceSegment {
    point: {
        latitude: number;
        longitude: number;
        altitude: number;
    };
    distance: number;
}

interface AirspaceCrossingBand {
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

interface XY {
    x: number;
    y: number;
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

interface ProjectedRing {
    ring: XY[];
    minX: number;
    maxX: number;
    minY: number;
    maxY: number;
}

interface ProjectedPolygon {
    outer: ProjectedRing;
    holes: ProjectedRing[];
    minX: number;
    maxX: number;
    minY: number;
    maxY: number;
}

const METERS_PER_DEG_LAT = 111320;
const LAT_LNG_AABB_EPS = 1e-6;
const XY_AABB_EPS = 1e-3;

function projectToLocalMeters(
    lat: number,
    lng: number,
    refLat: number,
    refLng: number,
    metersPerDegLng: number
): XY {
    return {
        x: (lng - refLng) * metersPerDegLng,
        y: (lat - refLat) * METERS_PER_DEG_LAT,
    };
}

function isPointInPolygon(pt: XY, ring: readonly XY[]): boolean {
    let inside = false;
    for (let i = 0, j = ring.length - 1; i < ring.length; j = i++) {
        const xi = ring[i].x;
        const yi = ring[i].y;
        const xj = ring[j].x;
        const yj = ring[j].y;

        const intersect =
            yi > pt.y !== yj > pt.y && pt.x < ((xj - xi) * (pt.y - yi)) / (yj - yi) + xi;
        if (intersect) inside = !inside;
    }
    return inside;
}

function isPointInZone(pt: XY, polys: readonly ProjectedPolygon[]): boolean {
    for (let p = 0; p < polys.length; p++) {
        const poly = polys[p];
        if (pt.x < poly.minX || pt.x > poly.maxX || pt.y < poly.minY || pt.y > poly.maxY) {
            continue;
        }
        if (!isPointInPolygon(pt, poly.outer.ring)) {
            continue;
        }
        let inHole = false;
        for (let h = 0; h < poly.holes.length; h++) {
            const hole = poly.holes[h];
            if (
                pt.x >= hole.minX &&
                pt.x <= hole.maxX &&
                pt.y >= hole.minY &&
                pt.y <= hole.maxY &&
                isPointInPolygon(pt, hole.ring)
            ) {
                inHole = true;
                break;
            }
        }
        if (!inHole) return true;
    }
    return false;
}

function segmentIntersectionT(p1: XY, p2: XY, q1: XY, q2: XY): number | null {
    const rX = p2.x - p1.x;
    const rY = p2.y - p1.y;
    const sX = q2.x - q1.x;
    const sY = q2.y - q1.y;

    const denom = rX * sY - rY * sX;
    if (Math.abs(denom) < 1e-9) return null;

    const qpX = q1.x - p1.x;
    const qpY = q1.y - p1.y;

    const t = (qpX * sY - qpY * sX) / denom;
    const u = (qpX * rY - qpY * rX) / denom;

    if (t >= -1e-6 && t <= 1 + 1e-6 && u >= -1e-6 && u <= 1 + 1e-6) {
        return Math.min(1, Math.max(0, t));
    }
    return null;
}

function collectRingIntersections(
    p1: XY,
    p2: XY,
    segMinX: number,
    segMaxX: number,
    segMinY: number,
    segMaxY: number,
    ring: readonly XY[],
    tParams: number[]
): void {
    const len = ring.length;
    for (let e = 0; e < len; e++) {
        const q1 = ring[e];
        const q2 = ring[(e + 1) % len];
        const eMinX = q1.x < q2.x ? q1.x : q2.x;
        const eMaxX = q1.x > q2.x ? q1.x : q2.x;
        if (eMaxX < segMinX - XY_AABB_EPS || eMinX > segMaxX + XY_AABB_EPS) continue;
        const eMinY = q1.y < q2.y ? q1.y : q2.y;
        const eMaxY = q1.y > q2.y ? q1.y : q2.y;
        if (eMaxY < segMinY - XY_AABB_EPS || eMinY > segMaxY + XY_AABB_EPS) continue;

        const hitT = segmentIntersectionT(p1, p2, q1, q2);
        if (hitT !== null) {
            tParams.push(hitT);
        }
    }
}

function projectRing(
    rawRing: unknown,
    refLat: number,
    refLng: number,
    metersPerDegLng: number
): ProjectedRing | null {
    if (!Array.isArray(rawRing) || rawRing.length < 3) return null;

    const ring: XY[] = [];
    let minX = Number.POSITIVE_INFINITY;
    let maxX = Number.NEGATIVE_INFINITY;
    let minY = Number.POSITIVE_INFINITY;
    let maxY = Number.NEGATIVE_INFINITY;

    for (let i = 0; i < rawRing.length; i++) {
        const coord = rawRing[i];
        if (Array.isArray(coord) && coord.length >= 2) {
            const lng = Number(coord[0]);
            const lat = Number(coord[1]);
            if (Number.isFinite(lat) && Number.isFinite(lng)) {
                const xy = projectToLocalMeters(lat, lng, refLat, refLng, metersPerDegLng);
                ring.push(xy);
                if (xy.x < minX) minX = xy.x;
                if (xy.x > maxX) maxX = xy.x;
                if (xy.y < minY) minY = xy.y;
                if (xy.y > maxY) maxY = xy.y;
            }
        }
    }

    if (
        ring.length > 1 &&
        Math.hypot(ring[0].x - ring[ring.length - 1].x, ring[0].y - ring[ring.length - 1].y) < 0.05
    ) {
        ring.pop();
    }
    if (ring.length < 3) return null;

    return { ring, minX, maxX, minY, maxY };
}

function extractOverlappingPolygons(
    geometry: AirspaceZone["geometry"],
    routeMinLat: number,
    routeMaxLat: number,
    routeMinLng: number,
    routeMaxLng: number,
    refLat: number,
    refLng: number,
    metersPerDegLng: number
): ProjectedPolygon[] {
    const rawCoords = geometry?.coordinates;
    if (!Array.isArray(rawCoords) || rawCoords.length === 0) return [];

    const isMultiPolygon = geometry?.type?.toLowerCase() === "multipolygon";
    const rawPolygons: unknown[] = isMultiPolygon ? rawCoords : [rawCoords];
    const polys: ProjectedPolygon[] = [];

    for (let p = 0; p < rawPolygons.length; p++) {
        const rawPoly = rawPolygons[p];
        if (!Array.isArray(rawPoly) || rawPoly.length === 0) continue;
        const rawOuter = rawPoly[0];
        if (!Array.isArray(rawOuter) || rawOuter.length < 3) continue;

        let polyMinLat = Number.POSITIVE_INFINITY;
        let polyMaxLat = Number.NEGATIVE_INFINITY;
        let polyMinLng = Number.POSITIVE_INFINITY;
        let polyMaxLng = Number.NEGATIVE_INFINITY;
        let validCount = 0;

        for (let i = 0; i < rawOuter.length; i++) {
            const coord = rawOuter[i];
            if (Array.isArray(coord) && coord.length >= 2) {
                const lng = Number(coord[0]);
                const lat = Number(coord[1]);
                if (Number.isFinite(lat) && Number.isFinite(lng)) {
                    validCount++;
                    if (lat < polyMinLat) polyMinLat = lat;
                    if (lat > polyMaxLat) polyMaxLat = lat;
                    if (lng < polyMinLng) polyMinLng = lng;
                    if (lng > polyMaxLng) polyMaxLng = lng;
                }
            }
        }

        if (
            validCount < 3 ||
            polyMaxLat < routeMinLat - LAT_LNG_AABB_EPS ||
            polyMinLat > routeMaxLat + LAT_LNG_AABB_EPS ||
            polyMaxLng < routeMinLng - LAT_LNG_AABB_EPS ||
            polyMinLng > routeMaxLng + LAT_LNG_AABB_EPS
        ) {
            continue;
        }

        const outer = projectRing(rawOuter, refLat, refLng, metersPerDegLng);
        if (!outer) continue;

        const holes: ProjectedRing[] = [];
        for (let h = 1; h < rawPoly.length; h++) {
            const hole = projectRing(rawPoly[h], refLat, refLng, metersPerDegLng);
            if (hole) holes.push(hole);
        }

        polys.push({
            outer,
            holes,
            minX: outer.minX,
            maxX: outer.maxX,
            minY: outer.minY,
            maxY: outer.maxY,
        });
    }

    return polys;
}

function doesSegmentOverlapAltitudeBand(
    altA: number,
    altB: number,
    floorM: number,
    ceilingM: number
): boolean {
    const minSegAlt = Math.min(altA, altB);
    const maxSegAlt = Math.max(altA, altB);
    return maxSegAlt >= floorM && minSegAlt <= ceilingM;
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

        const floorM = zone.altitudeFloor ?? 0;
        const ceilingM =
            zone.altitudeCeiling !== undefined && zone.altitudeCeiling > floorM
                ? zone.altitudeCeiling
                : floorM + 150;
        const zoneType = zone.zoneType ?? AIRSPACE_ZONE_TYPE.WARNING;
        const restriction = zone.restriction;
        const verticalReference = zone.verticalReference ?? DEFAULT_VERTICAL_REFERENCE;
        const zoneName = (zone.name || zone.code || "Airspace Zone").trim();
        const normalizedType = zoneType.toLowerCase();
        const isPermissiveZone = restriction
            ? restriction === AIRSPACE_RESTRICTION.NO_RESTRICTION
            : normalizedType === AIRSPACE_ZONE_TYPE.HUB_CORRIDOR ||
              normalizedType === AIRSPACE_ZONE_TYPE.HUB_ZONE ||
              normalizedType === AIRSPACE_ZONE_TYPE.CONTROLLED;
        const isHubCorridorWithFloor =
            normalizedType === AIRSPACE_ZONE_TYPE.HUB_CORRIDOR && floorM > 0;

        let openBand: AirspaceCrossingBand | null = null;
        let prevInside: boolean | null = null;

        const recordInsideSubSegment = (seg: RouteSegmentBox, t0: number, t1: number): void => {
            const startD = seg.prev.dist + seg.segLen * t0;
            const endD = seg.prev.dist + seg.segLen * t1;
            const alt0 = seg.prev.alt + (seg.curr.alt - seg.prev.alt) * t0;
            const alt1 = seg.prev.alt + (seg.curr.alt - seg.prev.alt) * t1;
            const maxSegAlt = Math.max(alt0, alt1);
            const minSegAlt = Math.min(alt0, alt1);
            const isMidCorridorBelowFloor =
                isHubCorridorWithFloor &&
                minSegAlt < floorM &&
                startD > 120 &&
                endD < totalRouteDist - 120;
            const penetrated = isPermissiveZone
                ? maxSegAlt > ceilingM || isMidCorridorBelowFloor
                : doesSegmentOverlapAltitudeBand(alt0, alt1, floorM, ceilingM);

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
