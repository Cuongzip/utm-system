import Link from "next/link";
import { useLocale, useTranslations } from "next-intl";
import { formatStatusFallback, type AppLocale } from "@/i18n";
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

    return (
        <div className="rounded-md border border-[var(--color-border-default)] bg-white px-3.5 py-3 space-y-2">
            <h4 className="font-sans text-[11px] font-bold uppercase tracking-wider text-[var(--color-text-primary)]">
                {t("detail.resolutionHeading")}
            </h4>
            <dl className="grid grid-cols-1 sm:grid-cols-2 gap-x-4 gap-y-2 text-xs font-sans">
                {conflict.detectionMethod && (
                    <div>
                        <dt className="text-[11px] text-[var(--color-text-muted)]">
                            {t("detail.detectionMethod")}
                        </dt>
                        <dd className="font-medium text-[var(--color-text-primary)] mt-0.5">
                            {formatStatusFallback(conflict.detectionMethod)}
                        </dd>
                    </div>
                )}
                {conflict.detectedAt && (
                    <div>
                        <dt className="text-[11px] text-[var(--color-text-muted)]">
                            {t("detail.detectedAt")}
                        </dt>
                        <dd className="font-mono font-medium text-[var(--color-text-primary)] tabular-nums mt-0.5">
                            {formatDateTime(conflict.detectedAt)}
                        </dd>
                    </div>
                )}
                {formattedStrategy && (
                    <div>
                        <dt className="text-[11px] text-[var(--color-text-muted)]">
                            {t("detail.resolutionStrategy")}
                        </dt>
                        <dd className="font-semibold text-[var(--color-text-primary)] mt-0.5">
                            {formattedStrategy}
                        </dd>
                    </div>
                )}
                {conflict.resolvedAt && (
                    <div>
                        <dt className="text-[11px] text-[var(--color-text-muted)]">
                            {t("detail.resolvedAt")}
                        </dt>
                        <dd className="font-mono font-medium text-[var(--color-text-primary)] tabular-nums mt-0.5">
                            {formatDateTime(conflict.resolvedAt)}
                        </dd>
                    </div>
                )}
                {conflict.resolvedBy && (
                    <div>
                        <dt className="text-[11px] text-[var(--color-text-muted)]">
                            {t("detail.resolvedBy")}
                        </dt>
                        <dd className="font-mono font-medium text-[var(--color-text-primary)] mt-0.5 break-all">
                            {conflict.resolvedBy}
                        </dd>
                    </div>
                )}
                {actionTargetFlightId && actionTargetFlightLabel && (
                    <div>
                        <dt className="text-[11px] text-[var(--color-text-muted)]">
                            {t("detail.targetFlight")}
                        </dt>
                        <dd className="mt-0.5">
                            <Link
                                href={`/dashboard/flights/${actionTargetFlightId}`}
                                className="font-mono font-semibold text-[var(--color-text-primary)] hover:underline underline-offset-2 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded"
                            >
                                {actionTargetFlightLabel}
                            </Link>
                        </dd>
                    </div>
                )}
                {actionTargetAlt != null && (
                    <div>
                        <dt className="text-[11px] text-[var(--color-text-muted)]">
                            {t("detail.targetAltitude")}
                        </dt>
                        <dd className="font-mono font-semibold text-[var(--color-text-primary)] tabular-nums mt-0.5">
                            {formatAltitude(actionTargetAlt)}
                        </dd>
                    </div>
                )}
                {actionTargetSpeed != null && (
                    <div>
                        <dt className="text-[11px] text-[var(--color-text-muted)]">
                            {t("detail.targetSpeed")}
                        </dt>
                        <dd className="font-mono font-semibold text-[var(--color-text-primary)] tabular-nums mt-0.5">
                            {actionTargetSpeed} m/s
                        </dd>
                    </div>
                )}
                {actionSummary && (
                    <div className="sm:col-span-2">
                        <dt className="text-[11px] text-[var(--color-text-muted)]">
                            {t("detail.actionSummary")}
                        </dt>
                        <dd className="text-[var(--color-text-primary)] mt-0.5 break-words leading-relaxed">
                            {actionSummary}
                        </dd>
                    </div>
                )}
                {actionNotes && (
                    <div className="sm:col-span-2">
                        <dt className="text-[11px] text-[var(--color-text-muted)]">
                            {t("detail.operatorNotes")}
                        </dt>
                        <dd className="text-[var(--color-text-primary)] mt-0.5 break-words leading-relaxed">
                            {actionNotes}
                        </dd>
                    </div>
                )}
            </dl>
        </div>
    );
}
