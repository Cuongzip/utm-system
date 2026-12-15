import type { AirspaceZone } from "./airspace";
import type { AlertVm } from "./alert";
import type { AuthenticatedUser } from "./auth";
import type { Conflict } from "./conflict";
import type { Drone } from "./drone";
import type { DroneCommand } from "./droneCommand";
import type { EmergencyIncidentVm } from "./emergency";
import type { Flight, FlightConformance } from "./flight";
import type { Hub } from "./hub";
import type { PendingConfirmationVm } from "./liveAlert";
import type { TelemetryRecord } from "./telemetry";
import type { SigmetAdvisory } from "./weatherAis";
import type { CapabilityMap, StandardRole } from "@/utils/auth/rbac";

export interface EntityCodeEntry {
    id: string;
    code?: string | null;
    name?: string | null;
    status?: string | null;
}

export interface LiveAlertsFeedResponse {
    alerts: AlertVm[];
    activeIncidents: EmergencyIncidentVm[];
    pendingIncidents: PendingConfirmationVm[];
    flights: Record<string, EntityCodeEntry>;
    drones: Record<string, EntityCodeEntry>;
    hubs: Record<string, EntityCodeEntry>;
    degradedSources: string[];
    asOf: string;
}

export interface FlightReplayDossierResponse {
    flight: Flight;
    conformance: FlightConformance | null;
    telemetry: TelemetryRecord[];
    commands: DroneCommand[];
    airspaceZones: AirspaceZone[];
    conflicts: Conflict[];
    incidents: EmergencyIncidentVm[];
    drone: Drone | null;
    hubs: Hub[];
    degradedSources: string[];
    asOf: string;
}

export interface DashboardSnapshotSummary {
    totalFlights: number;
    activeFlights: number;
    totalHubs: number;
    onlineHubs: number;
    totalDrones: number;
    activeConflicts: number;
    activeIncidents: number;
    activeAlerts: number;
    weatherAlerts: number;
}

export interface DashboardSnapshotResponse {
    flights: Flight[];
    activeFlights: Flight[];
    hubs: Hub[];
    drones: Drone[];
    airspaceZones: AirspaceZone[];
    activeConflicts: Conflict[];
    activeIncidents: EmergencyIncidentVm[];
    activeAlerts: AlertVm[];
    weatherAlerts: SigmetAdvisory[];
    summary: DashboardSnapshotSummary;
    degradedSources: string[];
    asOf: string;
}

export interface AuthCapabilitiesResponse {
    user: AuthenticatedUser;
    roles: StandardRole[];
    capabilities: CapabilityMap;
    asOf: string;
}
