import type { LiveAltitudeProgress } from "@/components/map";
import {
    DRONE_PHYSICS_DEFAULTS,
    type Drone,
    type Flight,
    type Hub,
    type TelemetryRecord,
} from "@/types";
import { calculateDistance, isValidGeoPoint } from "@/utils";
import { isDuplicateCoord } from "@/utils/geo";

export interface RouteDistanceNode {
    lat: number;
    lng: number;
    cumDistM: number;
    label: string;
    cosLat: number;
    bx: number;
    by: number;
    invDenom: number;
    segLenM: number;
}

export interface RouteProjection {
    segIdx: number;
    alongM: number;
    crossTrackSq: number;
}

export interface LegEtaProgress {
    nextLabel: string;
    distToNextM: number;
    remainingM: number;
    progressPct: number;
    etaMinutes: number | null;
}

const LOCAL_CURSOR_MAX_CROSS_TRACK_SQ = 100 * 100;

export function buildRouteDistanceNodes(
    flight: Flight,
    departureHub: Hub | null,
    arrivalHub: Hub | null
): RouteDistanceNode[] {
    const rawPts: Array<{ latitude: number; longitude: number; label: string }> = [];
    if (
        departureHub?.location?.latitude !== undefined &&
        departureHub?.location?.longitude !== undefined
    ) {
        rawPts.push({
            latitude: departureHub.location.latitude,
            longitude: departureHub.location.longitude,
            label: departureHub.code || departureHub.name || "DEP",
        });
    }
    const sortedWps = [...(flight.waypoints ?? [])].sort(
        (a, b) => (a.sequence ?? 0) - (b.sequence ?? 0)
    );
    for (let idx = 0; idx < sortedWps.length; idx++) {
        const wp = sortedWps[idx];
        if (wp.latitude === undefined || wp.longitude === undefined) continue;
        const prev = rawPts[rawPts.length - 1];
        if (!prev || !isDuplicateCoord(prev, { latitude: wp.latitude, longitude: wp.longitude })) {
            rawPts.push({
                latitude: wp.latitude,
                longitude: wp.longitude,
                label: wp.name || `WP ${wp.sequence ?? idx + 1}`,
            });
        }
    }
    if (
        arrivalHub?.location?.latitude !== undefined &&
        arrivalHub?.location?.longitude !== undefined
    ) {
        const prev = rawPts[rawPts.length - 1];
        if (
            !prev ||
            !isDuplicateCoord(prev, {
                latitude: arrivalHub.location.latitude,
                longitude: arrivalHub.location.longitude,
            })
        ) {
            rawPts.push({
                latitude: arrivalHub.location.latitude,
                longitude: arrivalHub.location.longitude,
                label: arrivalHub.code || arrivalHub.name || "ARR",
            });
        }
    }

    let cumDistM = 0;
    const nodes: RouteDistanceNode[] = rawPts.map((pt, idx) => {
        if (idx > 0) {
            cumDistM += calculateDistance(
                rawPts[idx - 1].latitude,
                rawPts[idx - 1].longitude,
                pt.latitude,
                pt.longitude
            );
        }
        return {
            lat: pt.latitude,
            lng: pt.longitude,
            cumDistM,
            label: pt.label,
            cosLat: 1,
            bx: 0,
            by: 0,
            invDenom: 0,
            segLenM: 0,
        };
    });

    for (let i = 0; i < nodes.length - 1; i++) {
        const a = nodes[i];
        const b = nodes[i + 1];
        const segLenM = b.cumDistM - a.cumDistM;
        const cosLat = Math.cos(((a.lat + b.lat) * 0.5 * Math.PI) / 180);
        const bx = (b.lng - a.lng) * 111320 * cosLat;
        const by = (b.lat - a.lat) * 111320;
        const denom = bx * bx + by * by;
        a.cosLat = cosLat;
        a.bx = bx;
        a.by = by;
        a.invDenom = denom > 0.01 ? 1 / denom : 0;
        a.segLenM = segLenM;
    }

    return nodes;
}

function scanRouteSegmentRange(
    lat: number,
    lng: number,
    nodes: readonly RouteDistanceNode[],
    startSeg: number,
    endSeg: number
): RouteProjection {
    let bestCrossSq = Number.POSITIVE_INFINITY;
    let bestAlongM = 0;
    let bestSegIdx = startSeg;

    for (let i = startSeg; i <= endSeg; i++) {
        const a = nodes[i];
        const px = (lng - a.lng) * 111320 * a.cosLat;
        const py = (lat - a.lat) * 111320;
        const t =
            a.invDenom > 0 ? Math.min(1, Math.max(0, (px * a.bx + py * a.by) * a.invDenom)) : 0;
        const dx = px - t * a.bx;
        const dy = py - t * a.by;
        const crossSq = dx * dx + dy * dy;

        if (crossSq < bestCrossSq) {
            bestCrossSq = crossSq;
            bestSegIdx = i;
            bestAlongM = a.cumDistM + t * a.segLenM;
        }
    }

    return { segIdx: bestSegIdx, alongM: bestAlongM, crossTrackSq: bestCrossSq };
}

export function projectOntoRouteSegment(
    lat: number,
    lng: number,
    nodes: readonly RouteDistanceNode[],
    segCursor?: number
): RouteProjection {
    if (nodes.length === 0) {
        return { segIdx: 0, alongM: 0, crossTrackSq: 0 };
    }
    if (nodes.length === 1) {
        const dist = calculateDistance(nodes[0].lat, nodes[0].lng, lat, lng);
        return { segIdx: 0, alongM: dist, crossTrackSq: dist * dist };
    }

    const maxSeg = nodes.length - 2;
    if (segCursor !== undefined) {
        const clamped = Math.min(maxSeg, Math.max(0, segCursor));
        const winStart = Math.max(0, clamped - 1);
        const winEnd = Math.min(maxSeg, clamped + 2);
        const local = scanRouteSegmentRange(lat, lng, nodes, winStart, winEnd);
        if (local.crossTrackSq <= LOCAL_CURSOR_MAX_CROSS_TRACK_SQ) {
            return local;
        }
    }

    return scanRouteSegmentRange(lat, lng, nodes, 0, maxSeg);
}

export function projectAlongRouteDistanceM(
    lat: number,
    lng: number,
    nodes: readonly RouteDistanceNode[],
    segCursor?: number
): number {
    return projectOntoRouteSegment(lat, lng, nodes, segCursor).alongM;
}

export function computeLiveAltitudeProgress(
    activeRecord: TelemetryRecord | null,
    timeline: TelemetryRecord[],
    visibleTrail: TelemetryRecord[],
    routeDistanceNodes: RouteDistanceNode[],
    isReplay: boolean
): LiveAltitudeProgress | null {
    if (!activeRecord || activeRecord.latitude == null || activeRecord.longitude == null) {
        return null;
    }
    const fallbackNodes: RouteDistanceNode[] =
        routeDistanceNodes.length > 0
            ? routeDistanceNodes
            : timeline[0]?.latitude != null && timeline[0]?.longitude != null
              ? [
                    {
                        lat: timeline[0].latitude,
                        lng: timeline[0].longitude,
                        cumDistM: 0,
                        label: "",
                        cosLat: 1,
                        bx: 0,
                        by: 0,
                        invDenom: 0,
                        segLenM: 0,
                    },
                ]
              : [];
    if (fallbackNodes.length === 0) return null;

    const trace: Array<{ distanceM: number; altitudeM: number }> = [];
    let segCursor: number | undefined;
    for (let i = 0; i < visibleTrail.length; i++) {
        const s = visibleTrail[i];
        const alt = s.altitudeAgl ?? s.altitude;
        if (s.latitude == null || s.longitude == null || alt == null) continue;
        const proj = projectOntoRouteSegment(s.latitude, s.longitude, fallbackNodes, segCursor);
        segCursor = proj.segIdx;
        trace.push({ distanceM: proj.alongM, altitudeM: alt });
    }

    const activeProj = projectOntoRouteSegment(
        activeRecord.latitude,
        activeRecord.longitude,
        fallbackNodes,
        segCursor
    );

    return {
        distanceM: activeProj.alongM,
        altitudeM: activeRecord.altitudeAgl ?? activeRecord.altitude ?? 0,
        isReplay,
        trace,
    };
}

export function buildFlightFitBoundsPoints(
    flight: Flight,
    departureHub: Hub | null,
    arrivalHub: Hub | null,
    activeRecord: TelemetryRecord | null
): Array<{ lat: number; lng: number }> {
    const pts: Array<{ lat: number; lng: number }> = [];
    if (
        departureHub?.location?.latitude !== undefined &&
        departureHub?.location?.longitude !== undefined
    ) {
        pts.push({
            lat: departureHub.location.latitude,
            lng: departureHub.location.longitude,
        });
    }
    if (
        arrivalHub?.location?.latitude !== undefined &&
        arrivalHub?.location?.longitude !== undefined
    ) {
        pts.push({
            lat: arrivalHub.location.latitude,
            lng: arrivalHub.location.longitude,
        });
    }
    for (const wp of flight.waypoints ?? []) {
        if (isValidGeoPoint(wp.latitude, wp.longitude)) {
            pts.push({ lat: wp.latitude, lng: wp.longitude });
        }
    }
    if (
        activeRecord?.latitude != null &&
        activeRecord?.longitude != null &&
        isValidGeoPoint(activeRecord.latitude, activeRecord.longitude)
    ) {
        pts.push({ lat: activeRecord.latitude, lng: activeRecord.longitude });
    }
    return pts;
}

export function computeLegEtaProgress(
    routeDistanceNodes: readonly RouteDistanceNode[],
    telemetry: TelemetryRecord | null,
    drone: Drone | null
): LegEtaProgress | null {
    if (routeDistanceNodes.length < 2) return null;

    const totalM = routeDistanceNodes[routeDistanceNodes.length - 1].cumDistM;

    if (telemetry?.latitude == null || telemetry?.longitude == null) {
        return {
            nextLabel: routeDistanceNodes[1].label,
            distToNextM: routeDistanceNodes[0].segLenM,
            remainingM: totalM,
            progressPct: 0,
            etaMinutes: null,
        };
    }

    const { segIdx, alongM } = projectOntoRouteSegment(
        telemetry.latitude,
        telemetry.longitude,
        routeDistanceNodes
    );
    const nextIdx = Math.min(routeDistanceNodes.length - 1, segIdx + 1);
    const distToNextM = Math.max(0, routeDistanceNodes[nextIdx].cumDistM - alongM);
    const remainingM = Math.max(0, totalM - alongM);

    const speedMs = telemetry.speed;
    const effectiveSpd =
        speedMs != null && speedMs > 1.0
            ? speedMs
            : (drone?.cruiseSpeedMs ?? DRONE_PHYSICS_DEFAULTS.cruiseSpeedMs);
    const etaMinutes =
        effectiveSpd > 0 ? Math.max(1, Math.round(remainingM / effectiveSpd / 60)) : null;
    const progressPct =
        totalM > 0
            ? Math.min(100, Math.max(0, Math.round(((totalM - remainingM) / totalM) * 100)))
            : 0;

    return {
        nextLabel: routeDistanceNodes[nextIdx].label,
        distToNextM,
        remainingM,
        progressPct,
        etaMinutes,
    };
}

export function summarizeCommandParams(
    rawParams?: string | null,
    hubCodeMap?: Map<string, string>
): string {
    if (!rawParams) return "";
    try {
        const parsed = JSON.parse(rawParams) as Record<string, unknown>;
        if (typeof parsed.targetHubId === "string" && parsed.targetHubId) {
            const hubLabel = hubCodeMap?.get(parsed.targetHubId) ?? parsed.targetHubId.slice(0, 8);
            return `→ ${hubLabel}`;
        }
        if (parsed.targetAltitude !== undefined || parsed.altitude !== undefined) {
            const alt = Number(parsed.targetAltitude ?? parsed.altitude);
            if (!Number.isNaN(alt) && parsed.latitude === undefined) {
                return `${Math.round(alt)} m`;
            }
        }
        if (parsed.targetSpeedMps !== undefined || parsed.cruiseSpeedMs !== undefined) {
            const spd = Number(parsed.targetSpeedMps ?? parsed.cruiseSpeedMs);
            if (!Number.isNaN(spd)) return `${spd.toFixed(1)} m/s`;
        }
        if (parsed.latitude !== undefined && parsed.longitude !== undefined) {
            const lat = Number(parsed.latitude);
            const lng = Number(parsed.longitude);
            const alt =
                parsed.altitude !== undefined ? ` · ${Math.round(Number(parsed.altitude))}m` : "";
            if (!Number.isNaN(lat) && !Number.isNaN(lng)) {
                return `[${lat.toFixed(4)}, ${lng.toFixed(4)}]${alt}`;
            }
        }
    } catch {
        return "";
    }
    return "";
}

export function getCardinalDirectionLabel(deg: number): string {
    const dirs = ["N", "NE", "E", "SE", "S", "SW", "W", "NW"];
    const norm = ((deg % 360) + 360) % 360;
    return dirs[Math.round(norm / 45) % 8];
}
