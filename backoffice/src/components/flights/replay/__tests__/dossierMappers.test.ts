import { describe, expect, it } from "vitest";
import { extractReplayDossierAssets } from "../dossierMappers";
import type {
    AirspaceZone,
    Conflict,
    Drone,
    DroneCommand,
    EmergencyIncidentVm,
    Flight,
    FlightReplayDossierResponse,
    Hub,
} from "@/types";

describe("extractReplayDossierAssets", () => {
    const baseFlight = {
        id: "flight-100",
        flightNumber: "FLT-100",
        status: "completed",
        droneId: "drone-100",
        departureHubId: "hub-dep",
        arrivalHubId: "hub-arr",
    } as Flight;

    const dossier: FlightReplayDossierResponse = {
        flight: baseFlight,
        conformance: null,
        telemetry: [],
        commands: [
            {
                id: "cmd-old",
                commandType: "HOVER",
                issuedAt: "2026-12-16T04:00:00Z",
            } as DroneCommand,
            {
                id: "cmd-new",
                commandType: "RTL",
                issuedAt: "2026-12-16T04:05:00Z",
            } as DroneCommand,
        ],
        airspaceZones: [
            { id: "zone-active", status: "active" } as AirspaceZone,
            { id: "zone-inactive", status: "inactive" } as AirspaceZone,
        ],
        conflicts: [
            {
                id: "cnf-1",
                primaryFlightId: "flight-100",
                secondaryFlightId: "flight-200",
            } as Conflict,
            {
                id: "cnf-2",
                primaryFlightId: "flight-300",
                secondaryFlightId: "flight-400",
            } as Conflict,
        ],
        incidents: [
            { id: "inc-1", flightId: "flight-100", droneId: "drone-100" } as EmergencyIncidentVm,
            { id: "inc-2", flightId: "flight-999", droneId: "drone-100" } as EmergencyIncidentVm,
        ],
        drone: { id: "drone-100", registrationNumber: "VN-UAV-100" } as Drone,
        hubs: [
            { id: "hub-dep", code: "HUB-SGN-01", name: "Departure Hub" } as Hub,
            { id: "hub-arr", code: "HUB-SGN-02", name: "Arrival Hub" } as Hub,
            { id: "hub-alt", code: "HUB-SGN-03", name: "Alternate Hub" } as Hub,
        ],
        degradedSources: [],
        asOf: "2026-12-16T04:10:00Z",
    };

    it("maps dossier assets, filters active zones and flight-scoped safety events, and sorts commands descending", () => {
        const assets = extractReplayDossierAssets(dossier, baseFlight);

        expect(assets.activeZones.map((z) => z.id)).toEqual(["zone-active"]);
        expect(assets.drone?.registrationNumber).toBe("VN-UAV-100");
        expect(assets.departureHub?.code).toBe("HUB-SGN-01");
        expect(assets.arrivalHub?.code).toBe("HUB-SGN-02");
        expect(assets.relevantHubs.map((h) => h.id)).toEqual(["hub-dep", "hub-arr"]);
        expect(assets.hubCodeMap.get("hub-alt")).toBe("HUB-SGN-03");
        expect(assets.sortedCommands.map((c) => c.id)).toEqual(["cmd-new", "cmd-old"]);
        expect(assets.recordedConflicts.map((c) => c.id)).toEqual(["cnf-1"]);
        expect(assets.recordedIncidents.map((i) => i.id)).toEqual(["inc-1"]);
    });

    it("falls back cleanly to provided flight, hubs, and drones while dossier is loading", () => {
        const fallbackHubs = [{ id: "hub-dep", code: "HUB-DEP" } as Hub];
        const fallbackDrones = [{ id: "drone-100", registrationNumber: "VN-FALLBACK" } as Drone];

        const assets = extractReplayDossierAssets(
            undefined,
            baseFlight,
            fallbackHubs,
            fallbackDrones
        );

        expect(assets.flight.id).toBe("flight-100");
        expect(assets.drone?.registrationNumber).toBe("VN-FALLBACK");
        expect(assets.departureHub?.code).toBe("HUB-DEP");
        expect(assets.sortedCommands).toEqual([]);
        expect(assets.recordedConflicts).toEqual([]);
        expect(assets.recordedIncidents).toEqual([]);
    });
});
