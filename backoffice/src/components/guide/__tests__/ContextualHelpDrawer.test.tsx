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
        expect(screen.getByText("Cesium 3D/2D shortcuts")).toBeTruthy();

        const guideLink = screen.getByRole("link", { name: "Open full guide" });
        expect(guideLink.getAttribute("href")).toBe("/guide?section=tacticalMap#tacticalMap");

        const activeChips = document.querySelectorAll('[data-active-role="true"]');
        expect(activeChips.length).toBe(1);

        fireEvent.keyDown(document, { key: "Escape" });
        expect(screen.queryByRole("dialog")).toBeNull();
    });

    it("omits Cesium shortcuts on non-map pages and deep-links to roles section for organizations", () => {
        mockUsePathname.mockReturnValue("/dashboard/organizations");
        mockUsePermissions.mockReturnValue({
            roles: ["admin"],
        });

        renderHelpUi();

        fireEvent.click(screen.getByRole("button", { name: "Open page help" }));

        expect(screen.getByText("Organizations")).toBeTruthy();
        expect(screen.queryByText("Cesium 3D/2D shortcuts")).toBeNull();

        const guideLink = screen.getByRole("link", { name: "Open full guide" });
        expect(guideLink.getAttribute("href")).toBe("/guide?section=roles#roles");
    });
});
