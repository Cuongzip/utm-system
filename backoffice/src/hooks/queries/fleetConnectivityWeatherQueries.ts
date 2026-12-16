"use client";

import { useQueries, useQuery } from "@tanstack/react-query";
import { getAircraft } from "@/generated/external-ais-ai/api/ads-b/ads-b";
import { getNotams } from "@/generated/external-ais-ai/api/notam/notam";
import {
    getAlerts as getWeatherAlerts,
    getCurrentWeather,
    getForecast,
    getGoNoGo,
    getMetar,
    getSigmet,
    getTaf,
} from "@/generated/external-ais-ai/api/weather/weather";
import {
    getActiveConfig,
    getActiveRebalancing,
    getAllConfigs,
    getDronesAtHub,
    getFleetOverview,
    getPendingRebalancing,
    getRebalancingHistory,
} from "@/generated/flight-ops/api/fleet-orchestration/fleet-orchestration";
import { predict } from "@/generated/safety/api/4d-foresight-deconfliction/4d-foresight-deconfliction";
import {
    getCaCertificate,
    getConnectivityStatus,
    getDeviceCertificate,
    getDeviceTelemetryMode,
    getDevices,
    getOnlineDevices,
    getTelemetryModes,
} from "@/generated/telemetry-gateway/api/connectivity-pki-adaptive-telemetry/connectivity-pki-adaptive-telemetry";
import { listApiKeys } from "@/generated/telemetry-gateway/api/oem-3rd-party-integration/oem-3rd-party-integration";
import { ApiError, cleanQueryParams, normalizeList } from "@/services/apiClient";
import type { DeviceRegistration, Hub } from "@/types";
import { QUERY_KEYS } from "../useQueryKeys";

export function useFleetOverview(enabled = true) {
    return useQuery({
        queryKey: QUERY_KEYS.fleetOverview,
        queryFn: () => getFleetOverview(),
        refetchInterval: 10000,
        enabled,
    });
}

export function useFleetHubDrones(hubId?: string | null) {
    return useQuery({
        queryKey: QUERY_KEYS.fleetHubDrones(hubId ?? ""),
        queryFn: () => getDronesAtHub(hubId!),
        enabled: Boolean(hubId),
        staleTime: 1000 * 15,
    });
}

export function useFleetConfigs(enabled = true) {
    return useQuery({
        queryKey: QUERY_KEYS.fleetConfigs,
        queryFn: () => getAllConfigs(),
        staleTime: 1000 * 30,
        enabled,
    });
}

export function useFleetActiveConfig(enabled = true) {
    return useQuery({
        queryKey: QUERY_KEYS.fleetActiveConfig,
        queryFn: () => getActiveConfig(),
        staleTime: 1000 * 30,
        enabled,
    });
}

export function useFleetRebalancingPending(
    enabled = true,
    refetchInterval: number | false = 10000
) {
    return useQuery({
        queryKey: QUERY_KEYS.fleetRebalancingPending,
        queryFn: () => getPendingRebalancing(),
        staleTime: refetchInterval === false ? 1000 * 15 : 0,
        refetchInterval: enabled ? refetchInterval : false,
        enabled,
    });
}

export function useFleetRebalancingActive(enabled = true, refetchInterval: number | false = 10000) {
    return useQuery({
        queryKey: QUERY_KEYS.fleetRebalancingActive,
        queryFn: () => getActiveRebalancing(),
        staleTime: refetchInterval === false ? 1000 * 15 : 0,
        refetchInterval: enabled ? refetchInterval : false,
        enabled,
    });
}

export function useFleetRebalancingHistory(enabled = true) {
    return useQuery({
        queryKey: QUERY_KEYS.fleetRebalancingHistory,
        queryFn: () => getRebalancingHistory({ limit: 30, offset: 0 }),
        staleTime: 1000 * 30,
        enabled,
    });
}

export function useConnectivityDevices(enabled = true, refetchInterval: number | false = 3000) {
    return useQuery({
        queryKey: QUERY_KEYS.connectivityDevices,
        queryFn: async (): Promise<DeviceRegistration[]> =>
            normalizeList<DeviceRegistration>(
                (await getDevices({ limit: 0 })) as { items?: DeviceRegistration[]; total?: number }
            ).items,
        refetchInterval: enabled ? refetchInterval : false,
        enabled,
    });
}

export function useConnectivityOnlineDevices(
    enabled = true,
    refetchInterval: number | false = 10000
) {
    return useQuery({
        queryKey: QUERY_KEYS.connectivityOnline,
        queryFn: async (): Promise<DeviceRegistration[]> =>
            ((await getOnlineDevices()) ?? []) as DeviceRegistration[],
        refetchInterval: enabled ? refetchInterval : false,
        enabled,
    });
}

export function useConnectivityStatus(enabled = true) {
    return useQuery({
        queryKey: QUERY_KEYS.connectivityStatus,
        queryFn: () => getConnectivityStatus(),
        refetchInterval: 5000,
        enabled,
    });
}

export function useConnectivityTelemetryModes(enabled = true) {
    return useQuery({
        queryKey: QUERY_KEYS.connectivityTelemetryModes,
        queryFn: () => getTelemetryModes(),
        staleTime: 1000 * 60 * 5,
        enabled,
    });
}

export function useConnectivityCaCertificate(enabled = true) {
    return useQuery({
        queryKey: QUERY_KEYS.connectivityCaCert,
        queryFn: () => getCaCertificate(),
        staleTime: 1000 * 60 * 10,
        enabled,
    });
}

export function useDeviceCertificate(deviceId: string, enabled = true) {
    return useQuery({
        queryKey: QUERY_KEYS.connectivityDeviceCert(deviceId),
        queryFn: async () => {
            try {
                return await getDeviceCertificate(deviceId);
            } catch (err) {
                if (err instanceof ApiError && err.status === 404) {
                    return null;
                }
                throw err;
            }
        },
        enabled: Boolean(deviceId) && enabled,
        retry: false,
    });
}

export function useDeviceTelemetryMode(deviceId?: string | null, enabled = true) {
    return useQuery({
        queryKey: QUERY_KEYS.connectivityDeviceMode(deviceId ?? ""),
        queryFn: () => getDeviceTelemetryMode(deviceId!),
        enabled: Boolean(deviceId) && enabled,
        staleTime: 1000 * 10,
        retry: false,
    });
}

export function useIntegrationApiKeys(enabled = true) {
    return useQuery({
        queryKey: QUERY_KEYS.integrationKeys,
        queryFn: () => listApiKeys(),
        staleTime: 1000 * 30,
        enabled,
    });
}

export function useWeatherMetar(enabled = true) {
    return useQuery({
        queryKey: QUERY_KEYS.weatherMetar,
        queryFn: () => getMetar(),
        staleTime: 1000 * 60 * 2,
        refetchInterval: 1000 * 60 * 5,
        enabled,
    });
}

export function useWeatherTaf(enabled = true) {
    return useQuery({
        queryKey: QUERY_KEYS.weatherTaf,
        queryFn: () => getTaf(),
        staleTime: 1000 * 60 * 5,
        enabled,
    });
}

export function useWeatherSigmet(enabled = true) {
    return useQuery({
        queryKey: QUERY_KEYS.weatherSigmet,
        queryFn: () => getSigmet(),
        staleTime: 1000 * 60 * 2,
        enabled,
    });
}

export function useWeatherNotams(
    enabled = true,
    filters?: { icaos?: string; uasTfrOnly?: boolean; notamClass?: string }
) {
    return useQuery({
        queryKey: QUERY_KEYS.weatherNotams(filters),
        queryFn: () =>
            getNotams(
                cleanQueryParams({
                    icaos: filters?.icaos || undefined,
                    uasTfrOnly: filters?.uasTfrOnly ? true : undefined,
                    notamClass: filters?.notamClass || undefined,
                })
            ),
        staleTime: 1000 * 60 * 5,
        enabled,
    });
}

export function useAdsbAircraft(enabled = true, refetchInterval = 15000) {
    return useQuery({
        queryKey: QUERY_KEYS.weatherAdsb,
        queryFn: () => getAircraft(),
        refetchInterval: enabled ? refetchInterval : false,
        enabled,
    });
}

export function useHubCurrentWeather(hubId?: string | null, enabled = true) {
    return useQuery({
        queryKey: QUERY_KEYS.weatherHubCurrent(hubId ?? ""),
        queryFn: () => getCurrentWeather(hubId!),
        enabled: Boolean(hubId) && enabled,
        staleTime: 1000 * 60 * 2,
    });
}

export function useHubWeatherForecast(hubId?: string | null, enabled = true) {
    return useQuery({
        queryKey: QUERY_KEYS.weatherHubForecast(hubId ?? ""),
        queryFn: () => getForecast(hubId!),
        enabled: Boolean(hubId) && enabled,
        staleTime: 1000 * 60 * 5,
    });
}

export function useHubWeatherAlerts(hubId?: string | null, enabled = true) {
    return useQuery({
        queryKey: QUERY_KEYS.weatherHubAlerts(hubId ?? ""),
        queryFn: () => getWeatherAlerts(hubId!),
        enabled: Boolean(hubId) && enabled,
        staleTime: 1000 * 60 * 2,
    });
}

export function useHubWeatherGoNoGo(hubId?: string | null, enabled = true) {
    return useQuery({
        queryKey: QUERY_KEYS.weatherHubGoNoGo(hubId ?? ""),
        queryFn: () => getGoNoGo(hubId!),
        enabled: Boolean(hubId) && enabled,
        staleTime: 1000 * 120,
        retry: false,
    });
}

export function useHubsWeatherGoNoGo(hubs: Hub[]) {
    return useQueries({
        queries: hubs.map((hub) => ({
            queryKey: QUERY_KEYS.weatherHubGoNoGo(hub.id),
            queryFn: () => getGoNoGo(hub.id),
            staleTime: 1000 * 60 * 2,
            retry: false,
        })),
    });
}

export function useForesightPrediction(horizonSec: number, stepSec = 10, enabled = true) {
    return useQuery({
        queryKey: QUERY_KEYS.foresightPredict(horizonSec, stepSec),
        queryFn: () => predict({ horizon: horizonSec, step: stepSec }),
        enabled,
        staleTime: 1000 * 3,
        refetchInterval: enabled ? 4000 : false,
    });
}
