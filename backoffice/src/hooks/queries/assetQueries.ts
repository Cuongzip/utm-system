"use client";

import { useQuery } from "@tanstack/react-query";
import { user as getCurrentUser } from "@/generated/backoffice-bff/api/bff-authentication/bff-authentication";
import { getCommands } from "@/generated/registry/api/drone-command-control/drone-command-control";
import { getDrones } from "@/generated/registry/api/drones-uas-management/drones-uas-management";
import { getCommandsByFlightId } from "@/generated/registry/api/flight-command-history/flight-command-history";
import { getHubs } from "@/generated/registry/api/hubs-management/hubs-management";
import { getOrganizations } from "@/generated/registry/api/organizations-management/organizations-management";
import { ensureArray, normalizeList } from "@/services/apiClient";
import {
    IN_PROGRESS_COMMAND_STATUSES,
    type Drone,
    type DroneCommand,
    type DroneCommandListResponse,
    type Hub,
    type Organization,
} from "@/types";
import { QUERY_KEYS } from "../useQueryKeys";
import { useHydratedQuery } from "./useHydratedQuery";

export function useOrganizationsAll(enabled = true) {
    return useQuery({
        queryKey: QUERY_KEYS.organizationsAll,
        queryFn: async (): Promise<Organization[]> =>
            normalizeList<Organization>(
                (await getOrganizations({ limit: 100 })) as {
                    items?: Organization[];
                    total?: number;
                }
            ).items,
        staleTime: 1000 * 60 * 5,
        enabled,
    });
}

export function useHubsAll(enabled = true) {
    return useQuery({
        queryKey: QUERY_KEYS.hubsAll,
        queryFn: async (): Promise<Hub[]> =>
            normalizeList<Hub>((await getHubs({ limit: 0 })) as { items?: Hub[]; total?: number })
                .items,
        staleTime: 1000 * 60,
        enabled,
    });
}

export function useDronesAll(enabled = true) {
    return useQuery({
        queryKey: QUERY_KEYS.dronesAll,
        queryFn: async (): Promise<Drone[]> =>
            normalizeList<Drone>(
                (await getDrones({ limit: 0 })) as { items?: Drone[]; total?: number }
            ).items,
        staleTime: 1000 * 60,
        enabled,
    });
}

export function useDroneCommands(droneId?: string | null) {
    return useQuery({
        queryKey: QUERY_KEYS.droneCommands(droneId ?? ""),
        queryFn: async (): Promise<DroneCommandListResponse> =>
            (await getCommands(droneId!, { limit: 10 })) as DroneCommandListResponse,
        enabled: Boolean(droneId),
        refetchInterval: (query) => {
            const items = query.state.data?.items ?? [];
            const hasActive = items.some(
                (cmd) =>
                    cmd.status != null &&
                    IN_PROGRESS_COMMAND_STATUSES.includes(cmd.status.toLowerCase())
            );
            return hasActive ? 1500 : 3000;
        },
    });
}

export function useFlightCommands(
    flightId?: string | null,
    enabled = true,
    refetchInterval?: number | false
) {
    return useQuery({
        queryKey: QUERY_KEYS.flightCommands(flightId ?? ""),
        queryFn: async (): Promise<DroneCommand[]> =>
            ensureArray((await getCommandsByFlightId(flightId!)) as DroneCommand[]),
        enabled: Boolean(flightId) && enabled,
        refetchInterval: (query) => {
            if (!enabled) return false;
            if (refetchInterval !== undefined) return refetchInterval;
            const items = query.state.data ?? [];
            const hasActive = items.some(
                (cmd) =>
                    cmd.status != null &&
                    IN_PROGRESS_COMMAND_STATUSES.includes(cmd.status.toLowerCase())
            );
            return hasActive ? 1500 : 4000;
        },
    });
}

export function useCurrentUser() {
    return useHydratedQuery({
        queryKey: QUERY_KEYS.authUser,
        queryFn: () => getCurrentUser(),
        staleTime: 1000 * 60 * 5,
    });
}
