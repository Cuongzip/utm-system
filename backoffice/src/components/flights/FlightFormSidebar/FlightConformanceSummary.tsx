import { useTranslations } from "next-intl";
import { StatusBadge } from "@/components/ui";
import { CONFORMANCE_STATUS, type Flight, type FlightConformance } from "@/types";
import { formatDateTime } from "@/utils";

export function FlightAuthorizationSummary({ flight }: { flight: Flight }) {
    const t = useTranslations("flights");
    if (!flight.authorizationUuid && !flight.activationDeadline) return null;

    return (
        <div className="rounded-md border border-[var(--color-border-default)] bg-white px-3 py-2 text-[11px] font-sans text-slate-700 space-y-1">
            {flight.authorizationUuid && (
                <div className="flex items-center justify-between gap-2">
                    <span className="text-[var(--color-text-muted)]">
                        {t("details.authorizationUuidLabel")}
                    </span>
                    <span
                        className="font-mono text-slate-900 truncate"
                        title={flight.authorizationUuid}
                    >
                        {flight.authorizationUuid}
                    </span>
                </div>
            )}
            {flight.activationDeadline && (
                <div className="flex items-center justify-between gap-2">
                    <span className="text-[var(--color-text-muted)]">
                        {t("details.activationWindowLabel")}
                    </span>
                    <span className="font-mono text-slate-900 tabular-nums">
                        {formatDateTime(flight.activationDeadline)}
                    </span>
                </div>
            )}
            {flight.activationConfirmedAt && (
                <div className="flex items-center justify-between gap-2">
                    <span className="text-[var(--color-text-muted)]">
                        {t("details.activationConfirmedLabel")}
                    </span>
                    <span className="font-mono text-slate-900 tabular-nums">
                        {formatDateTime(flight.activationConfirmedAt)}
                    </span>
                </div>
            )}
        </div>
    );
}

export function FlightConformanceCard({
    conformance,
    fallbackLateralLimit,
    fallbackVerticalLimit,
}: {
    conformance?: FlightConformance | null;
    fallbackLateralLimit: number;
    fallbackVerticalLimit: number;
}) {
    const t = useTranslations("flights");
    if (!conformance?.status || conformance.status === CONFORMANCE_STATUS.UNKNOWN) return null;

    const lateralErr = conformance.crossTrackErrorM;
    const lateralLimit = conformance.corridorRadiusM ?? fallbackLateralLimit;
    const verticalErr = conformance.verticalErrorM;
    const verticalLimit = conformance.altitudeBufferM ?? fallbackVerticalLimit;

    return (
        <div className="px-3 py-2.5 border border-[var(--color-border-default)] rounded-md bg-white flex items-center justify-between gap-2 text-xs">
            <div className="min-w-0">
                <span className="text-[11px] font-sans font-bold uppercase tracking-wider text-[var(--color-text-primary)] block">
                    {t("details.corridor4d")}
                </span>
                {(lateralErr != null || verticalErr != null) && (
                    <span className="text-[11px] font-sans text-[var(--color-text-secondary)] mt-0.5 block tabular-nums truncate">
                        {t("details.corridorMetrics", {
                            lat: (lateralErr ?? 0).toFixed(1),
                            latLimit: lateralLimit,
                            vert: (verticalErr ?? 0).toFixed(1),
                            vertLimit: verticalLimit,
                        })}
                    </span>
                )}
                {conformance.conformanceRatePct != null && (
                    <span className="text-[11px] font-sans text-[var(--color-text-secondary)] mt-0.5 block tabular-nums truncate">
                        {t("details.conformanceSla", {
                            rate: conformance.conformanceRatePct.toFixed(1),
                            count: conformance.excursionCount ?? 0,
                        })}
                    </span>
                )}
            </div>
            <span className="shrink-0">
                <StatusBadge status={conformance.status} />
            </span>
        </div>
    );
}
