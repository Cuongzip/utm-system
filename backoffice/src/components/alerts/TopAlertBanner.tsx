"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { useLocale, useTranslations } from "next-intl";
import { Check, ChevronDown, ChevronLeft, ChevronRight, ChevronUp, Loader2 } from "lucide-react";
import { ChamferCard } from "@/components/ui";
import { useLiveAlerts } from "@/hooks";
import { translateStatusLabel, type AppLocale } from "@/i18n";
import { cn } from "@/lib";
import { formatRelativeTime } from "@/utils";
import { getAlertSeverityStatus, getAlertSeverityTier, IS_COCKPIT_PATH_RE } from "./alertUtils";

export function TopAlertBanner() {
    const t = useTranslations("alerts");
    const locale = useLocale() as AppLocale;
    const pathname = usePathname();
    const {
        activeAlert,
        currentIndex,
        totalCount,
        isOverlayVisible,
        acknowledgingId,
        prevAlert,
        nextAlert,
        minimizeOverlay,
        setOverlayInteracting,
        openDrawer,
        acknowledgeAlert,
    } = useLiveAlerts();

    if (!isOverlayVisible || !activeAlert) {
        return null;
    }

    const isCockpit = Boolean(pathname && IS_COCKPIT_PATH_RE.test(pathname));
    const severityStatus = getAlertSeverityStatus(activeAlert.severity, activeAlert.status);
    const severityTier = getAlertSeverityTier(activeAlert);
    const isAcknowledging = acknowledgingId === activeAlert.id;
    const severityLabel =
        translateStatusLabel(severityStatus, locale) ??
        severityStatus.replace(/_/g, " ").toUpperCase();

    const severityColors =
        severityTier === "critical"
            ? { dot: "bg-[#F87171]", text: "text-[#FCA5A5]" }
            : severityTier === "warning"
              ? { dot: "bg-[#FBBF24]", text: "text-[#FDE68A]" }
              : { dot: "bg-[#CBD5E1]", text: "text-[#E2E8F0]" };

    const controlBg = isCockpit ? "[--chamfer-bg:#0B1220]" : "[--chamfer-bg:#334155]";
    const controlHoverBg = "hover:[--chamfer-bg:#1E293B]";

    const actionLabelMap: Record<string, string> = {
        "View Flight": t("viewFlight"),
        "View Drone": t("viewDrone"),
        "View Conflicts": t("viewConflicts"),
        "Confirm Action": t("confirmAction"),
        "Manage Incident": t("manageIncident"),
    };
    const localizedActionLabel = actionLabelMap[activeAlert.actionLabel] ?? activeAlert.actionLabel;

    return (
        <div
            className={cn(
                "pointer-events-none absolute inset-x-0 z-40 flex justify-center px-3 sm:px-6",
                isCockpit ? "top-14" : "bottom-4"
            )}
        >
            <div
                role="region"
                aria-label={t("liveSystemAlert")}
                aria-live={severityTier === "critical" ? "assertive" : "polite"}
                onMouseEnter={() => setOverlayInteracting(true)}
                onMouseLeave={() => setOverlayInteracting(false)}
                onFocus={() => setOverlayInteracting(true)}
                onBlur={(e) => {
                    if (!e.currentTarget.contains(e.relatedTarget)) {
                        setOverlayInteracting(false);
                    }
                }}
                className={cn(
                    "select-none pointer-events-auto w-fit max-w-full drop-shadow-[0_10px_24px_rgba(15,23,42,0.28)]",
                    isCockpit
                        ? "sm:max-w-[min(54rem,100%)]"
                        : "sm:max-w-[min(46rem,calc(100%-8rem))]"
                )}
            >
                <ChamferCard
                    size="sm"
                    className={isCockpit ? "bg-slate-600/90" : "bg-[#475569]"}
                    innerClassName={cn(
                        "text-white flex-col sm:flex-row sm:items-center justify-between gap-2 sm:gap-3 px-3.5 sm:px-4 py-2.5 sm:py-2",
                        isCockpit ? "bg-[#0B1220]" : "bg-[var(--color-accent)]"
                    )}
                >
                    <div className="flex items-start sm:items-center gap-2.5 sm:gap-3 min-w-0 flex-1">
                        <span
                            className={cn(
                                "inline-flex items-center gap-1.5 text-[11px] font-sans font-bold uppercase leading-tight whitespace-nowrap tracking-wide shrink-0 mt-0.5 sm:mt-0",
                                severityColors.text
                            )}
                        >
                            <span
                                aria-hidden="true"
                                className={cn(
                                    "w-2 h-2 rounded-full shrink-0 inline-block",
                                    severityColors.dot
                                )}
                            />
                            <span>{severityLabel}</span>
                        </span>

                        <span
                            className="text-xs sm:text-[13px] font-sans font-semibold text-white line-clamp-2 sm:line-clamp-none sm:truncate flex-1 min-w-0"
                            title={activeAlert.message}
                        >
                            {activeAlert.message}
                        </span>

                        <span className="text-xs font-mono text-[#CBD5E1] shrink-0 hidden md:inline whitespace-nowrap tabular-nums">
                            · {formatRelativeTime(activeAlert.timestamp)}
                        </span>
                    </div>

                    <div className="flex items-center justify-end gap-1.5 sm:gap-2 shrink-0 sm:ml-auto">
                        {totalCount > 1 && (
                            <div
                                className={cn(
                                    "inline-flex items-center h-11 sm:h-7 chamfer-border-xs [--chamfer-border:#64748B] text-[11px] font-mono text-[#E2E8F0]",
                                    controlBg
                                )}
                            >
                                <button
                                    type="button"
                                    onClick={prevAlert}
                                    aria-label={t("previousAlert")}
                                    className="min-w-11 sm:min-w-0 sm:w-6 h-full inline-flex items-center justify-center hover:text-white hover:bg-[#1E293B] transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-white"
                                >
                                    <ChevronLeft className="w-3.5 h-3.5" aria-hidden="true" />
                                </button>
                                <button
                                    type="button"
                                    onClick={openDrawer}
                                    title={t("openAlertCenter")}
                                    aria-label={t("openAlertCenterWithCount", {
                                        count: totalCount,
                                    })}
                                    className="min-w-11 sm:min-w-0 px-2 h-full tabular-nums border-x border-[#64748B]/70 hover:bg-[#1E293B] hover:text-white transition-colors cursor-pointer leading-none focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-white"
                                >
                                    {currentIndex + 1}/{totalCount}
                                </button>
                                <button
                                    type="button"
                                    onClick={nextAlert}
                                    aria-label={t("nextAlert")}
                                    className="min-w-11 sm:min-w-0 sm:w-6 h-full inline-flex items-center justify-center hover:text-white hover:bg-[#1E293B] transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-white"
                                >
                                    <ChevronRight className="w-3.5 h-3.5" aria-hidden="true" />
                                </button>
                            </div>
                        )}

                        <Link
                            href={activeAlert.actionUrl}
                            className={cn(
                                "h-11 sm:h-7 px-3 chamfer-border-xs [--chamfer-border:#94A3B8] hover:[--chamfer-border:#CBD5E1] active:[--chamfer-bg:#0F172A] text-white font-sans font-semibold text-xs inline-flex items-center justify-center transition-colors cursor-pointer shrink-0 no-underline whitespace-nowrap focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-white",
                                controlBg,
                                controlHoverBg
                            )}
                        >
                            {localizedActionLabel}
                        </Link>

                        {activeAlert.source === "alert" && (
                            <button
                                type="button"
                                disabled={isAcknowledging}
                                onClick={() => acknowledgeAlert(activeAlert.id)}
                                title={t("acknowledgeAlert")}
                                aria-label={t("acknowledgeAlert")}
                                className={cn(
                                    "min-w-11 h-11 sm:min-w-0 sm:w-7 sm:h-7 chamfer-border-xs [--chamfer-border:#64748B] hover:[--chamfer-border:#94A3B8] text-[#E2E8F0] hover:text-white inline-flex items-center justify-center transition-colors cursor-pointer shrink-0 disabled:opacity-50 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-white",
                                    controlBg,
                                    controlHoverBg
                                )}
                            >
                                {isAcknowledging ? (
                                    <Loader2
                                        className="w-3.5 h-3.5 animate-spin"
                                        aria-hidden="true"
                                    />
                                ) : (
                                    <Check className="w-3.5 h-3.5" aria-hidden="true" />
                                )}
                            </button>
                        )}

                        <button
                            type="button"
                            onClick={minimizeOverlay}
                            title={t("minimizeAlert")}
                            aria-label={t("minimizeAlert")}
                            className={cn(
                                "min-w-11 h-11 sm:min-w-0 sm:w-7 sm:h-7 chamfer-border-xs [--chamfer-border:#64748B] hover:[--chamfer-border:#94A3B8] text-[#E2E8F0] hover:text-white inline-flex items-center justify-center transition-colors cursor-pointer shrink-0 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-white",
                                controlBg,
                                controlHoverBg
                            )}
                        >
                            {isCockpit ? (
                                <ChevronUp className="w-3.5 h-3.5" aria-hidden="true" />
                            ) : (
                                <ChevronDown className="w-3.5 h-3.5" aria-hidden="true" />
                            )}
                        </button>
                    </div>
                </ChamferCard>
            </div>
        </div>
    );
}
