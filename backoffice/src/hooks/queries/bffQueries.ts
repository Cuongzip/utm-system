"use client";

import { useQuery } from "@tanstack/react-query";
import {
    getAuthCapabilities,
    getDashboardSnapshot,
    getFlightReplayDossier,
    getLiveAlertsFeed,
} from "@/generated/backoffice-bff/api/bff-aggregation-capabilities/bff-aggregation-capabilities";
import type {
    AuthCapabilitiesResponse,
    DashboardSnapshotResponse,
    FlightReplayDossierResponse,
    LiveAlertsFeedResponse,
} from "@/types";
import { QUERY_KEYS } from "../useQueryKeys";
import { useStomp } from "../useStomp";
import { useHydratedQuery } from "./useHydratedQuery";

const WS_CONNECTED_LIVE_FEED_POLL_MS = 30_000;
const WS_DISCONNECTED_LIVE_FEED_POLL_MS = 5_000;

export function useBffLiveAlertsFeed(refetchInterval?: number | false) {
    const { isConnected: safetyConnected } = useStomp({ service: "safety", autoConnect: false });
    return useHydratedQuery({
        queryKey: QUERY_KEYS.bffAlertsLiveFeed,
        queryFn: async () => (await getLiveAlertsFeed()) as unknown as LiveAlertsFeedResponse,
        refetchInterval:
            refetchInterval !== undefined
                ? refetchInterval
                : safetyConnected
                  ? WS_CONNECTED_LIVE_FEED_POLL_MS
                  : WS_DISCONNECTED_LIVE_FEED_POLL_MS,
    });
}

export function useBffFlightReplayDossier(
    flightId?: string | null,
    enabled = true,
    refetchInterval: number | false = false
) {
    return useQuery({
        queryKey: QUERY_KEYS.bffFlightReplayDossier(flightId ?? ""),
        queryFn: async () =>
            (await getFlightReplayDossier(flightId!)) as unknown as FlightReplayDossierResponse,
        enabled: Boolean(flightId) && enabled,
        staleTime: refetchInterval ? 0 : 1000 * 30,
        refetchInterval: enabled ? refetchInterval : false,
        refetchOnWindowFocus: false,
    });
}

export function useBffDashboardSnapshot(enabled = true, refetchInterval?: number | false) {
    return useHydratedQuery({
        queryKey: QUERY_KEYS.bffDashboardSnapshot,
        queryFn: async () => (await getDashboardSnapshot()) as unknown as DashboardSnapshotResponse,
        enabled,
        staleTime: refetchInterval ? 0 : 1000 * 15,
        refetchInterval: enabled ? refetchInterval : false,
    });
}

export function useBffAuthCapabilities(enabled = true) {
    return useHydratedQuery({
        queryKey: QUERY_KEYS.bffAuthCapabilities,
        queryFn: async () => (await getAuthCapabilities()) as unknown as AuthCapabilitiesResponse,
        enabled,
        staleTime: 1000 * 60 * 5,
    });
}
