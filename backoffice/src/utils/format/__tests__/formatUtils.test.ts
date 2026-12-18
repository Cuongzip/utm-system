import { describe, expect, it } from "vitest";
import { formatAltitude } from "../formatAltitude";
import { formatDuration } from "../formatDuration";
import { formatDistance } from "../formatDistance";
import { toValidDate } from "../toValidDate";

describe("format utilities", () => {
    describe("formatAltitude", () => {
        it("rounds IEEE-754 floating-point noise to at most 1 decimal place", () => {
            expect(formatAltitude(null)).toBe("--");
            expect(formatAltitude(undefined, "N/A")).toBe("N/A");
            expect(formatAltitude(Number.NaN)).toBe("--");
            expect(formatAltitude(130)).toBe("130 m");
            expect(formatAltitude(120.19999999999999)).toBe("120.2 m");
            expect(formatAltitude(0.20000000000000284)).toBe("0.2 m");
            expect(formatAltitude(-0.01)).toBe("0 m");
        });
    });

    describe("formatDuration", () => {
        it("formats seconds, minutes, and hours cleanly", () => {
            expect(formatDuration(-5)).toBe("0s");
            expect(formatDuration(45)).toBe("45s");
            expect(formatDuration(65)).toBe("1m 05s");
            expect(formatDuration(3600)).toBe("1h");
            expect(formatDuration(3720)).toBe("1h 2m");
        });
    });

    describe("formatDistance", () => {
        it("formats meters and kilometers with fallback for empty inputs", () => {
            expect(formatDistance(null)).toBe("--");
            expect(formatDistance(undefined, 1, "N/A")).toBe("N/A");
            expect(formatDistance(Number.NaN)).toBe("--");
            expect(formatDistance(420.4)).toBe("420 m");
            expect(formatDistance(1500)).toBe("1.5 km");
            expect(formatDistance(2345, 2)).toBe("2.35 km");
        });
    });

    describe("toValidDate", () => {
        it("parses ISO strings, strips bracketed timezone suffixes, and rejects invalid input", () => {
            expect(toValidDate(null)).toBeNull();
            expect(toValidDate("")).toBeNull();
            expect(toValidDate("not-a-date")).toBeNull();

            const parsed = toValidDate("2026-12-13T10:30:00Z[UTC]");
            expect(parsed).toBeInstanceOf(Date);
            expect(parsed?.toISOString()).toBe("2026-12-13T10:30:00.000Z");

            const epoch = toValidDate(0);
            expect(epoch?.getTime()).toBe(0);
        });
    });
});
