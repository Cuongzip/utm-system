import { describe, expect, it } from "vitest";
import { FLIGHT_STATUS, HUB_STATUS, type DroneCommand, type Hub } from "@/types";
import {
    buildDivertHubOptions,
    buildRtlCommandParameters,
    clampAdjustedAltitude,
    parseDivertParameters,
    validateAltitudeCommandInput,
    validateSpeedCommandInput,
} from "../cockpitCommandHelpers";
import { parseActiveC2Target, parseContingencyRouteCoords } from "../cockpitTargetUtils";

const hubs: Hub[] = [
    {
        id: "hub-home",
        code: "HAN-01",
        name: "Hanoi Central",
        status: HUB_STATUS.ACTIVE,
        location: { latitude: 21.0285, longitude: 105.8542 },
    },
    {
        id: "hub-dest",
        code: "HAN-02",
        name: "Hanoi West",
        status: HUB_STATUS.ACTIVE,
        location: { latitude: 21.035, longitude: 105.78 },
    },
    {
        id: "hub-alt",
        code: "HAN-03",
        name: "Hanoi East",
        status: HUB_STATUS.ACTIVE,
        location: { latitude: 21.04, longitude: 105.91 },
    },
    {
        id: "hub-off",
        code: "HAN-99",
        name: "Offline Pad",
        status: HUB_STATUS.INACTIVE,
        location: { latitude: 21.05, longitude: 105.92 },
    },
];

describe("cockpitCommandHelpers & cockpitTargetUtils", () => {
    it("clamps altitude adjustments to [15, maxAltitudeM] and falls back on non-numeric input", () => {
        expect(clampAdjustedAltitude("100", 20, 80, 400)).toBe(120);
        expect(clampAdjustedAltitude("20", -20, 80, 400)).toBe(15);
        expect(clampAdjustedAltitude("390", 50, 80, 400)).toBe(400);
        expect(clampAdjustedAltitude("abc", 10, 80, 400)).toBe(90);
    });

    it("validates altitude and speed command inputs with 0.1 rounding and strict bounds", () => {
        expect(validateAltitudeCommandInput("120.46", 400)).toEqual({
            ok: true,
            roundedAltitudeM: 120.5,
        });
        expect(validateAltitudeCommandInput("5", 400)).toEqual({
            ok: false,
            maxCeilingRounded: 400,
        });
        expect(validateSpeedCommandInput("14.24", 25)).toEqual({
            ok: true,
            roundedSpeedMs: 14.2,
        });
        expect(validateSpeedCommandInput("40", 25)).toEqual({
            ok: false,
            maxSpeedRounded: 25,
        });
    });

    it("builds RTL command payload with 40m safety floor and parses divert parameters safely", () => {
        const rtlJson = buildRtlCommandParameters(hubs[0], 12, 60);
        expect(JSON.parse(rtlJson!)).toEqual({
            latitude: 21.0285,
            longitude: 105.8542,
            altitude: 40,
            targetHubId: "hub-home",
        });

        expect(
            parseDivertParameters(JSON.stringify({ targetHubId: "hub-alt", reason: "weather" }))
        ).toEqual({ targetHubId: "hub-alt", reason: "weather" });
        expect(parseDivertParameters(JSON.stringify({ latitude: 21.0 }))).toBeNull();
        expect(parseDivertParameters("{malformed")).toBeNull();
    });

    it("filters divert hub options to exclude arrival and inactive hubs with distance suffixes", () => {
        const opts = buildDivertHubOptions(
            hubs,
            "hub-dest",
            { latitude: 21.03, longitude: 105.85 },
            "Select alternate..."
        );
        expect(opts.map((o) => o.value)).toEqual(["", "hub-home", "hub-alt"]);
        expect(opts[2].label).toContain("HAN-03: Hanoi East");
        expect(opts[2].label).toContain("·");
    });

    it("parses active C2 GOTO/RTL/DIVERT targets and contingency route coordinates", () => {
        const divertCmd: DroneCommand = {
            id: "cmd-1",
            commandType: "GOTO",
            status: "completed",
            parameters: JSON.stringify({ targetHubId: "hub-alt", altitude: 90 }),
        };
        const divertTarget = parseActiveC2Target(
            [divertCmd],
            { status: FLIGHT_STATUS.DIVERTED, cruisingAltitudeM: 100, departureHubId: "hub-home" },
            hubs
        );
        expect(divertTarget).toEqual({
            latitude: 21.04,
            longitude: 105.91,
            altitude: 20,
            label: "DIVERT • HAN-03",
        });

        const coords = parseContingencyRouteCoords(
            {
                coordinates: [
                    [105.85, 21.03, 50],
                    [105.87, 21.04],
                ],
            },
            75
        );
        expect(coords).toEqual([
            [105.85, 21.03, 50],
            [105.87, 21.04, 75],
        ]);
    });
});
