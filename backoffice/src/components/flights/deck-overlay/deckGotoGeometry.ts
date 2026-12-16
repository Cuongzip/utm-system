import type * as CesiumType from "cesium";
import type { Cartesian3 } from "cesium";
import { getLiveInterpolatedPosition } from "@/components/map/livePositionRegistry";
import { isValidGeoPoint } from "@/utils";
import type { TelemetryRecord } from "@/types";

export const EMPTY_GOTO_POSITIONS: Cartesian3[] = [];

export interface CachedCorridor {
    coords: [number, number, number][];
    cartesians: Cartesian3[];
    is3D: boolean;
}

export function buildCorridorCartesians(
    Cesium: typeof CesiumType,
    coords: readonly [number, number, number][],
    is3D: boolean
): Cartesian3[] {
    const flat = new Array<number>(coords.length * 3);
    for (let i = 0; i < coords.length; i++) {
        const wp = coords[i];
        const base = i * 3;
        flat[base] = wp[0];
        flat[base + 1] = wp[1];
        flat[base + 2] = is3D ? Math.max(0.5, wp[2]) : 8;
    }
    return Cesium.Cartesian3.fromDegreesArrayHeights(flat);
}

export function findNearestSegmentIndex(
    coords: readonly [number, number, number][],
    lat: number,
    lng: number
): number {
    const cosLat = Math.max(1e-6, Math.cos((lat * Math.PI) / 180));
    let bestIdx = 0;
    let bestDistSq = Number.POSITIVE_INFINITY;
    for (let i = 0; i < coords.length - 1; i++) {
        const a = coords[i];
        const b = coords[i + 1];
        const ax = (a[0] - lng) * 111320 * cosLat;
        const ay = (a[1] - lat) * 111320;
        const bx = (b[0] - lng) * 111320 * cosLat;
        const by = (b[1] - lat) * 111320;
        const dx = bx - ax;
        const dy = by - ay;
        const lenSq = dx * dx + dy * dy;
        if (lenSq < 1) continue;
        const t = Math.max(0, Math.min(1, (-ax * dx + -ay * dy) / lenSq));
        const px = ax + t * dx;
        const py = ay + t * dy;
        const distSq = px * px + py * py;
        if (distSq < bestDistSq) {
            bestDistSq = distSq;
            bestIdx = i;
        }
    }
    return bestIdx;
}

export function computeGotoVectorPositions(
    Cesium: typeof CesiumType,
    params: {
        flightId: string;
        is3D: boolean;
        fallbackAlt: number;
        targetPos: Cartesian3;
        latestSample: TelemetryRecord | null;
        corridor: [number, number, number][] | null;
        corridorCacheRef: { current: CachedCorridor | null };
        startScratch: Cartesian3 | null;
        vectorScratch: Cartesian3[];
    }
): Cartesian3[] {
    const live = getLiveInterpolatedPosition(params.flightId);
    let srcLng: number;
    let srcLat: number;
    let srcAlt: number;

    if (live) {
        srcLng = live.lng;
        srcLat = live.lat;
        srcAlt = params.is3D ? Math.max(2, live.alt) : 8;
    } else {
        const fallback = params.latestSample;
        if (
            fallback &&
            typeof fallback.latitude === "number" &&
            typeof fallback.longitude === "number" &&
            isValidGeoPoint(fallback.latitude, fallback.longitude)
        ) {
            srcLng = fallback.longitude;
            srcLat = fallback.latitude;
            srcAlt = params.is3D
                ? Math.max(2, fallback.altitudeAgl ?? fallback.altitude ?? params.fallbackAlt)
                : 8;
        } else {
            return EMPTY_GOTO_POSITIONS;
        }
    }

    const start = Cesium.Cartesian3.fromDegrees(
        srcLng,
        srcLat,
        srcAlt,
        undefined,
        params.startScratch ?? undefined
    );
    const corridor = params.corridor;
    if (corridor && corridor.length >= 2) {
        let cache = params.corridorCacheRef.current;
        if (!cache || cache.coords !== corridor || cache.is3D !== params.is3D) {
            cache = {
                coords: corridor,
                cartesians: buildCorridorCartesians(Cesium, corridor, params.is3D),
                is3D: params.is3D,
            };
            params.corridorCacheRef.current = cache;
        }
        const segIdx = findNearestSegmentIndex(corridor, srcLat, srcLng);
        const remaining = cache.cartesians.length - (segIdx + 1);
        if (remaining >= 1) {
            const pts = params.vectorScratch;
            pts.length = remaining + 1;
            pts[0] = start;
            for (let k = 0; k < remaining; k++) {
                pts[k + 1] = cache.cartesians[segIdx + 1 + k];
            }
            return pts;
        }
    }
    const pair = params.vectorScratch;
    pair.length = 2;
    pair[0] = start;
    pair[1] = params.targetPos;
    return pair;
}
