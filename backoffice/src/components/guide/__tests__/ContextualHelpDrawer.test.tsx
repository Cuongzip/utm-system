import { beforeEach, describe, expect, it, vi } from "vitest";
import { fireEvent, render, screen } from "@testing-library/react";
import { NextIntlClientProvider } from "next-intl";
import { enMessages } from "@/i18n/messages/en";
import { ContextualHelpProvider } from "@/providers/ContextualHelpProvider";
import { TooltipProvider } from "@/components/ui/Tooltip";
import { ContextualHelpDrawer } from "../ContextualHelpDrawer";
import { ContextualHelpTrigger } from "../ContextualHelpTrigger";

const mockUsePathname = vi.fn<() => string>();
const mockUsePermissions = vi.fn();

vi.mock("next/navigation", () => ({
    usePathname: () => mockUsePathname(),
}));

vi.mock("@/hooks", () => ({
    usePermissions: () => mockUsePermissions(),
}));

function renderHelpUi() {
    return render(
        <NextIntlClientProvider locale="en" messages={enMessages} timeZone="Asia/Ho_Chi_Minh">
            <TooltipProvider>
                <ContextualHelpProvider>
                    <ContextualHelpTrigger />
                    <ContextualHelpDrawer />
                </ContextualHelpProvider>
            </TooltipProvider>
        </NextIntlClientProvider>
    );
}

describe("ContextualHelpDrawer", () => {
    beforeEach(() => {
        vi.clearAllMocks();
        mockUsePermissions.mockReturnValue({
            roles: ["atc"],
        });
    });

    it("opens on trigger click, shows airspace editor steps, highlights ATC role, and closes on Escape", () => {
        mockUsePathname.mockReturnValue("/dashboard/airspace/new");

        renderHelpUi();

        const trigger = screen.getByRole("button", { name: "Open page help" });
        expect(trigger.getAttribute("aria-expanded")).toBe("false");

        fireEvent.click(trigger);

        expect(trigger.getAttribute("aria-expanded")).toBe("true");
        expect(screen.getByRole("dialog")).toBeTruthy();
        expect(screen.getByText("Airspace 3D Editor")).toBeTruthy();
        expect(screen.getByText("/dashboard/airspace/new")).toBeTruthy();
        expect(screen.getByText("Map controls")).toBeTruthy();
        expect(screen.getByText("Orbit and tilt 3D")).toBeTruthy();

        const guideLink = screen.getByRole("link", {
            name: "Open Airspace & ED-269 geofencing guide",
        });
        expect(guideLink.getAttribute("href")).toBe("/guide/airspace#map-airspace-steps");

        const activeChips = document.querySelectorAll('[data-active-role="true"]');
        expect(activeChips.length).toBe(1);
        expect(document.querySelector('[data-status-channel="online"]')).toBeNull();

        fireEvent.keyDown(document, { key: "Escape" });
        expect(screen.queryByRole("dialog")).toBeNull();
    });

    it("omits map controls on non-map pages, deep-links to organizations guide, and closes via button or link", () => {
        mockUsePathname.mockReturnValue("/dashboard/organizations");
        mockUsePermissions.mockReturnValue({
            roles: ["admin"],
        });

        renderHelpUi();

        fireEvent.click(screen.getByRole("button", { name: "Open page help" }));

        expect(screen.getAllByText("Organizations").length).toBeGreaterThanOrEqual(1);
        expect(screen.queryByText("Map controls")).toBeNull();

        const guideLink = screen.getByRole("link", { name: "Open Organizations guide" });
        expect(guideLink.getAttribute("href")).toBe("/guide/organizations#reg-organizations");

        fireEvent.click(guideLink);
        expect(screen.queryByRole("dialog")).toBeNull();

        fireEvent.click(screen.getByRole("button", { name: "Open page help" }));
        expect(screen.getByRole("dialog")).toBeTruthy();

        fireEvent.click(screen.getByRole("button", { name: "Close help drawer" }));
        expect(screen.queryByRole("dialog")).toBeNull();
    });
});
