import { describe, expect, it } from "vitest";
import { render, screen } from "@testing-library/react";
import { NextIntlClientProvider } from "next-intl";
import { enMessages } from "@/i18n/messages/en";
import { StatusBadge } from "../StatusBadge";

function renderBadge(ui: React.ReactElement) {
    return render(
        <NextIntlClientProvider locale="en" messages={enMessages} timeZone="Asia/Ho_Chi_Minh">
            {ui}
        </NextIntlClientProvider>
    );
}

describe("StatusBadge (Aviation Circular LED Channels)", () => {
    it("uses exclusively solid circular dots with distinct non-overlapping colors and neutral text", () => {
        const { container } = renderBadge(
            <div>
                <StatusBadge status="in_progress" />
                <StatusBadge status="ready" />
                <StatusBadge status="scheduled" />
                <StatusBadge status="charging" />
                <StatusBadge status="maintenance" />
                <StatusBadge status="critical" />
                <StatusBadge status="cancelled" />
                <StatusBadge status="completed" />
                <StatusBadge status="draft" />
            </div>
        );

        const dots = Array.from(container.querySelectorAll('[aria-hidden="true"]'));
        expect(dots).toHaveLength(9);
        const dotColors = new Set<string>();
        for (const dot of dots) {
            expect(dot.className).toContain("w-1.5");
            expect(dot.className).toContain("h-1.5");
            expect(dot.className).toContain("rounded-full");
            expect(dot.className).not.toContain("rotate-45");
            expect(dot.className).not.toContain("bg-transparent");
            dotColors.add(dot.className);
        }
        expect(dotColors.size).toBe(9);

        const badges = Array.from(container.querySelectorAll("[data-status-channel]"));
        expect(badges.map((b) => b.getAttribute("data-status-channel"))).toEqual([
            "online",
            "ready",
            "scheduled",
            "caution",
            "warning",
            "alert",
            "cancelled",
            "completed",
            "dormant",
        ]);
        for (const badge of badges) {
            expect(badge.className).toContain("text-[var(--color-text-primary)]");
        }
    });

    it("unifies passing and failing compliance statuses on circular LED style instead of mixing static pills with LEDs", () => {
        const { container } = renderBadge(
            <div>
                <StatusBadge status="geometry_compliant" />
                <StatusBadge status="geometry_non_compliant" />
                <StatusBadge status="geometry_unverified" />
                <StatusBadge status="cta2063_verified" />
                <StatusBadge status="id_unverified" />
            </div>
        );

        expect(container.querySelectorAll('[data-led-state="static"]')).toHaveLength(0);
        const dots = container.querySelectorAll('[aria-hidden="true"]');
        expect(dots).toHaveLength(5);
        for (const dot of dots) {
            expect(dot.className).toContain("rounded-full");
        }
    });

    it("renders pure static classifications as subtle chips without dots", () => {
        const { container } = renderBadge(
            <div>
                <StatusBadge status="cuc_a05" />
                <StatusBadge status="medium_2kg_25kg" />
                <StatusBadge status="evtol_vertiport" />
                <StatusBadge status="notam_d" />
            </div>
        );

        expect(screen.getByText(/Cuc A05/i)).toBeTruthy();
        expect(container.querySelectorAll('[data-led-state="static"]')).toHaveLength(4);
        expect(container.querySelectorAll('[aria-hidden="true"]')).toHaveLength(0);
    });

    it("renders all airspace restriction and zone levels uniformly with solid circular dots", () => {
        const { container } = renderBadge(
            <div>
                <StatusBadge status="prohibited" />
                <StatusBadge status="req_authorisation" />
                <StatusBadge status="conditional" />
                <StatusBadge status="controlled" />
                <StatusBadge status="hub_corridor" />
                <StatusBadge status="no_restriction" />
            </div>
        );

        expect(container.querySelectorAll('[data-led-state="static"]')).toHaveLength(0);
        const dots = container.querySelectorAll('[aria-hidden="true"]');
        expect(dots).toHaveLength(6);
        for (const dot of dots) {
            expect(dot.className).toContain("rounded-full");
        }
    });
});
