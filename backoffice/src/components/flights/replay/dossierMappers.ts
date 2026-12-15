import {
    AIRSPACE_ZONE_STATUS,
    type AirspaceZone,
    type Conflict,
    type Drone,
    type DroneCommand,
    type EmergencyIncidentVm,
    type Flight,
    type FlightReplayDossierResponse,
    type Hub,
} from "@/types";

export interface ResolvedReplayDossierAssets {
    flight: Flight;
    activeZones: AirspaceZone[];
    drone: Drone | null;
    allHubs: Hub[];
    departureHub: Hub | null;
    arrivalHub: Hub | null;
    relevantHubs: Hub[];
    hubCodeMap: Map<string, string>;
    sortedCommands: DroneCommand[];
    recordedConflicts: Conflict[];
    recordedIncidents: EmergencyIncidentVm[];
}

export function extractReplayDossierAssets(
    dossier: FlightReplayDossierResponse | null | undefined,
    fallbackFlight: Flight,
    fallbackHubs: Hub[] = [],
    fallbackDrones: Drone[] = []
): ResolvedReplayDossierAssets {
    const flight = dossier?.flight ?? fallbackFlight;
    const activeZones = (dossier?.airspaceZones ?? []).filter(
        (z) => z.status === AIRSPACE_ZONE_STATUS.ACTIVE
    );

    const mergedHubsById = new Map<string, Hub>();
    for (const h of fallbackHubs) {
        if (h.id) mergedHubsById.set(h.id, h);
    }
    for (const h of dossier?.hubs ?? []) {
        if (h.id) mergedHubsById.set(h.id, h);
    }
    const allHubs = Array.from(mergedHubsById.values());

    const drone = dossier?.drone ?? fallbackDrones.find((d) => d.id === flight.droneId) ?? null;
    const departureHub = flight.departureHubId
        ? (mergedHubsById.get(flight.departureHubId) ?? null)
        : null;
    const arrivalHub = flight.arrivalHubId
        ? (mergedHubsById.get(flight.arrivalHubId) ?? null)
        : null;

    const relevantHubIds = new Set<string>();
    if (flight.departureHubId) relevantHubIds.add(flight.departureHubId);
    if (flight.arrivalHubId) relevantHubIds.add(flight.arrivalHubId);
    const relevantHubs = allHubs.filter((h) => relevantHubIds.has(h.id));

    const hubCodeMap = new Map<string, string>();
    for (const h of allHubs) {
        if (h.id) hubCodeMap.set(h.id, h.code || h.name || h.id);
    }

    const sortedCommands = [...(dossier?.commands ?? [])].sort((a, b) => {
        const tA = Date.parse(a.issuedAt || a.createdOn || "") || 0;
        const tB = Date.parse(b.issuedAt || b.createdOn || "") || 0;
        return tB - tA;
    });

    const recordedConflicts = (dossier?.conflicts ?? []).filter(
        (c) => c.primaryFlightId === flight.id || c.secondaryFlightId === flight.id
    );

    const recordedIncidents = (dossier?.incidents ?? []).filter(
        (inc) => inc.flightId === flight.id
    );

    return {
        flight,
        activeZones,
        drone,
        allHubs,
        departureHub,
        arrivalHub,
        relevantHubs,
        hubCodeMap,
        sortedCommands,
        recordedConflicts,
        recordedIncidents,
    };
}
