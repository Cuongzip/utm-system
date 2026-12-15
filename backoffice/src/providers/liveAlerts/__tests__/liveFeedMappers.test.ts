import { describe, expect, it } from "vitest";
import { buildLiveFeedEntityMap, buildLiveFeedFlightStatusMap } from "../liveFeedMappers";
import { normalizeAlertItem, normalizeIncidentItem, normalizePendingItem } from "../normalizers";
import type {
    AlertVm,
    EmergencyIncidentVm,
    LiveAlertsFeedResponse,
    PendingConfirmationVm,
} from "@/types";

describe("LiveAlertsProvider BFF live-feed mappers", () => {
    const sampleFeed: LiveAlertsFeedResponse = {
        alerts: [
            {
                id: "alert-1",
                alertType: "GEOFENCE_BREACH",
                severity: "CRITICAL",
                status: "ACTIVE",
                flightId: "Flight-UUID-1",
                droneId: "Drone-UUID-1",
                hubId: "Hub-UUID-1",
                message: "Aircraft breached zone near Hub-UUID-1",
                createdOn: "2026-12-16T05:00:00Z",
            } as AlertVm,
        ],
        activeIncidents: [
            {
                id: "inc-1",
                flightId: "Flight-UUID-1",
                droneId: "Drone-UUID-1",
                emergencyType: "battery_low",
                severity: "critical",
                status: "active",
                responseAction: "RTH",
                detectedAt: "2026-12-16T05:01:00Z",
            } as EmergencyIncidentVm,
        ],
        pendingIncidents: [
            {
                incidentId: "inc-2",
                incident: {
                    id: "inc-2",
                    flightId: "Flight-UUID-2",
                    droneId: "Drone-UUID-2",
                    emergencyType: "signal_lost",
                    severity: "emergency",
                    status: "pending_confirmation",
                    responseAction: "LAND",
                } as EmergencyIncidentVm,
                protocol: {
                    id: "proto-1",
                    name: "C2 Link Failsafe",
                    emergencyType: "signal_lost",
                    severity: "emergency",
                    responseAction: "LAND",
                    isActive: true,
                },
                timeoutAt: "2026-12-16T05:05:00Z",
            } as PendingConfirmationVm,
        ],
        flights: {
            "Flight-UUID-1": {
                id: "Flight-UUID-1",
                code: "FLT-2026-001",
                name: "FLT-2026-001",
                status: "active",
            },
            "Flight-UUID-2": {
                id: "Flight-UUID-2",
                code: "FLT-2026-002",
                name: "FLT-2026-002",
                status: "completed",
            },
        },
        drones: {
            "Drone-UUID-1": {
                id: "Drone-UUID-1",
                code: "VN-UAV-001",
                name: "Matrice 350",
                status: "in_flight",
            },
            "Drone-UUID-2": {
                id: "Drone-UUID-2",
                code: null,
                name: "Matrice 30",
                status: "available",
            },
        },
        hubs: {
            "Hub-UUID-1": {
                id: "Hub-UUID-1",
                code: "HUB-SGN-01",
                name: "Saigon Central Hub",
                status: "active",
            },
        },
        degradedSources: [],
        asOf: "2026-12-16T05:02:00Z",
    };

    it("builds case-insensitive entity code map with name fallback from BFF feed", () => {
        const entityMap = buildLiveFeedEntityMap(sampleFeed);

        expect(entityMap.get("Flight-UUID-1")).toBe("FLT-2026-001");
        expect(entityMap.get("flight-uuid-1")).toBe("FLT-2026-001");
        expect(entityMap.get("Drone-UUID-1")).toBe("VN-UAV-001");
        expect(entityMap.get("Drone-UUID-2")).toBe("Matrice 30");
        expect(entityMap.get("hub-uuid-1")).toBe("HUB-SGN-01");
    });

    it("builds flight status map to route active flights to cockpit and terminal flights to replay", () => {
        const flightStatusMap = buildLiveFeedFlightStatusMap(sampleFeed);

        const activeItem = normalizeAlertItem(sampleFeed.alerts[0], flightStatusMap);
        expect(activeItem.actionUrl).toBe("/dashboard/flights/Flight-UUID-1/cockpit");

        const terminalAlert = { ...sampleFeed.alerts[0], id: "alert-2", flightId: "Flight-UUID-2" };
        const terminalItem = normalizeAlertItem(terminalAlert, flightStatusMap);
        expect(terminalItem.actionUrl).toBe("/dashboard/flights/Flight-UUID-2");
    });

    it("normalizes active and pending emergency incidents with resolved drone codes", () => {
        const entityMap = buildLiveFeedEntityMap(sampleFeed);
        const ctx = {
            locale: "en" as const,
            entityMap,
            fallbackAlertTitle: "Alert",
            fallbackAirspaceAnomaly: "Anomaly",
            fallbackEmergencyTitle: "Emergency",
            formatAlertDetected: (type: string) => `Alert: ${type}`,
            formatFailsafeRequired: (drone: string, action: string) => `${drone}:${action}`,
            formatConfirmTitle: (proto: string) => `Confirm ${proto}`,
            formatConfirmMessage: (action: string, drone: string) => `${action} on ${drone}`,
            actionViewFlight: "View Flight",
            actionViewDrone: "View Drone",
            actionViewConflicts: "View Conflicts",
            actionConfirmAction: "Confirm Action",
            actionManageIncident: "Manage Incident",
        };

        const incidentItem = normalizeIncidentItem(sampleFeed.activeIncidents[0], ctx);
        expect(incidentItem.message).toContain("VN-UAV-001");
        expect(incidentItem.source).toBe("emergency");

        const pendingItem = normalizePendingItem(sampleFeed.pendingIncidents[0], ctx);
        expect(pendingItem.id).toBe("inc-2");
        expect(pendingItem.message).toContain("Matrice 30");
    });

    it("returns empty maps when feed has no resolved entities", () => {
        expect(buildLiveFeedEntityMap(null).size).toBe(0);
        expect(buildLiveFeedFlightStatusMap(undefined).size).toBe(0);
    });
});
