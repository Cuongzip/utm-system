import { describe, expect, it, vi, beforeEach, afterEach } from "vitest";
import { renderHook, waitFor } from "@testing-library/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import type { ReactNode } from "react";
import { usePermissions } from "../usePermissions";
import { QUERY_KEYS } from "../useQueryKeys";
import * as bffApi from "@/generated/backoffice-bff/api/bff-aggregation-capabilities/bff-aggregation-capabilities";
import type { AuthCapabilitiesVm } from "@/generated/backoffice-bff/model";
import {
    deriveCapabilitiesFromRoles,
    extractCanonicalRoles,
    type StandardRole,
} from "@/utils/auth/rbac";
import type { AuthCapabilitiesResponse } from "@/types";

function createWrapper(queryClient: QueryClient) {
    return function Wrapper({ children }: { children: ReactNode }) {
        return <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>;
    };
}

function buildCapabilitiesResponse(
    username: string,
    roles: StandardRole[]
): AuthCapabilitiesResponse {
    return {
        user: { username, email: `${username}@utm.local`, fullName: username, roles },
        roles,
        capabilities: deriveCapabilitiesFromRoles(roles),
        asOf: "2026-12-16T00:00:00Z",
    };
}

describe("usePermissions and RBAC capability derivation", () => {
    beforeEach(() => {
        vi.restoreAllMocks();
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it("extracts strictly the 4 canonical UTM roles and filters out system or forbidden roles", () => {
        expect(
            extractCanonicalRoles([
                "offline_access",
                "uma_authorization",
                "default-roles-utm",
                "operator",
                "flight_operator",
                "viewer",
                "pilot",
                "atc",
            ])
        ).toEqual(["atc", "pilot"]);
    });

    it("consumes authoritative capabilities from /api/v1/bff/auth/capabilities for ATC role", async () => {
        const queryClient = new QueryClient({
            defaultOptions: { queries: { retry: false } },
        });
        const spy = vi
            .spyOn(bffApi, "getAuthCapabilities")
            .mockResolvedValue(
                buildCapabilitiesResponse("atc_hanoi", ["atc"]) as unknown as AuthCapabilitiesVm
            );

        const { result } = renderHook(() => usePermissions(), {
            wrapper: createWrapper(queryClient),
        });

        await waitFor(() => {
            expect(result.current.isLoading).toBe(false);
        });

        expect(spy).toHaveBeenCalledTimes(1);
        expect(result.current.isAtc).toBe(true);
        expect(result.current.isAdmin).toBe(false);
        expect(result.current.canCreateAirspaceZone).toBe(true);
        expect(result.current.canEditAirspaceZone).toBe(true);
        expect(result.current.canDeleteAirspaceZone).toBe(false);
        expect(result.current.canAuthorizeFlight).toBe(true);
        expect(result.current.canResolveConflict).toBe(true);
        expect(result.current.canManageEmergencyProtocols).toBe(true);
        expect(result.current.canManageFleet).toBe(false);
        expect(result.current.canManageApiKeys).toBe(false);
    });

    it("enforces read-only Airspace Q3-A for hub_operator and pilot roles", async () => {
        for (const role of ["hub_operator", "pilot"] as const) {
            const queryClient = new QueryClient({
                defaultOptions: { queries: { retry: false } },
            });
            vi.spyOn(bffApi, "getAuthCapabilities").mockResolvedValue(
                buildCapabilitiesResponse(role, [role]) as unknown as AuthCapabilitiesVm
            );

            const { result } = renderHook(() => usePermissions(), {
                wrapper: createWrapper(queryClient),
            });

            await waitFor(() => {
                expect(result.current.isLoading).toBe(false);
            });

            expect(result.current.canCreateAirspaceZone).toBe(false);
            expect(result.current.canEditAirspaceZone).toBe(false);
            expect(result.current.canDeleteAirspaceZone).toBe(false);
            expect(result.current.canManageOrganizations).toBe(false);
            expect(result.current.canManageApiKeys).toBe(false);
            expect(result.current.canCreateDrone).toBe(true);
            expect(result.current.canDeleteDrone).toBe(false);
            if (role === "hub_operator") {
                expect(result.current.canManageFleet).toBe(true);
                expect(result.current.canEditHub).toBe(true);
                expect(result.current.canResolveConflict).toBe(true);
            } else {
                expect(result.current.canManageFleet).toBe(false);
                expect(result.current.canEditHub).toBe(false);
                expect(result.current.canConfirmEmergency).toBe(true);
            }
        }
    });

    it("provides deterministic local fallback from cached authUser while capabilities request is pending", () => {
        const queryClient = new QueryClient({
            defaultOptions: { queries: { retry: false } },
        });
        queryClient.setQueryData(QUERY_KEYS.authUser, {
            username: "admin",
            roles: ["admin"],
        });
        vi.spyOn(bffApi, "getAuthCapabilities").mockImplementation(
            () => new Promise<AuthCapabilitiesVm>(() => {})
        );

        const { result } = renderHook(() => usePermissions(), {
            wrapper: createWrapper(queryClient),
        });

        expect(result.current.isLoading).toBe(true);
        expect(result.current.isAdmin).toBe(true);
        expect(result.current.canManageOrganizations).toBe(true);
        expect(result.current.canDeleteAirspaceZone).toBe(true);
    });
});
