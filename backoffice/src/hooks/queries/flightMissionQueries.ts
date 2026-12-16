"use client";

import { useQuery } from "@tanstack/react-query";
import { getFlightBriefing } from "@/generated/external-ais-ai/api/pre-flight-briefing/pre-flight-briefing";
import { getConformance } from "@/generated/flight-ops/api/flight-conformance-monitoring/flight-conformance-monitoring";
import { checkFeasibility } from "@/generated/flight-ops/api/flight-feasibility-energy-evaluation/flight-feasibility-energy-evaluation";
import {
    getFlightById,
    getFlights,
} from "@/generated/flight-ops/api/flights-flight-plans/flights-flight-plans";
import {
    getExecutionPlan,
    getExecutionsByMissionId,
} from "@/generated/flight-ops/api/mission-executions/mission-executions";
import { getMissionById } from "@/generated/flight-ops/api/missions/missions";
import {
    getAllZones,
    getZoneById,
} from "@/generated/registry/api/airspace-geofencing-management/airspace-geofencing-management";
import { getSessionById, getSessionEvents } from "@/generated/simulation/api/simulation/simulation";
import { useAppLocale } from "@/i18n";
import { ensureArray, normalizeList } from "@/services/apiClient";
import {
    FLIGHT_STATUS,
    SIMULATION_STATUS,
    type AirspaceZone,
    type Flight,
    type FlightStatus,
    type Mission,
    type MissionExecutionPlan,
    type SimulationSession,
} from "@/types";
import { QUERY_KEYS } from "../useQueryKeys";

export function useFlightsAll(refetchIntervalMs?: number | false, enabled = true) {
    return useQuery({
        queryKey: QUERY_KEYS.flightsAll,
        queryFn: async (): Promise<Flight[]> =>
            normalizeList<Flight>(
                (await getFlights({ limit: 0 })) as { items?: Flight[]; total?: number }
            ).items,
        enabled,
        staleTime: refetchIntervalMs ? 0 : 1000 * 15,
        refetchInterval: enabled ? refetchIntervalMs : false,
    });
}

export function useFlightsByStatuses(
    statuses: readonly FlightStatus[],
    refetchIntervalMs?: number | false,
    enabled = true
) {
    const statusParam = statuses.join(",");
    return useQuery({
        queryKey: QUERY_KEYS.flightsByStatus(statusParam),
        queryFn: async (): Promise<Flight[]> =>
            normalizeList<Flight>(
                (await getFlights({ status: statusParam, limit: 0 })) as {
                    items?: Flight[];
                    total?: number;
                }
            ).items,
        enabled: enabled && statuses.length > 0,
        staleTime: refetchIntervalMs ? 0 : 1000 * 15,
        refetchInterval: enabled ? refetchIntervalMs : false,
    });
}

export function useFlightDetail(flightId: string, refetchIntervalMs?: number | false) {
    return useQuery({
        queryKey: QUERY_KEYS.flightDetail(flightId),
        queryFn: async () => (await getFlightById(flightId)) as Flight,
        enabled: Boolean(flightId),
        staleTime: refetchIntervalMs ? 0 : undefined,
        refetchInterval: (query) => {
            if (!refetchIntervalMs) return false;
            const status = query.state.data?.status;
            if (
                status === FLIGHT_STATUS.COMPLETED ||
                status === FLIGHT_STATUS.CANCELLED ||
                status === FLIGHT_STATUS.EMERGENCY_LANDING
            ) {
                return false;
            }
            return refetchIntervalMs;
        },
    });
}

export function useFlightFeasibility(flightId?: string | null, enabled = true) {
    const locale = useAppLocale();
    return useQuery({
        queryKey: QUERY_KEYS.flightFeasibility(flightId ?? "", locale),
        queryFn: () => checkFeasibility(flightId!, {}),
        enabled: Boolean(flightId) && enabled,
        staleTime: 1000 * 30,
        retry: false,
    });
}

export function useFlightConformance(
    flightId?: string | null,
    enabled = true,
    refetchInterval: number | false = 5000
) {
    return useQuery({
        queryKey: QUERY_KEYS.flightConformance(flightId ?? ""),
        queryFn: () => getConformance(flightId!),
        enabled: Boolean(flightId) && enabled,
        refetchInterval: enabled ? refetchInterval : false,
        retry: false,
    });
}

export function useFlightBriefing(flightId?: string | null, enabled = true) {
    const locale = useAppLocale();
    return useQuery({
        queryKey: QUERY_KEYS.flightBriefing(flightId ?? "", locale),
        queryFn: () => getFlightBriefing(flightId!),
        enabled: Boolean(flightId) && enabled,
        staleTime: 1000 * 30,
        retry: false,
    });
}

export function useAirspaceAll() {
    return useQuery({
        queryKey: QUERY_KEYS.airspace,
        queryFn: async (): Promise<AirspaceZone[]> =>
            normalizeList<AirspaceZone>(
                (await getAllZones({ limit: 0 })) as { items?: AirspaceZone[]; total?: number }
            ).items,
        staleTime: 1000 * 60,
    });
}

export function useAirspaceDetail(zoneId: string) {
    return useQuery({
        queryKey: QUERY_KEYS.airspaceDetail(zoneId),
        queryFn: async () => (await getZoneById(zoneId)) as AirspaceZone,
        enabled: Boolean(zoneId),
    });
}

export function useMissionDetail(missionId: string) {
    return useQuery({
        queryKey: QUERY_KEYS.missionDetail(missionId),
        queryFn: async () => (await getMissionById(missionId)) as Mission,
        enabled: Boolean(missionId),
    });
}

export function useMissionExecutionPlan(
    missionId?: string | null,
    enabled = true,
    autoSplitByRange = false
) {
    return useQuery({
        queryKey: QUERY_KEYS.missionExecutionPlan(missionId ?? "", autoSplitByRange),
        queryFn: async () =>
            (await getExecutionPlan(
                missionId!,
                autoSplitByRange ? { autoSplitByRange: true } : undefined
            )) as unknown as MissionExecutionPlan,
        enabled: Boolean(missionId) && enabled,
        staleTime: 1000 * 10,
    });
}

export function useMissionExecutions(missionId?: string | null, enabled = true) {
    return useQuery({
        queryKey: QUERY_KEYS.missionExecutions(missionId ?? ""),
        queryFn: async () => ensureArray(await getExecutionsByMissionId(missionId!)),
        enabled: Boolean(missionId) && enabled,
        staleTime: 1000 * 15,
    });
}

export function useSimulationDetail(sessionId: string) {
    return useQuery({
        queryKey: QUERY_KEYS.simulationDetail(sessionId),
        queryFn: async () => (await getSessionById(sessionId)) as SimulationSession,
        enabled: Boolean(sessionId),
        refetchInterval: (query) => {
            const status = String(query.state.data?.status ?? "").toLowerCase();
            return status === SIMULATION_STATUS.RUNNING ? 2000 : false;
        },
    });
}

export function useSimulationEvents(sessionId: string, enabled = true) {
    return useQuery({
        queryKey: QUERY_KEYS.simulationEvents(sessionId),
        queryFn: async () => ensureArray(await getSessionEvents(sessionId)),
        enabled: Boolean(sessionId) && enabled,
        refetchInterval: enabled ? 2000 : false,
    });
}
