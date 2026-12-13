import { describe, expect, it } from "vitest";
import {
    AIRSPACE_RESTRICTION,
    AIRSPACE_ZONE_TYPE,
    VERTICAL_REFERENCE_TYPE,
    type AirspaceZone,
} from "@/types";
import { computeAirspaceCrossings } from "../computeAirspaceCrossings";

function makeSquareZone(
    overrides: Partial<AirspaceZone> & {
        id: string;
        minLng: number;
        maxLng: number;
        minLat: number;
        maxLat: number;
    }
): AirspaceZone {
    const { minLng, maxLng, minLat, maxLat, ...rest } = overrides;
    return {
        name: "Test Zone",
        code: "TST-01",
        zoneType: AIRSPACE_ZONE_TYPE.NO_FLY_ZONE,
        altitudeFloor: 0,
        altitudeCeiling: 120,
        verticalReference: VERTICAL_REFERENCE_TYPE.AGL,
        geometry: {
            type: "Polygon",
            coordinates: [
                [
                    [minLng, minLat],
                    [maxLng, minLat],
                    [maxLng, maxLat],
                    [minLng, maxLat],
                    [minLng, minLat],
                ],
            ],
        },
        ...rest,
    };
}

describe("computeAirspaceCrossings", () => {
    it("returns empty array for empty or single-point routes and empty zones", () => {
        const zone = makeSquareZone({
            id: "z-1",
            minLng: 105.8,
            maxLng: 105.82,
            minLat: 21.0,
            maxLat: 21.02,
        });
        expect(computeAirspaceCrossings([], [zone])).toEqual([]);
        expect(
            computeAirspaceCrossings(
                [{ point: { latitude: 21.01, longitude: 105.81, altitude: 60 }, distance: 0 }],
                [zone]
            )
        ).toEqual([]);
        expect(
            computeAirspaceCrossings(
                [
                    { point: { latitude: 21.01, longitude: 105.79, altitude: 60 }, distance: 0 },
                    { point: { latitude: 21.01, longitude: 105.83, altitude: 60 }, distance: 4000 },
                ],
                []
            )
        ).toEqual([]);
    });

    it("detects crossing and penetration of a restrictive no-fly zone", () => {
        const nfz = makeSquareZone({
            id: "nfz-1",
            name: "Ba Dinh NFZ",
            minLng: 105.81,
            maxLng: 105.83,
            minLat: 21.0,
            maxLat: 21.02,
            altitudeFloor: 0,
            altitudeCeiling: 120,
        });

        const segments = [
            { point: { latitude: 21.01, longitude: 105.8, altitude: 60 }, distance: 0 },
            { point: { latitude: 21.01, longitude: 105.84, altitude: 60 }, distance: 4000 },
        ];

        const bands = computeAirspaceCrossings(segments, [nfz]);
        expect(bands).toHaveLength(1);
        expect(bands[0]).toMatchObject({
            zoneId: "nfz-1",
            zoneName: "Ba Dinh NFZ",
            zoneType: AIRSPACE_ZONE_TYPE.NO_FLY_ZONE,
            floorM: 0,
            ceilingM: 120,
            isPenetrated: true,
        });
        expect(bands[0].startDistanceM).toBeCloseTo(1000, -1);
        expect(bands[0].endDistanceM).toBeCloseTo(3000, -1);
    });

    it("marks crossing as non-penetrated when flying above a restrictive zone ceiling", () => {
        const nfz = makeSquareZone({
            id: "nfz-low",
            minLng: 105.81,
            maxLng: 105.83,
            minLat: 21.0,
            maxLat: 21.02,
            altitudeFloor: 0,
            altitudeCeiling: 50,
        });

        const segments = [
            { point: { latitude: 21.01, longitude: 105.8, altitude: 100 }, distance: 0 },
            { point: { latitude: 21.01, longitude: 105.84, altitude: 100 }, distance: 4000 },
        ];

        const bands = computeAirspaceCrossings(segments, [nfz]);
        expect(bands).toHaveLength(1);
        expect(bands[0].isPenetrated).toBe(false);
    });

    it("does not mark permissive controlled/corridor zone as penetrated when within ceiling", () => {
        const corridor = makeSquareZone({
            id: "corridor-1",
            name: "Hub Corridor North",
            zoneType: AIRSPACE_ZONE_TYPE.HUB_CORRIDOR,
            restriction: AIRSPACE_RESTRICTION.NO_RESTRICTION,
            minLng: 105.81,
            maxLng: 105.83,
            minLat: 21.0,
            maxLat: 21.02,
            altitudeFloor: 30,
            altitudeCeiling: 120,
        });

        const safeRoute = [
            { point: { latitude: 21.01, longitude: 105.8, altitude: 80 }, distance: 0 },
            { point: { latitude: 21.01, longitude: 105.84, altitude: 80 }, distance: 4000 },
        ];
        const safeBands = computeAirspaceCrossings(safeRoute, [corridor]);
        expect(safeBands).toHaveLength(1);
        expect(safeBands[0].isPenetrated).toBe(false);

        const highRoute = [
            { point: { latitude: 21.01, longitude: 105.8, altitude: 150 }, distance: 0 },
            { point: { latitude: 21.01, longitude: 105.84, altitude: 150 }, distance: 4000 },
        ];
        const highBands = computeAirspaceCrossings(highRoute, [corridor]);
        expect(highBands).toHaveLength(1);
        expect(highBands[0].isPenetrated).toBe(true);
    });

    it("ignores zones completely outside route bounding box", () => {
        const farZone = makeSquareZone({
            id: "far-1",
            minLng: 106.5,
            maxLng: 106.6,
            minLat: 10.7,
            maxLat: 10.8,
        });

        const segments = [
            { point: { latitude: 21.01, longitude: 105.8, altitude: 60 }, distance: 0 },
            { point: { latitude: 21.01, longitude: 105.84, altitude: 60 }, distance: 4000 },
        ];

        expect(computeAirspaceCrossings(segments, [farZone])).toEqual([]);
    });
});
