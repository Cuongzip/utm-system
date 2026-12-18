import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { ReadoutGrid } from "../ReadoutGrid";

describe("ReadoutGrid", () => {
    it("renders inset horizontal dividers with non-touching floating column ticks", () => {
        const { container } = render(
            <ReadoutGrid
                items={[
                    { key: "strategy", label: "Chiến lược xử lý", value: "Thay đổi độ cao" },
                    {
                        key: "resolvedAt",
                        label: "Giải tỏa lúc",
                        value: "16/12/2026 · 22:55",
                        mono: true,
                    },
                    { key: "targetAlt", label: "Độ cao mục tiêu", value: "110 m", mono: true },
                    {
                        key: "rule",
                        label: "Quy tắc áp dụng",
                        value: "Giao cắt: nhường tàu bay phía bên phải",
                        fullWidth: true,
                    },
                ]}
            />
        );

        expect(screen.getByText("Chiến lược xử lý")).toBeInTheDocument();
        expect(screen.getByText("Thay đổi độ cao")).toBeInTheDocument();
        expect(screen.getByText("110 m")).toBeInTheDocument();
        expect(screen.getByText("Giao cắt: nhường tàu bay phía bên phải")).toBeInTheDocument();

        const dl = container.querySelector("dl");
        expect(dl).not.toBeNull();
        expect(dl?.className).toContain("divide-y");
        expect(dl?.className).not.toContain("-mx-4");

        // Row 1 (2 items) has sm:divide-x + py-3.5 on outer row so vertical divider doesn't touch horizontal rules
        const firstRow = dl?.children[0] as HTMLElement;
        expect(firstRow.className).toContain("py-3.5");
        expect(firstRow.className).toContain("sm:divide-x");

        // Row 2 (1 trailing item) omits sm:divide-x so no dangling divider renders next to blank space
        const secondRow = dl?.children[1] as HTMLElement;
        expect(secondRow.className).not.toContain("sm:divide-x");

        expect(dl?.children).toHaveLength(3);
    });

    it("returns null when items array is empty", () => {
        const { container } = render(<ReadoutGrid items={[]} />);
        expect(container.firstChild).toBeNull();
    });
});
