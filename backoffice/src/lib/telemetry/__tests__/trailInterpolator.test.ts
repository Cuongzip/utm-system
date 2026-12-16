import { describe, expect, it } from "vitest";
import type { TelemetryRecord } from "@/types";
import {
    buildHydratedTrail,
    interpolateTrackPose,
    resolveTelemetryAlt,
    shortestAngleLerp,
    thinTrailPreservingOrigin,
    type TrailSample,
} from "../trailInterpolator";
import {
    appendToSortedBucket,
    buildHistoryBucket,
    mergeSortedTelemetryBuckets,
} from "../telemetryBuckets";

function makeTelemetry(overrides: Partial<TelemetryRecord> = {}): TelemetryRecord {
    return {
        id: "rec-1",
        droneId: "drone-1",
        flightId: "flight-1",
        latitude: 21.0285,
        longitude: 105.8542,
        altitude: 80,
        altitudeAgl: 75,
        speed: 12,
        heading: 90,
        timestamp: "2026-12-16T00:00:00.000Z",
        ...overrides,
    };
}

describe("trailInterpolator & telemetryBuckets", () => {
    it("interpolates heading across the 350deg -> 10deg north wraparound", () => {
        expect(shortestAngleLerp(350, 10, 0.5)).toBeCloseTo(0, 6);
        expect(shortestAngleLerp(10, 350, 0.5)).toBeCloseTo(0, 6);
        expect(shortestAngleLerp(350, 10, -0.5)).toBeCloseTo(350, 6);
        expect(shortestAngleLerp(350, 10, 1.5)).toBeCloseTo(10, 6);
    });

    it("interpolates 3D pose linearly with clamped progress and shortest-angle heading", () => {
        const pose = interpolateTrackPose(
            { lng: 105.8, lat: 21.0, alt: 40, heading: 350 },
            { lng: 105.9, lat: 21.1, alt: 120, heading: 10 },
            0.25
        );
        expect(pose.lng).toBeCloseTo(105.825, 6);
        expect(pose.lat).toBeCloseTo(21.025, 6);
        expect(pose.alt).toBeCloseTo(60, 6);
        expect(pose.heading).toBeCloseTo(355, 6);
    });

    it("preserves sea-level 0 altitude via nullish coalescing in resolveTelemetryAlt", () => {
        expect(resolveTelemetryAlt(makeTelemetry({ altitudeAgl: 0, altitude: 50 }), 99)).toBe(0);
        expect(
            resolveTelemetryAlt(makeTelemetry({ altitudeAgl: undefined, altitude: undefined }), 42)
        ).toBe(42);
    });

    it("pins index 0 takeoff origin and preserves full-fidelity recent tail when thinning", () => {
        const samples: TrailSample[] = Array.from({ length: 120 }, (_, i) => ({
            lng: 105.8 + i * 0.0005,
            lat: 21.0 + Math.sin(i / 8) * 0.002,
            alt: i < 10 ? i * 5 : 50 + (i % 7),
            tsMs: 1_700_000_000_000 + i * 1000,
        }));

        const thinned = thinTrailPreservingOrigin(samples, 40);
        expect(thinned.length).toBeLessThanOrEqual(40);
        expect(thinned[0]).toEqual(samples[0]);
        expect(thinned[thinned.length - 1]).toEqual(samples[samples.length - 1]);
        expect(thinned[thinned.length - 2]).toEqual(samples[samples.length - 2]);
    });

    it("hydrates full history in chronological order and appends only newer live samples", () => {
        const history: TelemetryRecord[] = [
            makeTelemetry({
                id: "h-2",
                latitude: 21.01,
                longitude: 105.81,
                altitudeAgl: 60,
                timestamp: "2026-12-16T00:00:10.000Z",
            }),
            makeTelemetry({
                id: "h-1",
                latitude: 21.0,
                longitude: 105.8,
                altitudeAgl: 10,
                timestamp: "2026-12-16T00:00:00.000Z",
            }),
        ];
        const existingLive: TrailSample[] = [
            {
                lat: 21.005,
                lng: 105.805,
                alt: 45,
                tsMs: Date.parse("2026-12-16T00:00:05.000Z"),
            },
            {
                lat: 21.02,
                lng: 105.82,
                alt: 85,
                tsMs: Date.parse("2026-12-16T00:00:20.000Z"),
            },
        ];

        const hydrated = buildHydratedTrail(history, existingLive, {
            lat: 21.0,
            lng: 105.8,
            alt: 0,
        });
        expect(hydrated).toHaveLength(3);
        expect(hydrated[0].lat).toBe(21.0);
        expect(hydrated[1].lat).toBe(21.01);
        expect(hydrated[2].lat).toBe(21.02);
    });

    it("inserts out-of-order telemetry into sorted buckets, evicts oldest past cap, and merges without duplicates", () => {
        const r1 = makeTelemetry({ id: "a", timestamp: "2026-12-16T00:00:01.000Z" });
        const r2 = makeTelemetry({ id: "b", timestamp: "2026-12-16T00:00:02.000Z" });
        const r3 = makeTelemetry({ id: "c", timestamp: "2026-12-16T00:00:03.000Z" });
        const r4 = makeTelemetry({ id: "d", timestamp: "2026-12-16T00:00:04.000Z" });

        const hist = buildHistoryBucket([r3, r1, r1]);
        expect(hist.records.map((r) => r.id)).toEqual(["a", "c"]);

        const seen = new Set<string>(["id:d", "id:b", "id:c"]);
        const live = appendToSortedBucket(
            buildHistoryBucket([r4]),
            [
                { key: "id:b", ts: Date.parse(r2.timestamp!), record: r2 },
                { key: "id:c", ts: Date.parse(r3.timestamp!), record: r3 },
            ],
            seen,
            2
        );
        expect(live.records.map((r) => r.id)).toEqual(["c", "d"]);
        expect(seen.has("id:b")).toBe(false);

        const merged = mergeSortedTelemetryBuckets(hist, live);
        expect(merged.map((r) => r.id)).toEqual(["a", "c", "d"]);
    });
});
