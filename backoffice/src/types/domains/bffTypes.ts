import type { CapabilityMap, StandardRole } from "@/utils/auth/rbac";
import type {
    AuthCapabilitiesVm,
    AuthenticatedUser as GeneratedAuthenticatedUser,
    DashboardSnapshotVm,
    DashboardSummaryVm,
    EntityCodeEntryVm,
    FlightReplayDossierVm,
    LiveAlertsFeedVm,
} from "@/generated/backoffice-bff/model";
import type { AirspaceZone, Drone, DroneCommand, Hub } from "./registryTypes";
import type { Flight, FlightConformance } from "./flightOpsTypes";
import type { AlertVm, Conflict, EmergencyIncidentVm, PendingConfirmationVm } from "./safetyTypes";
import type { SigmetAdvisory, TelemetryRecord } from "./telemetryAisSimTypes";

export type AuthenticatedUser = GeneratedAuthenticatedUser;
export type EntityCodeEntry = Omit<EntityCodeEntryVm, "id" | "code" | "name" | "status"> & {
    id: string;
    code?: string | null;
    name?: string | null;
    status?: string | null;
};
export type DashboardSnapshotSummary = Required<DashboardSummaryVm>;

export type LiveAlertsFeedResponse = Omit<
    LiveAlertsFeedVm,
    | "alerts"
    | "activeIncidents"
    | "pendingIncidents"
    | "flights"
    | "drones"
    | "hubs"
    | "degradedSources"
    | "asOf"
> & {
    alerts: AlertVm[];
    activeIncidents: EmergencyIncidentVm[];
    pendingIncidents: PendingConfirmationVm[];
    flights: Record<string, EntityCodeEntry>;
    drones: Record<string, EntityCodeEntry>;
    hubs: Record<string, EntityCodeEntry>;
    degradedSources: string[];
    asOf: string;
};

export type FlightReplayDossierResponse = Omit<
    FlightReplayDossierVm,
    | "flight"
    | "conformance"
    | "telemetry"
    | "commands"
    | "airspaceZones"
    | "conflicts"
    | "incidents"
    | "drone"
    | "hubs"
    | "degradedSources"
    | "asOf"
> & {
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
};

export type DashboardSnapshotResponse = Omit<
    DashboardSnapshotVm,
    | "flights"
    | "activeFlights"
    | "hubs"
    | "drones"
    | "airspaceZones"
    | "activeConflicts"
    | "activeIncidents"
    | "activeAlerts"
    | "weatherAlerts"
    | "summary"
    | "degradedSources"
    | "asOf"
> & {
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
};

export type AuthCapabilitiesResponse = Omit<
    AuthCapabilitiesVm,
    "user" | "roles" | "capabilities" | "asOf"
> & {
    user: AuthenticatedUser;
    roles: StandardRole[];
    capabilities: CapabilityMap;
    asOf: string;
};
