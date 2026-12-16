import { describe, expect, it } from "vitest";
import type { Conflict, DroneCommand, EmergencyIncidentVm, TelemetryRecord } from "@/types";
import {
    buildFlightCallsignMap,
    buildLiveAltitudeProgress,
    buildReplayTimelineMarkers,
    classifyEventWindowStatus,
    computeStaticDebriefMetrics,
    findTimelineIndexForDistance,
    projectTimelineOntoRoute,
} from "../computeReplayDebrief";
import type { RouteDistanceNode } from "../../routeProgressUtils";

function sampleAt(
    offsetSec: number,
    lat: number,
    lng: number,
    alt: number,
    speed: number,
    battery: number
): TelemetryRecord {
    return {
        id: `t-${offsetSec}`,
        latitude: lat,
        longitude: lng,
        altitudeAgl: alt,
        speed,
        batteryPercentage: battery,
        timestamp: new Date(
            Date.parse("2026-12-16T01:00:00.000Z") + offsetSec * 1000
        ).toISOString(),
    };
}

describe("computeReplayDebrief", () => {
    it("computes duration, track distance, peak altitude, max speed km/h, and battery SoC delta", () => {
        const timeline: TelemetryRecord[] = [
            sampleAt(0, 21.0, 105.8, 10, 5, 96),
            sampleAt(30, 21.005, 105.8, 115, 18, 91),
            sampleAt(60, 21.01, 105.8, 40, 10, 84),
        ];

        const metrics = computeStaticDebriefMetrics(timeline);
        expect(metrics.durationSec).toBe(60);
        expect(metrics.peakAltM).toBe(115);
        expect(metrics.maxSpeedKmh).toBe(Math.round(18 * 3.6));
        expect(metrics.startSoc).toBe(96);
        expect(metrics.endSoc).toBe(84);
        expect(metrics.trackDistM).toBeGreaterThan(1000);
    });

    it("falls back to actualDeparture/actualArrival when timeline has fewer than 2 timestamps", () => {
        const metrics = computeStaticDebriefMetrics(
            [],
            "2026-12-16T01:00:00.000Z",
            "2026-12-16T01:05:00.000Z"
        );
        expect(metrics.durationSec).toBe(300);
        expect(metrics.trackDistM).toBeNull();
        expect(metrics.peakAltM).toBeNull();
    });

    it("classifies event timestamps as pre_flight, in_window (with 5s grace), post_flight, or unknown", () => {
        const firstTs = Date.parse("2026-12-16T01:00:00.000Z");
        const lastTs = Date.parse("2026-12-16T01:10:00.000Z");

        expect(classifyEventWindowStatus("2026-12-16T00:59:50.000Z", firstTs, lastTs)).toBe(
            "pre_flight"
        );
        expect(classifyEventWindowStatus("2026-12-16T00:59:57.000Z", firstTs, lastTs)).toBe(
            "in_window"
        );
        expect(classifyEventWindowStatus("2026-12-16T01:05:00.000Z", firstTs, lastTs)).toBe(
            "in_window"
        );
        expect(classifyEventWindowStatus("2026-12-16T01:10:10.000Z", firstTs, lastTs)).toBe(
            "post_flight"
        );
        expect(classifyEventWindowStatus(null, firstTs, lastTs)).toBe("unknown");
    });

    it("builds normalized [0..1] timeline markers only for in-window commands, incidents, and conflicts", () => {
        const firstTs = Date.parse("2026-12-16T01:00:00.000Z");
        const lastTs = Date.parse("2026-12-16T01:10:00.000Z");

        const commands: DroneCommand[] = [
            { id: "c1", commandType: "HOVER", issuedAt: "2026-12-16T01:02:30.000Z" },
            { id: "c-out", commandType: "LAND", issuedAt: "2026-12-16T01:15:00.000Z" },
        ];
        const incidents: EmergencyIncidentVm[] = [
            {
                id: "i1",
                droneId: "d1",
                emergencyType: "battery_low",
                severity: "warning",
                status: "resolved",
                detectedAt: "2026-12-16T01:05:00.000Z",
            },
        ];
        const conflicts: Conflict[] = [
            {
                id: "k1",
                detectedAt: "2026-12-16T01:07:30.000Z",
            },
        ];

        const markers = buildReplayTimelineMarkers(
            firstTs,
            lastTs,
            10,
            commands,
            incidents,
            conflicts,
            {
                formatCommand: (c) => String(c.commandType),
                formatIncident: (i) => i.emergencyType,
                formatConflict: (c) => c.id,
            }
        );

        expect(markers).toHaveLength(3);
        expect(markers.find((m) => m.id === "cmd-c1")?.ratio).toBeCloseTo(0.25, 4);
        expect(markers.find((m) => m.id === "inc-i1")?.ratio).toBeCloseTo(0.5, 4);
        expect(markers.find((m) => m.id === "cnf-k1")?.ratio).toBeCloseTo(0.75, 4);
    });

    it("projects timeline onto route, seeks nearest index by distance, and builds live altitude progress", () => {
        const routeNodes: RouteDistanceNode[] = [
            {
                lat: 21.0,
                lng: 105.8,
                cumDistM: 0,
                label: "DEP",
                cosLat: Math.cos((21 * Math.PI) / 180),
                bx: 0,
                by: 1113.2,
                invDenom: 1 / (1113.2 * 1113.2),
                segLenM: 1113.2,
            },
            {
                lat: 21.01,
                lng: 105.8,
                cumDistM: 1113.2,
                label: "ARR",
                cosLat: Math.cos((21 * Math.PI) / 180),
                bx: 0,
                by: 0,
                invDenom: 0,
                segLenM: 0,
            },
        ];
        const timeline: TelemetryRecord[] = [
            sampleAt(0, 21.0, 105.8, 0, 5, 100),
            sampleAt(10, 21.005, 105.8, 80, 12, 95),
            sampleAt(20, 21.01, 105.8, 20, 4, 90),
        ];

        const projected = projectTimelineOntoRoute(timeline, routeNodes);
        expect(projected.isMonotonic).toBe(true);
        expect(projected.trace).toHaveLength(3);
        expect(findTimelineIndexForDistance(projected, 560)).toBe(1);

        const progress = buildLiveAltitudeProgress(timeline[1], 1, projected);
        expect(progress).not.toBeNull();
        expect(progress?.altitudeM).toBe(80);
        expect(progress?.isReplay).toBe(true);
        expect(progress?.trace).toHaveLength(2);
    });

    it("builds case-insensitive flight and drone callsign lookup map", () => {
        const hubs = new Map([["hub-1", "HANOI-01"]]);
        const map = buildFlightCallsignMap(
            hubs,
            { id: "FLT-ABC", flightNumber: "VN-101" },
            { id: "DRN-XYZ", registrationNumber: "VN-U007" }
        );
        expect(map.get("hub-1")).toBe("HANOI-01");
        expect(map.get("flt-abc")).toBe("VN-101");
        expect(map.get("drn-xyz")).toBe("VN-U007");
    });
});
