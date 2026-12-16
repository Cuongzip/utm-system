import { describe, expect, it } from "vitest";
import { HUB_STATUS, type Hub } from "@/types";
import {
    buildVertiportDraftGeometry,
    computeVertiportHubGeometries,
    getHubStatusPalette,
} from "../vertiportGeometryBuilder";

function makeHub(overrides: Partial<Hub> & { id: string }): Hub {
    return {
        code: "HAN-01",
        name: "Hanoi Vertiport",
        status: HUB_STATUS.ACTIVE,
        location: { latitude: 21.0285, longitude: 105.8542 },
        airspaceRadius: 1500,
        airspaceFloor: 0,
        airspaceCeiling: 120,
        ...overrides,
    };
}

describe("vertiportGeometryBuilder", () => {
    it("generates closed geodesic FATO/TLOF boundary rings and preserves 0m sea-level floor", () => {
        const [geom] = computeVertiportHubGeometries([makeHub({ id: "h-1" })], null, null, false);
        expect(geom.floorM).toBe(0);
        expect(geom.ceilingM).toBe(120);
        expect(geom.radiusM).toBe(1500);
        expect(geom.ringDegrees.length).toBeGreaterThanOrEqual(128);
        expect(geom.ringDegrees[0]).toBeCloseTo(geom.ringDegrees[geom.ringDegrees.length - 2], 5);
        expect(geom.ringDegrees[1]).toBeCloseTo(geom.ringDegrees[geom.ringDegrees.length - 1], 5);
    });

    it("skips a hub currently being edited when draft preview is active", () => {
        const hubs = [makeHub({ id: "h-1" }), makeHub({ id: "h-2", code: "HAN-02" })];
        const geoms = computeVertiportHubGeometries(hubs, null, "h-1", true);
        expect(geoms.map((g) => g.hub.id)).toEqual(["h-2"]);
    });

    it("stacks collocated hubs with (+N) label and offsets labels away from nearby neighbors", () => {
        const hubs = [
            makeHub({ id: "h-1", code: "PAD-A", location: { latitude: 21.02, longitude: 105.85 } }),
            makeHub({ id: "h-2", code: "PAD-B", location: { latitude: 21.02, longitude: 105.85 } }),
            makeHub({ id: "h-3", code: "PAD-C", location: { latitude: 21.02, longitude: 105.87 } }),
        ];

        const geoms = computeVertiportHubGeometries(hubs, "h-2", null, false);
        const g1 = geoms.find((g) => g.hub.id === "h-1")!;
        const g2 = geoms.find((g) => g.hub.id === "h-2")!;
        const g3 = geoms.find((g) => g.hub.id === "h-3")!;

        expect(g1.showHubLabel).toBe(false);
        expect(g2.showHubLabel).toBe(true);
        expect(g2.labelText).toBe("PAD-B (+1)");
        expect(g3.hasNeighbors).toBe(true);
        expect(g3.horizontalAnchor).toBe("left");
        expect(g3.offsetX).toBe(22);
    });

    it("validates draft coordinates and clamps minimum radius and ceiling clearance", () => {
        expect(buildVertiportDraftGeometry(null)).toBeNull();
        expect(
            buildVertiportDraftGeometry({ latitude: 95, longitude: 105.8, airspaceRadius: 1000 })
        ).toBeNull();

        const draft = buildVertiportDraftGeometry({
            latitude: 21.03,
            longitude: 105.85,
            airspaceRadius: 10,
            airspaceFloor: 80,
            airspaceCeiling: 80,
            code: "NEW-1",
        });
        expect(draft).not.toBeNull();
        expect(draft?.radiusM).toBe(50);
        expect(draft?.floorM).toBe(80);
        expect(draft?.ceilingM).toBe(90);
        expect(draft?.labelText).toBe("NEW-1");
        expect(getHubStatusPalette(HUB_STATUS.MAINTENANCE, true).icon).toBe("#fbbf24");
    });
});
