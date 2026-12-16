import type { AirspaceZone } from "@/types";

export interface XY {
    x: number;
    y: number;
}

export interface ProjectedRing {
    ring: XY[];
    minX: number;
    maxX: number;
    minY: number;
    maxY: number;
}

export interface ProjectedPolygon {
    outer: ProjectedRing;
    holes: ProjectedRing[];
    minX: number;
    maxX: number;
    minY: number;
    maxY: number;
}

export const METERS_PER_DEG_LAT = 111320;
export const LAT_LNG_AABB_EPS = 1e-6;
export const XY_AABB_EPS = 1e-3;

export function projectToLocalMeters(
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

export function isPointInPolygon(pt: XY, ring: readonly XY[]): boolean {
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

export function isPointInZone(pt: XY, polys: readonly ProjectedPolygon[]): boolean {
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

export function segmentIntersectionT(p1: XY, p2: XY, q1: XY, q2: XY): number | null {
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

export function collectRingIntersections(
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

export function projectRing(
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

export function extractOverlappingPolygons(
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
