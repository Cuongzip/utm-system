"use client";

import { useQuery } from "@tanstack/react-query";
import { bffService } from "@/services/bffService";
import { QUERY_KEYS } from "../useQueryKeys";
import { useStomp } from "../useStomp";
import { useHydratedQuery } from "./useHydratedQuery";

const WS_CONNECTED_LIVE_FEED_POLL_MS = 30_000;
const WS_DISCONNECTED_LIVE_FEED_POLL_MS = 5_000;

export function useBffLiveAlertsFeed(refetchInterval?: number | false) {
    const { isConnected: safetyConnected } = useStomp({ service: "safety", autoConnect: false });
    return useHydratedQuery({
        queryKey: QUERY_KEYS.bffAlertsLiveFeed,
        queryFn: () => bffService.getLiveAlertsFeed(),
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
        queryFn: () => bffService.getFlightReplayDossier(flightId!),
        enabled: Boolean(flightId) && enabled,
        staleTime: refetchInterval ? 0 : 1000 * 30,
        refetchInterval: enabled ? refetchInterval : false,
        refetchOnWindowFocus: false,
    });
}

export function useBffDashboardSnapshot(enabled = true, refetchInterval?: number | false) {
    return useHydratedQuery({
        queryKey: QUERY_KEYS.bffDashboardSnapshot,
        queryFn: () => bffService.getDashboardSnapshot(),
        enabled,
        staleTime: refetchInterval ? 0 : 1000 * 15,
        refetchInterval: enabled ? refetchInterval : false,
    });
}

export function useBffAuthCapabilities(enabled = true) {
    return useHydratedQuery({
        queryKey: QUERY_KEYS.bffAuthCapabilities,
        queryFn: () => bffService.getAuthCapabilities(),
        enabled,
        staleTime: 1000 * 60 * 5,
    });
}
