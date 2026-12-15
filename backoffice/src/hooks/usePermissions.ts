"use client";

import { useMemo } from "react";
import { useQueryClient } from "@tanstack/react-query";
import type { AuthenticatedUser } from "@/types";
import {
    deriveCapabilitiesFromRoles,
    extractCanonicalRoles,
    type CapabilityMap,
    type StandardRole,
} from "@/utils/auth/rbac";
import { QUERY_KEYS, useBffAuthCapabilities } from "./useQueries";

export interface Permissions extends CapabilityMap {
    isLoading: boolean;
    roles: readonly StandardRole[];
    capabilities: CapabilityMap;
    isAdmin: boolean;
    isAtc: boolean;
    isHubOperator: boolean;
    isPilot: boolean;
}

export function usePermissions(): Permissions {
    const queryClient = useQueryClient();
    const { data: capabilitiesData, isLoading } = useBffAuthCapabilities();

    return useMemo(() => {
        const cachedUser = capabilitiesData
            ? undefined
            : queryClient.getQueryData<AuthenticatedUser>(QUERY_KEYS.authUser);
        const roles: StandardRole[] = capabilitiesData
            ? extractCanonicalRoles(capabilitiesData.roles)
            : extractCanonicalRoles(cachedUser?.roles);
        const roleSet = new Set<StandardRole>(roles);
        const fallbackCapabilities = deriveCapabilitiesFromRoles(roles);
        const capabilities: CapabilityMap = capabilitiesData?.capabilities
            ? { ...fallbackCapabilities, ...capabilitiesData.capabilities }
            : fallbackCapabilities;

        return {
            isLoading,
            roles,
            capabilities,
            isAdmin: roleSet.has("admin"),
            isAtc: roleSet.has("atc"),
            isHubOperator: roleSet.has("hub_operator"),
            isPilot: roleSet.has("pilot"),
            ...capabilities,
        };
    }, [capabilitiesData, isLoading, queryClient]);
}
