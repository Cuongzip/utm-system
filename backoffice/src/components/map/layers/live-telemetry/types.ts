import type { Cartesian3, Entity, Polyline } from "cesium";

export const MAX_TRAIL_POINTS = 1500;
export const TRAIL_COMPACT_TARGET = Math.floor(MAX_TRAIL_POINTS * 0.75);
export const MIN_TRAIL_STEP_M = 1.5;
export const DEFAULT_INTERP_MS = 950;
export const MONO_FONT_FAMILY = '"JetBrains Mono", ui-monospace, SFMono-Regular, Menlo, monospace';

export interface TrailSample {
    lng: number;
    lat: number;
    alt: number;
    tsMs?: number;
}

export interface DroneTrackState {
    flightId: string;
    fromLng: number;
    fromLat: number;
    fromAlt: number;
    toLng: number;
    toLat: number;
    toAlt: number;
    toTimestampMs?: number;
    currentLng: number;
    currentLat: number;
    currentAlt: number;
    fromHeading: number;
    toHeading: number;
    currentHeading: number;
    updatedAtMs: number;
    avgIntervalMs: number;
    durationMs: number;
    settled: boolean;
    cachedPosIs3D: boolean;
    trail: TrailSample[];
    droneEntity: Entity;
    trailPolyline: Polyline | null;
    trailTipPolyline: Polyline | null;
    tetherPolyline: Polyline;
    cachedTrailCartesians: Cartesian3[];
    cachedTrailIs3D: boolean;
    cachedWorldPos: Cartesian3;
    cachedGroundPos: Cartesian3;
    cachedTrailTipPos: Cartesian3;
    scratchNormal: Cartesian3;
    scratchFallbackTail: Cartesian3;
    scratchTrailTip: Cartesian3[];
    scratchTether: Cartesian3[];
    lastIconUri: string;
    lastColor: string;
    lastTrailColor: string;
    lastTrailOutlineColor: string;
    lastHistorySignature: string;
    lastSceneRevision: number;
    lastSelected: boolean;
    lastDimmed: boolean;
    lastMaxDistance: number;
    lastLabelAccent: string;
    lastLabelText: string;
    lastShowFullLabel: boolean;
}
