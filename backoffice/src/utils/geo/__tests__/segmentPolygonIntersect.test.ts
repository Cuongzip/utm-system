import { describe, expect, it } from "vitest";
import { AIRSPACE_RESTRICTION, AIRSPACE_ZONE_TYPE, type AirspaceZone } from "@/types";
import {
    extractOverlappingPolygons,
    isPointInPolygon,
    isPointInZone,
    segmentIntersectionT,
    type ProjectedPolygon,
    type XY,
} from "../segmentPolygonIntersect";
import {
    doesSegmentOverlapAltitudeBand,
    evaluateAltitudePenetration,
    isZonePermissive,
    resolveZoneAltitudeBounds,
} from "../altitudeIntersection";

describe("segmentPolygonIntersect & altitudeIntersection", () => {
    const unitSquare: XY[] = [
        { x: 0, y: 0 },
        { x: 100, y: 0 },
        { x: 100, y: 100 },
        { x: 0, y: 100 },
    ];

    it("detects point inside outer polygon and excludes points inside polygon holes", () => {
        const hole: XY[] = [
            { x: 30, y: 30 },
            { x: 70, y: 30 },
            { x: 70, y: 70 },
            { x: 30, y: 70 },
        ];
        const polyWithHole: ProjectedPolygon = {
            outer: { ring: unitSquare, minX: 0, maxX: 100, minY: 0, maxY: 100 },
            holes: [{ ring: hole, minX: 30, maxX: 70, minY: 30, maxY: 70 }],
            minX: 0,
            maxX: 100,
            minY: 0,
            maxY: 100,
        };

        expect(isPointInPolygon({ x: 10, y: 10 }, unitSquare)).toBe(true);
        expect(isPointInPolygon({ x: 150, y: 50 }, unitSquare)).toBe(false);
        expect(isPointInZone({ x: 15, y: 15 }, [polyWithHole])).toBe(true);
        expect(isPointInZone({ x: 50, y: 50 }, [polyWithHole])).toBe(false);
    });

    it("computes exact segment intersection parameter t and returns null for parallel segments", () => {
        const hit = segmentIntersectionT(
            { x: 0, y: 50 },
            { x: 100, y: 50 },
            { x: 50, y: 0 },
            { x: 50, y: 100 }
        );
        expect(hit).toBeCloseTo(0.5, 6);

        const parallel = segmentIntersectionT(
            { x: 0, y: 0 },
            { x: 100, y: 0 },
            { x: 0, y: 10 },
            { x: 100, y: 10 }
        );
        expect(parallel).toBeNull();
    });

    it("extracts overlapping MultiPolygon parts while discarding distant polygons via AABB", () => {
        const multiGeo = {
            type: "MultiPolygon" as const,
            coordinates: [
                [
                    [
                        [105.8, 21.0],
                        [105.82, 21.0],
                        [105.82, 21.02],
                        [105.8, 21.02],
                        [105.8, 21.0],
                    ],
                ],
                [
                    [
                        [106.6, 10.7],
                        [106.7, 10.7],
                        [106.7, 10.8],
                        [106.6, 10.8],
                        [106.6, 10.7],
                    ],
                ],
            ],
        };

        const polys = extractOverlappingPolygons(
            multiGeo as unknown as AirspaceZone["geometry"],
            20.99,
            21.03,
            105.79,
            105.83,
            21.01,
            105.81,
            111320 * Math.cos((21.01 * Math.PI) / 180)
        );
        expect(polys).toHaveLength(1);
        expect(polys[0].outer.ring).toHaveLength(4);
    });

    it("preserves 0m sea-level floor via nullish coalescing and computes default ceiling fallback", () => {
        expect(resolveZoneAltitudeBounds(0, 120)).toEqual({ floorM: 0, ceilingM: 120 });
        expect(resolveZoneAltitudeBounds(0, 0)).toEqual({ floorM: 0, ceilingM: 150 });
        expect(resolveZoneAltitudeBounds(50, null)).toEqual({ floorM: 50, ceilingM: 200 });
        expect(doesSegmentOverlapAltitudeBand(20, 40, 0, 50)).toBe(true);
        expect(doesSegmentOverlapAltitudeBand(60, 80, 0, 50)).toBe(false);
    });

    it("evaluates permissive vs restrictive altitude penetration including mid-corridor floor check", () => {
        expect(isZonePermissive(AIRSPACE_ZONE_TYPE.NO_FLY_ZONE)).toBe(false);
        expect(isZonePermissive(AIRSPACE_ZONE_TYPE.HUB_CORRIDOR)).toBe(true);
        expect(
            isZonePermissive(AIRSPACE_ZONE_TYPE.HUB_CORRIDOR, AIRSPACE_RESTRICTION.PROHIBITED)
        ).toBe(false);

        // Takeoff/landing within 120m of corridor endpoint is forgiven below floor
        expect(
            evaluateAltitudePenetration({
                alt0: 10,
                alt1: 40,
                floorM: 30,
                ceilingM: 120,
                isPermissiveZone: true,
                isHubCorridorWithFloor: true,
                startD: 0,
                endD: 100,
                totalRouteDist: 2000,
            })
        ).toBe(false);

        // Mid-corridor dip below floor triggers penetration
        expect(
            evaluateAltitudePenetration({
                alt0: 20,
                alt1: 25,
                floorM: 30,
                ceilingM: 120,
                isPermissiveZone: true,
                isHubCorridorWithFloor: true,
                startD: 500,
                endD: 900,
                totalRouteDist: 2000,
            })
        ).toBe(true);
    });
});
