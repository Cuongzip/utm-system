import { describe, expect, it } from "vitest";
import type { Flight, Hub } from "@/types";
import {
    buildFlightsRenderSignature,
    buildHubCoordMap,
    computeHeadingArrowSegment,
    deduplicateCorridorPoints,
    resolveCorridorStyle,
    resolveFlightCorridorCoordinates,
} from "../flightCorridorBuilder";

const depHub: Hub = {
    id: "hub-dep",
    code: "HAN-N",
    name: "North Hub",
    location: { latitude: 21.03, longitude: 105.85 },
};

const arrHub: Hub = {
    id: "hub-arr",
    code: "HAN-S",
    name: "South Hub",
    location: { latitude: 21.05, longitude: 105.87 },
};

describe("flightCorridorBuilder", () => {
    it("snaps route start/end within 60m to departure and arrival hub coordinates", () => {
        const hubMap = buildHubCoordMap([depHub, arrHub]);
        const flight: Flight = {
            id: "f-1",
            departureHubId: "hub-dep",
            arrivalHubId: "hub-arr",
            plannedRoute: {
                type: "LineString",
                coordinates: [
                    [105.8501, 21.0301, 20],
                    [105.86, 21.04, 120],
                    [105.8699, 21.0499, 25],
                ],
            },
        };

        const coords = resolveFlightCorridorCoordinates(flight, hubMap);
        expect(coords).toHaveLength(3);
        expect(coords[0]).toEqual([105.85, 21.03, 20]);
        expect(coords[2]).toEqual([105.87, 21.05, 25]);
    });

    it("falls back to direct hub-to-hub corridor when plannedRoute is missing or malformed JSON", () => {
        const hubMap = buildHubCoordMap([depHub, arrHub]);
        const flight: Flight = {
            id: "f-2",
            departureHubId: "hub-dep",
            arrivalHubId: "hub-arr",
            plannedRoute: "{broken-json" as unknown as Flight["plannedRoute"],
        };

        const coords = resolveFlightCorridorCoordinates(flight, hubMap);
        expect(coords).toEqual([
            [105.85, 21.03, 10],
            [105.87, 21.05, 10],
        ]);
    });

    it("collapses vertical climb stacks in 2D while preserving distinct 3D climb vertices", () => {
        const raw = [
            [105.85, 21.03, 10],
            [105.85, 21.03, 100],
            [105.86, 21.04, 100],
        ];

        const pts2D = deduplicateCorridorPoints(raw, 80, false);
        expect(pts2D).toHaveLength(2);
        expect(pts2D[0].alt).toBe(100);

        const pts3D = deduplicateCorridorPoints(raw, 80, true);
        expect(pts3D).toHaveLength(3);
        expect(pts3D[0].alt).toBe(10);
        expect(pts3D[1].alt).toBe(100);
    });

    it("computes midpoint heading arrow only for horizontal legs longer than 160m", () => {
        const shortRoute = [
            { lng: 105.85, lat: 21.03, alt: 50 },
            { lng: 105.8502, lat: 21.0302, alt: 50 },
        ];
        expect(computeHeadingArrowSegment(shortRoute, true)).toBeNull();

        const longRoute = [
            { lng: 105.85, lat: 21.03, alt: 60 },
            { lng: 105.87, lat: 21.03, alt: 100 },
        ];
        const arrow = computeHeadingArrowSegment(longRoute, true);
        expect(arrow).not.toBeNull();
        expect(arrow!.from.lng).toBeCloseTo(105.85 + 0.02 * 0.42, 6);
        expect(arrow!.to.lng).toBeCloseTo(105.85 + 0.02 * 0.62, 6);
        expect(arrow!.from.alt).toBeCloseTo(60 + 40 * 0.42 + 0.5, 4);
    });

    it("resolves corridor style hierarchy and deterministic render signatures", () => {
        const dimmed = resolveCorridorStyle({
            isDimmed: true,
            isReference: false,
            isSelected: false,
            isConflictHighlighted: false,
            isForesightTracked: false,
        });
        const selected = resolveCorridorStyle({
            isDimmed: false,
            isReference: false,
            isSelected: true,
            isConflictHighlighted: false,
            isForesightTracked: false,
        });
        expect(selected.routeWidth).toBeGreaterThan(dimmed.routeWidth);
        expect(selected.routeAlpha).toBeGreaterThan(dimmed.routeAlpha);

        const sigA = buildFlightsRenderSignature({
            targetFlights: [{ id: "f-1", flightNumber: "VN-1" }],
            hubs: [depHub],
            sceneRevision: 1,
            activeOnly: false,
            dimUnselected: true,
            showRouteLabels: "all",
            routeStyle: "primary",
            highlightedFlightIds: new Set(["b", "a"]),
        });
        const sigB = buildFlightsRenderSignature({
            targetFlights: [{ id: "f-1", flightNumber: "VN-1" }],
            hubs: [depHub],
            sceneRevision: 1,
            activeOnly: false,
            dimUnselected: true,
            showRouteLabels: "all",
            routeStyle: "primary",
            highlightedFlightIds: new Set(["a", "b"]),
        });
        expect(sigA).toBe(sigB);
    });
});
