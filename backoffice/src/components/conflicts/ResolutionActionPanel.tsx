import Link from "next/link";
import { useLocale, useTranslations } from "next-intl";
import { ReadoutGrid, type ReadoutGridItem } from "@/components/ui";
import { formatStatusFallback, translateStatusLabel, type AppLocale } from "@/i18n";
import type { Conflict } from "@/types";
import { formatAltitude, formatDateTime, localizeServerText } from "@/utils";
import { formatConflictFlightCode } from "./ConflictMetricsPanel";

function readNum(rec: Record<string, unknown> | undefined, ...keys: string[]): number | null {
    if (!rec) return null;
    for (const key of keys) {
        const val = rec[key];
        if (typeof val === "number" && Number.isFinite(val)) return val;
    }
    return null;
}

function readStr(rec: Record<string, unknown> | undefined, ...keys: string[]): string | null {
    if (!rec) return null;
    for (const key of keys) {
        const val = rec[key];
        if (typeof val === "string" && val.trim()) return val.trim();
    }
    return null;
}

interface ResolutionActionPanelProps {
    conflict: Conflict;
    flightMap: ReadonlyMap<string, string>;
    entityMap: ReadonlyMap<string, string>;
}

export function ResolutionActionPanel({
    conflict,
    flightMap,
    entityMap,
}: ResolutionActionPanelProps) {
    const locale = useLocale() as AppLocale;
    const t = useTranslations("conflicts");

    const formattedStrategy = conflict.resolutionStrategy
        ? t.has(`strategies.${conflict.resolutionStrategy}`)
            ? t(`strategies.${conflict.resolutionStrategy}`)
            : formatStatusFallback(conflict.resolutionStrategy)
        : null;

    const actionsRec =
        conflict.resolutionActions && typeof conflict.resolutionActions === "object"
            ? (conflict.resolutionActions as Record<string, unknown>)
            : undefined;
    const actionTargetFlightId = readStr(actionsRec, "targetFlightId");
    const actionTargetFlightLabel = formatConflictFlightCode(
        actionTargetFlightId ?? undefined,
        flightMap,
        entityMap
    );
    const actionTargetAlt = readNum(
        actionsRec,
        "targetAltitude",
        "targetAltitudeM",
        "altitudeM",
        "newAltitudeM"
    );
    const actionTargetSpeed = readNum(actionsRec, "targetSpeed", "targetSpeedMs", "speedMs");
    const rawActionSummary = readStr(actionsRec, "summary");
    const actionSummary = rawActionSummary
        ? localizeServerText(rawActionSummary, locale, { entityMap })
        : null;
    const rawActionNotes = readStr(actionsRec, "notes");
    const actionNotes = rawActionNotes
        ? localizeServerText(rawActionNotes, locale, { entityMap })
        : null;

    const isAutoClearedSystem =
        conflict.resolutionStrategy?.toLowerCase() === "auto_cleared" &&
        conflict.resolvedBy?.toUpperCase() === "SYSTEM_AUTO";
    const resolvedByDisplay =
        conflict.resolvedBy && !isAutoClearedSystem
            ? (translateStatusLabel(conflict.resolvedBy, locale) ?? conflict.resolvedBy)
            : null;

    const items: ReadoutGridItem[] = [];
    if (formattedStrategy) {
        items.push({
            key: "strategy",
            label: t("detail.resolutionStrategy"),
            value: formattedStrategy,
        });
    }
    if (conflict.resolvedAt) {
        items.push({
            key: "resolvedAt",
            label: t("detail.resolvedAt"),
            value: formatDateTime(conflict.resolvedAt),
            mono: true,
        });
    }
    if (resolvedByDisplay) {
        items.push({
            key: "resolvedBy",
            label: t("detail.resolvedBy"),
            value: resolvedByDisplay,
        });
    }
    if (actionTargetFlightId && actionTargetFlightLabel) {
        items.push({
            key: "targetFlight",
            label: t("detail.targetFlight"),
            value: (
                <Link
                    href={`/dashboard/flights/${actionTargetFlightId}`}
                    className="font-mono font-semibold text-[var(--color-text-primary)] hover:underline underline-offset-2 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded-[2px]"
                >
                    {actionTargetFlightLabel}
                </Link>
            ),
        });
    }
    if (actionTargetAlt != null) {
        items.push({
            key: "targetAltitude",
            label: t("detail.targetAltitude"),
            value: formatAltitude(actionTargetAlt),
            mono: true,
        });
    }
    if (actionTargetSpeed != null) {
        items.push({
            key: "targetSpeed",
            label: t("detail.targetSpeed"),
            value: `${actionTargetSpeed} m/s`,
            mono: true,
        });
    }
    if (actionSummary) {
        items.push({
            key: "actionSummary",
            label: t("detail.actionSummary"),
            value: actionSummary,
            fullWidth: true,
        });
    }
    if (actionNotes) {
        items.push({
            key: "actionNotes",
            label: t("detail.operatorNotes"),
            value: actionNotes,
            fullWidth: true,
        });
    }

    if (items.length === 0) return null;

    return (
        <section className="pt-4 border-t border-[var(--color-border-subtle)] space-y-3">
            <h3 className="font-sans text-xs font-bold uppercase tracking-wider text-[var(--color-text-secondary)]">
                {t("detail.resolutionHeading")}
            </h3>
            <ReadoutGrid items={items} />
        </section>
    );
}
