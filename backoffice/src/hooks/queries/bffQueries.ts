import { useMemo } from "react";
import { useQuery } from "@tanstack/react-query";
import {
    getAuthCapabilities,
    getDashboardSnapshot,
    getFlightReplayDossier,
    getLiveAlertsFeed,
} from "@/generated/backoffice-bff/api/bff-aggregation-capabilities/bff-aggregation-capabilities";
import { session } from "@/generated/backoffice-bff/api/bff-authentication/bff-authentication";
import type { AuthSessionVm } from "@/generated/backoffice-bff/model";
import { STANDARD_ROLES, type StandardRole } from "@/utils/auth/rbac";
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

function extractStandardRoles(rawRoles?: string[]): StandardRole[] {
    if (!rawRoles || rawRoles.length === 0) {
        return [];
    }
    const allowed = new Set<string>(STANDARD_ROLES);
    const seen = new Set<StandardRole>();
    for (const role of rawRoles) {
        if (allowed.has(role) && !seen.has(role as StandardRole)) {
            seen.add(role as StandardRole);
        }
    }
    return Array.from(seen);
}

export function useAuthSession(enabled = true) {
    const query = useHydratedQuery<AuthSessionVm>({
        queryKey: QUERY_KEYS.authSession,
        queryFn: async () => await session(),
        enabled,
        staleTime: 1000 * 60 * 2,
        retry: false,
    });

    const authenticated = Boolean(query.data?.authenticated);
    const roles = useMemo(() => extractStandardRoles(query.data?.roles), [query.data?.roles]);
    const capabilities = useMemo(() => query.data?.capabilities ?? {}, [query.data?.capabilities]);

    return {
        ...query,
        isLoading: enabled && (query.isLoading || (query.isPending && !query.isFetched)),
        authenticated,
        user: authenticated ? (query.data?.user ?? null) : null,
        roles,
        capabilities,
    };
}
