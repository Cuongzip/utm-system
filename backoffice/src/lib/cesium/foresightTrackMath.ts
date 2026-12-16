import type * as CesiumType from "cesium";
import type { Cartesian3 } from "cesium";
import { stripFlightPrefix } from "@/components/map/flightPalette";
import { getLiveInterpolatedPosition } from "@/components/map/livePositionRegistry";
import type { ForesightPrediction } from "@/types";

export interface ForecastSample {
    lon: number;
    lat: number;
    alt: number;
    tSec: number;
}

export interface TrackProjection {
    bestSegIdx: number;
    bestT: number;
    minDistM: number;
}

export interface PreparedForecastTrack {
    samples: readonly ForecastSample[];
    cartesians: readonly Cartesian3[];
    flightId: string | null;
    is3D: boolean;
    altOffsetM: number;
    flatAltM: number;
    anchorLive: boolean;
    lastSegIdx: number;
    lastLiveLng: number;
    lastLiveLat: number;
    lastProjection: TrackProjection | null;
    scratchNose: Cartesian3;
    scratchPositions: Cartesian3[];
    lastStartIdx: number;
}

const EMPTY_CARTESIANS: Cartesian3[] = [];

export function horizontalDistMeters(
    lat1: number,
    lon1: number,
    lat2: number,
    lon2: number
): number {
    const cosRef = Math.max(0.1, Math.cos((lat1 * Math.PI) / 180));
    return Math.hypot((lat2 - lat1) * 111320, (lon2 - lon1) * 111320 * cosRef);
}

export function scanTrackRange(
    liveLng: number,
    liveLat: number,
    samples: readonly ForecastSample[],
    startSeg: number,
    endSeg: number
): TrackProjection {
    const cosRef = Math.max(0.1, Math.cos((liveLat * Math.PI) / 180));
    let bestSegIdx = startSeg;
    let bestT = 0;
    let minDistM = Number.POSITIVE_INFINITY;
    for (let i = startSeg; i <= endSeg; i++) {
        const a = samples[i];
        const b = samples[i + 1];
        const ax = (a.lon - liveLng) * 111320 * cosRef;
        const ay = (a.lat - liveLat) * 111320;
        const bx = (b.lon - liveLng) * 111320 * cosRef;
        const by = (b.lat - liveLat) * 111320;
        const dx = bx - ax;
        const dy = by - ay;
        const lenSq = dx * dx + dy * dy;
        const t = lenSq < 1 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / lenSq));
        const distM = Math.hypot(ax + t * dx, ay + t * dy);
        if (distM < minDistM - 2 || (Math.abs(distM - minDistM) <= 2 && i > bestSegIdx)) {
            minDistM = distM;
            bestSegIdx = i;
            bestT = t;
        }
    }
    return { bestSegIdx, bestT, minDistM };
}

export function projectTrackCached(
    track: PreparedForecastTrack,
    liveLng: number,
    liveLat: number
): TrackProjection {
    if (track.lastProjection && track.lastLiveLng === liveLng && track.lastLiveLat === liveLat) {
        return track.lastProjection;
    }
    const maxSeg = track.samples.length - 2;
    const winStart = Math.max(0, track.lastSegIdx - 1);
    const winEnd = Math.min(maxSeg, track.lastSegIdx + 6);
    let proj = scanTrackRange(liveLng, liveLat, track.samples, winStart, winEnd);
    const hitInnerWindowEdge =
        (winStart > 0 && proj.bestSegIdx === winStart) ||
        (winEnd < maxSeg && proj.bestSegIdx === winEnd);
    if (proj.minDistM > 50 || hitInnerWindowEdge) {
        proj = scanTrackRange(liveLng, liveLat, track.samples, 0, maxSeg);
    }
    track.lastSegIdx = proj.bestSegIdx;
    track.lastLiveLng = liveLng;
    track.lastLiveLat = liveLat;
    track.lastProjection = proj;
    return proj;
}

export function prepareForecastTrack(
    Cesium: typeof CesiumType,
    samples: readonly ForecastSample[],
    objId: string,
    is3D: boolean,
    altOffsetM: number,
    flatAltM: number,
    anchorLive: boolean
): PreparedForecastTrack {
    const flat = new Array<number>(samples.length * 3);
    for (let i = 0; i < samples.length; i++) {
        const s = samples[i];
        const base = i * 3;
        flat[base] = s.lon;
        flat[base + 1] = s.lat;
        flat[base + 2] = is3D ? Math.max(2, s.alt) + altOffsetM : flatAltM;
    }
    return {
        samples,
        cartesians:
            samples.length >= 2
                ? Cesium.Cartesian3.fromDegreesArrayHeights(flat)
                : EMPTY_CARTESIANS,
        flightId: objId.startsWith("flight:") ? stripFlightPrefix(objId) : null,
        is3D,
        altOffsetM,
        flatAltM,
        anchorLive,
        lastSegIdx: 0,
        lastLiveLng: Number.NaN,
        lastLiveLat: Number.NaN,
        lastProjection: null,
        scratchNose: new Cesium.Cartesian3(),
        scratchPositions: [],
        lastStartIdx: -1,
    };
}

export function getAnchoredTrackPositions(
    Cesium: typeof CesiumType,
    track: PreparedForecastTrack,
    requirePastStart: boolean
): readonly Cartesian3[] {
    const { samples, cartesians } = track;
    if (samples.length < 2) return EMPTY_CARTESIANS;
    if (!track.anchorLive || !track.flightId) return cartesians;
    const live = getLiveInterpolatedPosition(track.flightId);
    if (!live) return cartesians;
    const proj = projectTrackCached(track, live.lng, live.lat);
    if (requirePastStart && proj.bestSegIdx === 0 && proj.bestT <= 0.02) return cartesians;
    if (proj.minDistM > 300) return cartesians;
    const lastSample = samples[samples.length - 1];
    if (
        proj.bestSegIdx >= samples.length - 2 &&
        proj.bestT >= 0.98 &&
        horizontalDistMeters(live.lat, live.lng, lastSample.lat, lastSample.lon) <= 15
    ) {
        return EMPTY_CARTESIANS;
    }
    let startIdx = proj.bestSegIdx + 1;
    if (
        startIdx < samples.length &&
        horizontalDistMeters(live.lat, live.lng, samples[startIdx].lat, samples[startIdx].lon) < 3
    ) {
        startIdx++;
    }
    const remaining = cartesians.length - startIdx;
    if (remaining < 1) return EMPTY_CARTESIANS;
    const nose = Cesium.Cartesian3.fromDegrees(
        live.lng,
        live.lat,
        track.is3D ? Math.max(2, live.alt) + track.altOffsetM : track.flatAltM,
        undefined,
        track.scratchNose
    );
    const out = track.scratchPositions;
    if (track.lastStartIdx !== startIdx || out.length !== remaining + 1) {
        out.length = remaining + 1;
        for (let k = 0; k < remaining; k++) {
            out[k + 1] = cartesians[startIdx + k];
        }
        track.lastStartIdx = startIdx;
    }
    out[0] = nose;
    return out;
}

export function collectTrackSamples(data: ForesightPrediction): Map<string, ForecastSample[]> {
    const trackMap = new Map<string, ForecastSample[]>();
    for (const frame of data.frames ?? []) {
        const tSec = frame.tOffsetSec ?? 0;
        for (const pt of frame.objects ?? []) {
            if (!pt.id || typeof pt.lat !== "number" || typeof pt.lon !== "number") continue;
            const samples = trackMap.get(pt.id) ?? [];
            samples.push({ lon: pt.lon, lat: pt.lat, alt: pt.altitudeM ?? 80, tSec });
            trackMap.set(pt.id, samples);
        }
    }
    return trackMap;
}

export function collectDangerSegmentSamples(
    samples: readonly ForecastSample[] | undefined,
    tcpaSec: number
): ForecastSample[] {
    if (!samples || samples.length < 2) return [];
    let selected = samples.filter((s) => Math.abs(s.tSec - tcpaSec) <= 25);
    if (selected.length < 2) {
        let closestIdx = 0;
        let closestDiff = Number.POSITIVE_INFINITY;
        samples.forEach((s, idx) => {
            const diff = Math.abs(s.tSec - tcpaSec);
            if (diff < closestDiff) {
                closestDiff = diff;
                closestIdx = idx;
            }
        });
        selected = samples.slice(
            Math.max(0, closestIdx - 1),
            Math.min(samples.length, closestIdx + 2)
        );
    }
    return selected;
}
