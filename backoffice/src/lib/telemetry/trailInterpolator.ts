import type { TelemetryRecord } from "@/types";
import { isValidGeoPoint } from "@/utils";

export const MAX_TRAIL_POINTS = 1500;
export const TRAIL_COMPACT_TARGET = Math.floor(MAX_TRAIL_POINTS * 0.75);
export const MIN_TRAIL_STEP_M = 1.5;

export interface TrailSample {
    lng: number;
    lat: number;
    alt: number;
    tsMs?: number;
}

export interface InterpolatedTrackPose {
    lng: number;
    lat: number;
    alt: number;
    heading: number;
}

interface RdpSegment {
    start: number;
    end: number;
    splitIdx: number;
    maxDistSq: number;
}

export function resolveTelemetryAlt(rec: TelemetryRecord, fallback = 50): number {
    const alt = rec.altitudeAgl ?? rec.altitude;
    return typeof alt === "number" && Number.isFinite(alt) ? Math.max(0, alt) : fallback;
}

export function sampleKey(rec: TelemetryRecord | undefined): string {
    if (!rec) return "";
    if (rec.id) return rec.id;
    return `${rec.timestamp ?? ""}_${rec.latitude ?? ""}_${rec.longitude ?? ""}_${rec.altitudeAgl ?? rec.altitude ?? ""}`;
}

export function shortestAngleLerp(fromDeg: number, toDeg: number, progress: number): number {
    const t = Math.min(1, Math.max(0, progress));
    const delta = ((((toDeg - fromDeg) % 360) + 540) % 360) - 180;
    return (((fromDeg + delta * t) % 360) + 360) % 360;
}

export function interpolateTrackPose(
    from: InterpolatedTrackPose,
    to: InterpolatedTrackPose,
    progress: number
): InterpolatedTrackPose {
    const t = Math.min(1, Math.max(0, progress));
    return {
        lng: from.lng + (to.lng - from.lng) * t,
        lat: from.lat + (to.lat - from.lat) * t,
        alt: from.alt + (to.alt - from.alt) * t,
        heading: shortestAngleLerp(from.heading, to.heading, t),
    };
}

export function sampleDistanceMeters(a: TrailSample, b: TrailSample): number {
    const cosLat = Math.cos(((a.lat + b.lat) * 0.5 * Math.PI) / 180);
    return (
        Math.hypot((b.lat - a.lat) * 111320, (b.lng - a.lng) * 111320 * cosLat) +
        Math.abs(b.alt - a.alt)
    );
}

function heapPush(heap: RdpSegment[], item: RdpSegment): void {
    let idx = heap.length;
    heap.push(item);
    while (idx > 0) {
        const parent = (idx - 1) >> 1;
        if (heap[parent].maxDistSq >= item.maxDistSq) break;
        heap[idx] = heap[parent];
        idx = parent;
    }
    heap[idx] = item;
}

function heapPop(heap: RdpSegment[]): RdpSegment | undefined {
    if (heap.length === 0) return undefined;
    const top = heap[0];
    const last = heap.pop()!;
    if (heap.length > 0) {
        let idx = 0;
        const len = heap.length;
        while (true) {
            const left = (idx << 1) + 1;
            if (left >= len) break;
            const right = left + 1;
            let best = left;
            if (right < len && heap[right].maxDistSq > heap[left].maxDistSq) {
                best = right;
            }
            if (heap[best].maxDistSq <= last.maxDistSq) break;
            heap[idx] = heap[best];
            idx = best;
        }
        heap[idx] = last;
    }
    return top;
}

// Hysteresis-banded 3D Ramer-Douglas-Peucker compaction: strictly pins index 0
// (takeoff origin) and preserves the full-fidelity recent tail.
export function thinTrailPreservingOrigin(
    samples: readonly TrailSample[],
    maxPoints: number = MAX_TRAIL_POINTS
): TrailSample[] {
    if (samples.length < maxPoints) {
        return samples.slice();
    }
    if (maxPoints <= 1) {
        return samples.length > 0 ? [samples[0]] : [];
    }
    if (maxPoints === 2) {
        return [samples[0], samples[samples.length - 1]];
    }

    const targetPoints =
        maxPoints === MAX_TRAIL_POINTS
            ? TRAIL_COMPACT_TARGET
            : Math.max(2, Math.floor(maxPoints * 0.75));
    if (samples.length <= targetPoints) {
        return samples.slice();
    }

    const recentTailCount = Math.min(
        samples.length - 2,
        Math.max(1, Math.floor(targetPoints * 0.45))
    );
    const tailStart = samples.length - 1 - recentTailCount;
    const olderBudget = Math.max(2, targetPoints - recentTailCount);
    const olderCount = tailStart + 1;

    if (olderCount <= olderBudget) {
        return samples.slice();
    }

    const originLat = samples[0].lat;
    const originLng = samples[0].lng;
    const originAlt = samples[0].alt;
    const metersPerDegLng = 111320 * Math.cos((originLat * Math.PI) / 180);

    const xs = new Float64Array(olderCount);
    const ys = new Float64Array(olderCount);
    const zs = new Float64Array(olderCount);
    for (let i = 0; i < olderCount; i++) {
        const s = samples[i];
        xs[i] = (s.lng - originLng) * metersPerDegLng;
        ys[i] = (s.lat - originLat) * 111320;
        zs[i] = s.alt - originAlt;
    }

    const findMaxDeviation = (start: number, end: number): RdpSegment | null => {
        if (end - start <= 1) return null;
        const ax = xs[start];
        const ay = ys[start];
        const az = zs[start];
        const abx = xs[end] - ax;
        const aby = ys[end] - ay;
        const abz = zs[end] - az;
        const abLenSq = abx * abx + aby * aby + abz * abz;

        let maxDistSq = -1;
        let splitIdx = start + 1;
        for (let i = start + 1; i < end; i++) {
            const apx = xs[i] - ax;
            const apy = ys[i] - ay;
            const apz = zs[i] - az;
            let distSq: number;
            if (abLenSq <= 1e-9) {
                distSq = apx * apx + apy * apy + apz * apz;
            } else {
                const t = Math.min(1, Math.max(0, (apx * abx + apy * aby + apz * abz) / abLenSq));
                const dx = apx - t * abx;
                const dy = apy - t * aby;
                const dz = apz - t * abz;
                distSq = dx * dx + dy * dy + dz * dz;
            }
            if (distSq > maxDistSq) {
                maxDistSq = distSq;
                splitIdx = i;
            }
        }
        return { start, end, splitIdx, maxDistSq };
    };

    const keep = new Uint8Array(olderCount);
    keep[0] = 1;
    keep[tailStart] = 1;
    let keptCount = 2;

    const heap: RdpSegment[] = [];
    const root = findMaxDeviation(0, tailStart);
    if (root && root.maxDistSq > 1e-6) {
        heapPush(heap, root);
    }

    while (keptCount < olderBudget && heap.length > 0) {
        const seg = heapPop(heap)!;
        if (seg.maxDistSq <= 1e-6) break;
        keep[seg.splitIdx] = 1;
        keptCount++;

        const leftSeg = findMaxDeviation(seg.start, seg.splitIdx);
        if (leftSeg && leftSeg.maxDistSq > 1e-6) {
            heapPush(heap, leftSeg);
        }
        const rightSeg = findMaxDeviation(seg.splitIdx, seg.end);
        if (rightSeg && rightSeg.maxDistSq > 1e-6) {
            heapPush(heap, rightSeg);
        }
    }

    const thinned: TrailSample[] = [];
    for (let i = 0; i < olderCount; i++) {
        if (keep[i] === 1) {
            thinned.push(samples[i]);
        }
    }
    for (let i = tailStart + 1; i < samples.length; i++) {
        thinned.push(samples[i]);
    }
    return thinned;
}

export function buildHydratedTrail(
    historyRecords: readonly TelemetryRecord[] | undefined,
    existingTrail: readonly TrailSample[],
    fallbackSample: TrailSample
): TrailSample[] {
    const merged: TrailSample[] = [];
    let lastHistoryTsMs: number | undefined;

    if (historyRecords && historyRecords.length > 0) {
        const validSorted = historyRecords
            .filter((r): r is TelemetryRecord & { latitude: number; longitude: number } =>
                Boolean(
                    r &&
                    typeof r.latitude === "number" &&
                    typeof r.longitude === "number" &&
                    isValidGeoPoint(r.latitude, r.longitude)
                )
            )
            .map((r, idx) => {
                const parsed = r.timestamp ? Date.parse(r.timestamp) : Number.NaN;
                return {
                    rec: r,
                    tsMs: Number.isFinite(parsed) ? parsed : undefined,
                    idx,
                };
            });

        validSorted.sort((a, b) => {
            if (a.tsMs !== undefined && b.tsMs !== undefined && a.tsMs !== b.tsMs) {
                return a.tsMs - b.tsMs;
            }
            return a.idx - b.idx;
        });

        for (const item of validSorted) {
            if (item.tsMs !== undefined) {
                lastHistoryTsMs =
                    lastHistoryTsMs === undefined
                        ? item.tsMs
                        : Math.max(lastHistoryTsMs, item.tsMs);
            }
            const recAlt = item.rec.altitudeAgl ?? item.rec.altitude;
            const candidate: TrailSample = {
                lng: item.rec.longitude,
                lat: item.rec.latitude,
                alt:
                    typeof recAlt === "number" && Number.isFinite(recAlt)
                        ? Math.max(0, recAlt)
                        : fallbackSample.alt,
                tsMs: item.tsMs,
            };
            const prev = merged[merged.length - 1];
            if (prev && sampleDistanceMeters(prev, candidate) < MIN_TRAIL_STEP_M) {
                continue;
            }
            merged.push(candidate);
        }
    }

    for (const liveSample of existingTrail) {
        if (lastHistoryTsMs !== undefined) {
            if (liveSample.tsMs !== undefined) {
                if (liveSample.tsMs <= lastHistoryTsMs) continue;
            } else if (merged.length > 0) {
                continue;
            }
        }
        const prev = merged[merged.length - 1];
        if (prev && sampleDistanceMeters(prev, liveSample) < MIN_TRAIL_STEP_M) {
            continue;
        }
        merged.push(liveSample);
    }

    if (merged.length === 0) {
        merged.push(fallbackSample);
    }

    return thinTrailPreservingOrigin(merged, MAX_TRAIL_POINTS);
}
