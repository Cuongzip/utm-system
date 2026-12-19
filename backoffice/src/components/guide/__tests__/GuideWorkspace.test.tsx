import { beforeEach, describe, expect, it, vi } from "vitest";
import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { setCurrentLocale } from "@/i18n";
import { LocaleProvider } from "@/providers/LocaleProvider";
import { GuideDocPageClient } from "../GuideDocPageClient";
import { GuideDocsShell } from "../GuideDocsShell";
import type { GuideTopicSlug } from "../guideCatalog";

const mockSession = vi.fn();
const mockUsePathname = vi.fn<() => string>();
const mockReplace = vi.fn();

vi.mock("@/generated/backoffice-bff/api/bff-authentication/bff-authentication", () => ({
    session: () => mockSession(),
}));

vi.mock("next/navigation", () => ({
    usePathname: () => mockUsePathname(),
    useRouter: () => ({
        replace: mockReplace,
        push: vi.fn(),
    }),
}));

function renderGuidePage(slug: GuideTopicSlug, enableLegacyRedirect = false) {
    mockUsePathname.mockReturnValue(slug === "quickstart" ? "/guide" : `/guide/${slug}`);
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
                <GuideDocsShell>
                    <GuideDocPageClient slug={slug} enableLegacyRedirect={enableLegacyRedirect} />
                </GuideDocsShell>
            </LocaleProvider>
        </QueryClientProvider>
    );
}

describe("3-column GuideDocsShell & GuideDocPageClient", () => {
    beforeEach(() => {
        vi.clearAllMocks();
        window.scrollTo = vi.fn();
        setCurrentLocale("en");
        window.history.replaceState(null, "", "/guide");
    });

    it("renders 3-column docs layout, toggles 5 collapsible groups, omits redundant copy controls, and switches EN/VI", async () => {
        mockSession.mockResolvedValue({
            authenticated: false,
            roles: [],
            capabilities: {},
        });

        renderGuidePage("quickstart");

        expect(screen.getByRole("heading", { level: 1, name: "Operations manual" })).toBeTruthy();

        const signInLink = await screen.findByRole("link", { name: /Sign in/i });
        expect(signInLink.getAttribute("href")).toBe("/dashboard");

        const leftNav = screen.getByRole("navigation", { name: "Operations manual navigation" });
        expect(within(leftNav).queryByText(/4 RBAC roles/i)).toBeNull();
        const groupToggle = within(leftNav).getByRole("button", { name: "Missions & flight ops" });
        expect(groupToggle.getAttribute("aria-expanded")).toBe("true");
        fireEvent.click(groupToggle);
        expect(groupToggle.getAttribute("aria-expanded")).toBe("false");
        fireEvent.click(groupToggle);
        expect(groupToggle.getAttribute("aria-expanded")).toBe("true");

        expect(within(leftNav).getAllByRole("link")).toHaveLength(16);

        const rightSidebar = screen.getByRole("complementary", { name: "Page table of contents" });
        expect(rightSidebar.getAttribute("data-guide-right-sidebar")).toBe("true");
        expect(within(rightSidebar).getByText("On this page")).toBeTruthy();
        expect(
            within(rightSidebar).getByRole("link", { name: "How to use this handbook" })
        ).toBeTruthy();

        expect(screen.queryByRole("button", { name: "Copy page as Markdown" })).toBeNull();
        expect(screen.queryByRole("button", { name: "Copy page link" })).toBeNull();

        fireEvent.click(screen.getByRole("button", { name: "VI" }));
        await waitFor(() => {
            expect(screen.getByRole("heading", { level: 1, name: "Sổ tay vận hành" })).toBeTruthy();
        });
        const viRightSidebar = screen.getByRole("complementary", {
            name: "Mục lục trang hiện tại",
        });
        expect(within(viRightSidebar).getByText("Mục lục trang này")).toBeTruthy();
    });

    it("renders detailed Drone fields/statuses and updates active right-sidebar TOC anchor", () => {
        mockSession.mockResolvedValue({
            authenticated: false,
            roles: [],
            capabilities: {},
        });

        renderGuidePage("drones");

        expect(screen.getByRole("heading", { level: 1, name: "Drone registry" })).toBeTruthy();
        expect(screen.queryByRole("heading", { level: 2, name: /3\. Drones/i })).toBeNull();
        expect(
            screen.getByRole("heading", {
                level: 2,
                name: /Step-by-step drone registration, calibration & lifecycle/i,
            })
        ).toBeTruthy();
        expect(screen.getByText(/Battery Capacity \(batteryCapacityWh\)/i)).toBeTruthy();
        expect(screen.getByText(/Wind Tolerance \(windToleranceMs\)/i)).toBeTruthy();
        expect(
            screen.getByText(/Airframe is on pad, airworthy, and ready for immediate tasking/i)
        ).toBeTruthy();

        expect(screen.queryByRole("link", { name: "Open Drones" })).toBeNull();
        expect(screen.queryByText("offline")).toBeNull();

        const rightSidebar = screen.getByRole("complementary", { name: "Page table of contents" });
        expect(
            within(rightSidebar).getByRole("link", { name: "Drones" }).getAttribute("href")
        ).toBe("/dashboard/drones");
        const droneStatusesTocLink = within(rightSidebar).getByRole("link", {
            name: "Drone statuses & dispatch locking",
        });
        fireEvent.click(droneStatusesTocLink);
        expect(droneStatusesTocLink.getAttribute("aria-current")).toBe("location");
        expect(window.location.hash).toBe("#reg-drones-statuses");
    });

    it("renders Airspace datum schematic and Simulation PX4 SITL specs", () => {
        mockSession.mockResolvedValue({
            authenticated: false,
            roles: [],
            capabilities: {},
        });

        const { unmount } = renderGuidePage("airspace");
        expect(screen.getByRole("img", { name: /Vertical altitude band diagram/i })).toBeTruthy();
        unmount();

        renderGuidePage("simulation");
        expect(screen.getByText("UDP :14540")).toBeTruthy();
        expect(screen.getByText("PX4-1 / MAV_SYS_ID=1")).toBeTruthy();
        expect(screen.getByText("MAVLink v2 / PX4 SITL & OEM Gateway")).toBeTruthy();
    });

    it("redirects legacy ?section=#anchor links cleanly to /guide/[slug]#anchor", async () => {
        mockSession.mockResolvedValue({
            authenticated: false,
            roles: [],
            capabilities: {},
        });

        window.history.replaceState(null, "", "/guide?section=tacticalMap#map-airspace-steps");
        renderGuidePage("quickstart", true);

        await waitFor(() => {
            expect(mockReplace).toHaveBeenCalledWith("/guide/airspace#map-airspace-steps");
        });
    });

    it("supports mobile TOC disclosure, mobile drawer Escape close, and signed-in active role highlight", async () => {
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

        const { container } = renderGuidePage("roles");

        await waitFor(() => {
            const bannerHeader = container.querySelector("header");
            expect(bannerHeader).toBeTruthy();
            expect(within(bannerHeader!).getByText("atc_hanoi")).toBeTruthy();
            expect(within(bannerHeader!).queryByText("ATC")).toBeNull();
        });

        const mobileTocBtn = screen.getByRole("button", { name: /On this page/i });
        expect(mobileTocBtn.getAttribute("aria-expanded")).toBe("false");
        fireEvent.click(mobileTocBtn);
        expect(mobileTocBtn.getAttribute("aria-expanded")).toBe("true");

        const mobileNavTrigger = screen.getByRole("button", { name: "Open manual navigation" });
        fireEvent.click(mobileNavTrigger);
        expect(mobileNavTrigger.getAttribute("aria-expanded")).toBe("true");
        fireEvent.keyDown(document, { key: "Escape" });
        expect(mobileNavTrigger.getAttribute("aria-expanded")).toBe("false");

        const opsLink = screen.getAllByRole("link", { name: "Operations Center" })[0];
        expect(opsLink?.getAttribute("href")).toBe("/dashboard");

        const atcCard = document.querySelector('[data-role-card="atc"]');
        expect(atcCard?.getAttribute("data-active-role")).toBe("true");

        const pilotCard = document.querySelector('[data-role-card="pilot"]');
        expect(pilotCard?.getAttribute("data-active-role")).toBe("false");
    });
});
