import { beforeEach, describe, expect, it, vi } from "vitest";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { setCurrentLocale } from "@/i18n";
import { LocaleProvider } from "@/providers/LocaleProvider";
import { GuideWorkspace } from "../GuideWorkspace";

const mockSession = vi.fn();

vi.mock("@/generated/backoffice-bff/api/bff-authentication/bff-authentication", () => ({
    session: () => mockSession(),
}));

function renderGuideWorkspace() {
    const queryClient = new QueryClient({
        defaultOptions: {
            queries: {
                retry: false,
            },
        },
    });
    return render(
        <QueryClientProvider client={queryClient}>
            <LocaleProvider>
                <GuideWorkspace />
            </LocaleProvider>
        </QueryClientProvider>
    );
}

describe("GuideWorkspace", () => {
    beforeEach(() => {
        vi.clearAllMocks();
        setCurrentLocale("en");
        window.history.replaceState(null, "", "/guide");
    });

    it("renders unauthenticated public handbook, switches sections cleanly, and toggles EN/VI", async () => {
        mockSession.mockResolvedValue({
            authenticated: false,
            roles: [],
            capabilities: {},
        });

        renderGuideWorkspace();

        expect(screen.getByRole("heading", { name: "UTM Operations Guide" })).toBeTruthy();

        const signInLink = await screen.findByRole("link", { name: /Sign in/i });
        expect(signInLink.getAttribute("href")).toBe("/dashboard");
        expect(screen.getByText(/Public handbook mode/i)).toBeTruthy();

        fireEvent.click(screen.getByRole("tab", { name: /02\. 4 Operational Roles/i }));
        expect(screen.getByRole("heading", { name: "4 Operational Roles Matrix" })).toBeTruthy();
        expect(screen.getByRole("heading", { name: "Capability Clearance Matrix" })).toBeTruthy();

        fireEvent.click(screen.getByRole("tab", { name: /03\. 3D Map & 4D Planning/i }));
        expect(
            screen.getByRole("heading", { name: "3D Cesium Tactical Map & 4D Planning" })
        ).toBeTruthy();
        expect(screen.getByRole("img", { name: /Vertical altitude band diagram/i })).toBeTruthy();

        fireEvent.click(screen.getByRole("tab", { name: /04\. Safety & PX4 SITL/i }));
        expect(
            screen.getByRole("heading", {
                name: /Safety Monitoring, Alerts & Simulation \/ PX4 SITL/i,
            })
        ).toBeTruthy();
        expect(screen.getByText("UDP :14540")).toBeTruthy();
        expect(screen.getByText("PX4-1 / MAV_SYS_ID=1")).toBeTruthy();

        fireEvent.click(screen.getByRole("button", { name: "VI" }));
        await waitFor(() => {
            expect(screen.getByRole("heading", { name: "Hướng dẫn vận hành UTM" })).toBeTruthy();
        });
    });

    it("highlights active signed-in role and shows Operations Center CTA when authenticated", async () => {
        mockSession.mockResolvedValue({
            authenticated: true,
            user: {
                username: "atc_hanoi",
                email: "atc@utm.local",
                roles: ["atc"],
            },
            roles: ["atc"],
            capabilities: {
                canAuthorizeFlight: true,
            },
        });

        renderGuideWorkspace();

        await waitFor(() => {
            expect(screen.getByText("atc_hanoi")).toBeTruthy();
        });

        const opsLink = screen.getByRole("link", { name: "Operations Center" });
        expect(opsLink.getAttribute("href")).toBe("/dashboard");

        fireEvent.click(screen.getByRole("tab", { name: /02\. 4 Operational Roles/i }));
        const atcCard = document.querySelector('[data-role-card="atc"]');
        expect(atcCard?.getAttribute("data-active-role")).toBe("true");

        const pilotCard = document.querySelector('[data-role-card="pilot"]');
        expect(pilotCard?.getAttribute("data-active-role")).toBe("false");
    });
});
