"use client";

import { useQuery } from "@tanstack/react-query";
import { getActiveAlerts } from "@/generated/safety/api/alerts-monitoring/alerts-monitoring";
import {
    getActiveConflicts,
    getAllConflicts,
    getResolutionAdvice,
} from "@/generated/safety/api/conflicts/conflicts";
import { getIncidentBlackbox } from "@/generated/safety/api/emergency-blackbox/emergency-blackbox";
import { getConfig as getEmergencyConfig } from "@/generated/safety/api/emergency-configuration/emergency-configuration";
import {
    getActiveIncidents,
    getIncident,
    getIncidents,
    getPendingConfirmations,
} from "@/generated/safety/api/emergency-incidents/emergency-incidents";
import { getProtocols } from "@/generated/safety/api/emergency-protocols/emergency-protocols";
import {
    getStats as getEmergencyStats,
    getTrends as getEmergencyTrends,
} from "@/generated/safety/api/emergency-statistics/emergency-statistics";
import { cleanQueryParams, ensureArray } from "@/services/apiClient";
import type {
    AlertVm,
    BlackboxEntryVm,
    Conflict,
    ConflictQueryParams,
    ConflictResolutionAdvice,
    EmergencyIncidentVm,
    EmergencyProtocolVm,
    EmergencyStatsQueryParams,
    EmergencyStatsVm,
    EmergencyTrendsQueryParams,
    IncidentPageVm,
    IncidentQueryParams,
    PendingConfirmationVm,
} from "@/types";
import { QUERY_KEYS } from "../useQueryKeys";
import { useStomp } from "../useStomp";
import { useHydratedQuery } from "./useHydratedQuery";

const WS_CONNECTED_ALERTS_POLL_MS = 30_000;
const WS_CONNECTED_EMERGENCY_POLL_MS = 30_000;
const WS_CONNECTED_CONFLICTS_POLL_MS = 10_000;

export function useActiveAlerts(refetchInterval?: number | false) {
    const { isConnected: alertConnected } = useStomp({ service: "alert", autoConnect: false });
    return useHydratedQuery({
        queryKey: QUERY_KEYS.alertsActive,
        queryFn: async () => ensureArray((await getActiveAlerts()) as AlertVm[]),
        refetchInterval:
            refetchInterval !== undefined
                ? refetchInterval
                : alertConnected
                  ? WS_CONNECTED_ALERTS_POLL_MS
                  : 5000,
    });
}

export function useConflictsActive(refetchInterval?: number | false) {
    const { isConnected: alertConnected } = useStomp({ service: "alert", autoConnect: false });
    return useHydratedQuery({
        queryKey: QUERY_KEYS.conflictsActive,
        queryFn: async () => ensureArray((await getActiveConflicts()) as Conflict[]),
        refetchInterval:
            refetchInterval !== undefined
                ? refetchInterval
                : alertConnected
                  ? WS_CONNECTED_CONFLICTS_POLL_MS
                  : 3000,
    });
}

export function useConflictsAll(
    params?: ConflictQueryParams,
    refetchInterval: number | false = 5000
) {
    return useQuery({
        queryKey: QUERY_KEYS.conflictsList(params),
        queryFn: async () =>
            ensureArray((await getAllConflicts(cleanQueryParams(params))) as Conflict[]),
        staleTime: 1000 * 15,
        refetchInterval,
    });
}

export function useConflictAdvice(conflictId?: string | null, enabled = true) {
    return useQuery({
        queryKey: QUERY_KEYS.conflictAdvice(conflictId ?? ""),
        queryFn: async () =>
            (await getResolutionAdvice(conflictId!)) as unknown as ConflictResolutionAdvice,
        enabled: Boolean(conflictId) && enabled,
        staleTime: 1000 * 15,
        retry: false,
    });
}

export function useEmergencyStats(refetchInterval?: number | false) {
    const { isConnected: emergencyConnected } = useStomp({
        service: "emergency",
        autoConnect: false,
    });
    return useQuery({
        queryKey: QUERY_KEYS.emergencyStats,
        queryFn: async () => (await getEmergencyStats()) as unknown as EmergencyStatsVm,
        refetchInterval:
            refetchInterval !== undefined
                ? refetchInterval
                : emergencyConnected
                  ? WS_CONNECTED_EMERGENCY_POLL_MS
                  : 5000,
    });
}

export function useEmergencyStatsRange(params?: EmergencyStatsQueryParams, enabled = true) {
    return useQuery({
        queryKey: QUERY_KEYS.emergencyStatsRange(params),
        queryFn: async () =>
            (await getEmergencyStats(cleanQueryParams(params))) as unknown as EmergencyStatsVm,
        staleTime: 1000 * 30,
        enabled,
    });
}

export function useEmergencyActiveIncidents(refetchInterval?: number | false) {
    const { isConnected: emergencyConnected } = useStomp({
        service: "emergency",
        autoConnect: false,
    });
    return useHydratedQuery({
        queryKey: QUERY_KEYS.emergencyActive,
        queryFn: async () => ensureArray((await getActiveIncidents()) as EmergencyIncidentVm[]),
        refetchInterval:
            refetchInterval !== undefined
                ? refetchInterval
                : emergencyConnected
                  ? WS_CONNECTED_EMERGENCY_POLL_MS
                  : 3000,
    });
}

export function useEmergencyPendingConfirmations(enabled = true, refetchInterval?: number | false) {
    const { isConnected: emergencyConnected } = useStomp({
        service: "emergency",
        autoConnect: false,
    });
    return useHydratedQuery({
        queryKey: QUERY_KEYS.emergencyPending,
        queryFn: async () =>
            ensureArray((await getPendingConfirmations()) as PendingConfirmationVm[]),
        enabled,
        refetchInterval:
            refetchInterval !== undefined
                ? refetchInterval
                : emergencyConnected
                  ? WS_CONNECTED_EMERGENCY_POLL_MS
                  : 3000,
    });
}

export function useEmergencyConfig() {
    return useQuery({
        queryKey: QUERY_KEYS.emergencyConfig,
        queryFn: () => getEmergencyConfig(),
        staleTime: 1000 * 30,
    });
}

export function useEmergencyProtocols(enabled = true) {
    return useQuery({
        queryKey: QUERY_KEYS.emergencyProtocols,
        queryFn: async () => ensureArray((await getProtocols()) as EmergencyProtocolVm[]),
        staleTime: 1000 * 60,
        enabled,
    });
}

export function useEmergencyTrendsRange(params?: EmergencyTrendsQueryParams, enabled = true) {
    return useQuery({
        queryKey: QUERY_KEYS.emergencyTrendsRange(params),
        queryFn: async () => ensureArray(await getEmergencyTrends(cleanQueryParams(params))),
        staleTime: 1000 * 30,
        enabled,
    });
}

export function useEmergencyIncidents(params?: IncidentQueryParams, enabled = true) {
    return useQuery({
        queryKey: QUERY_KEYS.emergencyIncidents(params),
        queryFn: async () =>
            (await getIncidents(cleanQueryParams(params))) as unknown as IncidentPageVm,
        staleTime: 1000 * 15,
        enabled,
    });
}

export function useEmergencyIncidentDetail(incidentId?: string | null, enabled = true) {
    return useQuery({
        queryKey: QUERY_KEYS.emergencyIncidentDetail(incidentId ?? ""),
        queryFn: async () => (await getIncident(incidentId!)) as EmergencyIncidentVm,
        enabled: Boolean(incidentId) && enabled,
        staleTime: 1000 * 15,
    });
}

export function useEmergencyIncidentBlackbox(incidentId?: string | null, enabled = true) {
    return useQuery({
        queryKey: QUERY_KEYS.emergencyBlackbox(incidentId ?? ""),
        queryFn: async () =>
            ensureArray((await getIncidentBlackbox(incidentId!)) as BlackboxEntryVm[]),
        enabled: Boolean(incidentId) && enabled,
        staleTime: 1000 * 30,
    });
}
