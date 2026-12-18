import { useMemo, useState } from "react";
import { flushSync } from "react-dom";
import { useLocale, useTranslations } from "next-intl";
import { Check, Drone, Eye, EyeOff, Loader2, PlaneTakeoff, ShieldCheck, X } from "lucide-react";
import {
    ChamferButton,
    EmptyState,
    SideDrawer,
    StatusBadge,
    getStatusDotClass,
    type SideDrawerTabItem,
} from "@/components/ui";
import { useLiveAlerts } from "@/hooks";
import { formatRelativeTime } from "@/utils";
import type { AppLocale } from "@/i18n";
import { INCIDENT_STATUS, type LiveAlertItem } from "@/types";
import {
    formatAlertTypeLabel,
    getAlertSeverityStatus,
    getAlertSeverityTier,
    resolveAlertEntities,
    type AlertSeverityTier,
} from "./alertUtils";

type FilterKey = "all" | AlertSeverityTier;
const EMPTY_ALERTS: LiveAlertItem[] = [];

export function AlertCenterDrawer() {
    const t = useTranslations("alerts");
    const tc = useTranslations("common");
    const locale = useLocale() as AppLocale;
    const {
        alerts,
        totalCount,
        tierCounts,
        entityMap,
        isOverlayMinimized,
        isDrawerOpen,
        acknowledgingId,
        alertConnected,
        emergencyConnected,
        setDrawerOpen,
        closeDrawer,
        restoreOverlay,
        acknowledgeAlert,
        dismissAlert,
        dismissAll,
    } = useLiveAlerts();

    const [filter, setFilter] = useState<FilterKey>("all");
    const [searchQuery, setSearchQuery] = useState("");
    const [prevTotalCount, setPrevTotalCount] = useState(totalCount);

    if (prevTotalCount !== totalCount) {
        setPrevTotalCount(totalCount);
        if (totalCount === 0) {
            setFilter("all");
            setSearchQuery("");
        }
    }

    const activeFilter: FilterKey = filter;
    const normalizedQuery = searchQuery.trim().toLowerCase();

    const filteredAlerts = useMemo(() => {
        if (!isDrawerOpen) return EMPTY_ALERTS;
        return alerts.filter((item) => {
            if (activeFilter !== "all" && getAlertSeverityTier(item) !== activeFilter) {
                return false;
            }
            if (!normalizedQuery) return true;
            const { flightCode, droneCode } = resolveAlertEntities(item, entityMap);
            const typeLabel = formatAlertTypeLabel(item.title, locale);
            return (
                item.message.toLowerCase().includes(normalizedQuery) ||
                item.title.toLowerCase().includes(normalizedQuery) ||
                typeLabel.toLowerCase().includes(normalizedQuery) ||
                (flightCode?.toLowerCase().includes(normalizedQuery) ?? false) ||
                (droneCode?.toLowerCase().includes(normalizedQuery) ?? false)
            );
        });
    }, [isDrawerOpen, alerts, activeFilter, normalizedQuery, entityMap, locale]);

    if (!isDrawerOpen) {
        return null;
    }

    const isStreamLive = alertConnected || emergencyConnected;
    const isFiltering = activeFilter !== "all" || normalizedQuery.length > 0;

    const filterTabs: ReadonlyArray<SideDrawerTabItem> = [
        {
            key: "all",
            label: t("filterAll"),
            count: totalCount,
        },
        {
            key: "critical",
            label: t("filterCritical"),
            count: tierCounts.critical,
            dotClass: tierCounts.critical > 0 ? getStatusDotClass("critical") : undefined,
            disabled: totalCount === 0,
            muted: tierCounts.critical === 0 && activeFilter !== "critical",
        },
        {
            key: "warning",
            label: t("filterWarning"),
            count: tierCounts.warning,
            dotClass: tierCounts.warning > 0 ? getStatusDotClass("warning") : undefined,
            disabled: totalCount === 0,
            muted: tierCounts.warning === 0 && activeFilter !== "warning",
        },
        {
            key: "advisory",
            label: t("filterAdvisory"),
            count: tierCounts.advisory,
            dotClass: tierCounts.advisory > 0 ? getStatusDotClass("advisory") : undefined,
            disabled: totalCount === 0,
            muted: tierCounts.advisory === 0 && activeFilter !== "advisory",
        },
    ];

    const clearFilters = () => {
        setFilter("all");
        setSearchQuery("");
    };

    return (
        <SideDrawer
            open={isDrawerOpen}
            onOpenChange={setDrawerOpen}
            title={t("alertCenterTitle")}
            subtitle={
                <span className="truncate text-[var(--color-text-muted)]">
                    {isStreamLive ? t("liveFeed") : t("standbyFeed")}
                </span>
            }
            closeLabel={t("closeAlertCenter")}
            tabs={filterTabs}
            activeTab={activeFilter}
            onTabChange={(key) => setFilter(key as FilterKey)}
            tabsMode="tabs"
            tabsAriaLabel={t("alertCenterTitle")}
            tabIdPrefix="alert-tab"
            tabPanelId="alert-center-tabpanel"
            search={
                totalCount > 0
                    ? {
                          value: searchQuery,
                          onChange: setSearchQuery,
                          placeholder: t("searchPlaceholder"),
                          ariaLabel: t("searchAria"),
                          clearLabel: tc("clearSearch"),
                      }
                    : undefined
            }
            footer={
                <>
                    <div className="flex items-center gap-2 min-w-0">
                        <span className="tabular-nums truncate">
                            {t("showingCount", {
                                shown: filteredAlerts.length,
                                total: totalCount,
                            })}
                        </span>
                        {isFiltering && (
                            <button
                                type="button"
                                onClick={clearFilters}
                                className="text-slate-700 hover:text-slate-950 font-semibold underline underline-offset-2 cursor-pointer shrink-0 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-slate-400 rounded"
                            >
                                {t("clearFilters")}
                            </button>
                        )}
                    </div>

                    <div className="flex items-center gap-1.5 shrink-0">
                        {isOverlayMinimized && totalCount > 0 && (
                            <ChamferButton
                                variant="outline"
                                size="xs"
                                clip="xs"
                                onClick={restoreOverlay}
                                innerClassName="font-sans"
                            >
                                <Eye className="w-3.5 h-3.5" aria-hidden="true" />
                                <span>{t("showFloatingBanner")}</span>
                            </ChamferButton>
                        )}

                        {totalCount > 0 && (
                            <ChamferButton
                                variant="outline"
                                size="xs"
                                clip="xs"
                                onClick={() => {
                                    clearFilters();
                                    dismissAll();
                                }}
                                title={t("muteForSession")}
                                innerClassName="font-sans"
                            >
                                <EyeOff className="w-3.5 h-3.5" aria-hidden="true" />
                                <span>{t("muteAll")}</span>
                            </ChamferButton>
                        )}
                    </div>
                </>
            }
        >
            {totalCount === 0 ? (
                <EmptyState
                    compact
                    icon={ShieldCheck}
                    title={t("noActiveAlertsTitle")}
                    description={t("noActiveAlertsDesc")}
                    className="py-14 px-5"
                />
            ) : filteredAlerts.length === 0 ? (
                <EmptyState
                    compact
                    title={t("noFilteredAlerts")}
                    action={{
                        label: t("clearFilters"),
                        onClick: clearFilters,
                    }}
                    className="py-12 px-5"
                />
            ) : (
                <div className="divide-y divide-[var(--color-border-subtle)]">
                    {filteredAlerts.map((item) => {
                        const severityStatus = getAlertSeverityStatus(item.severity, item.status);
                        const isPendingConfirm =
                            item.status === INCIDENT_STATUS.PENDING_CONFIRMATION;
                        const typeLabel = formatAlertTypeLabel(item.title, locale);
                        const { flightCode, droneCode } = resolveAlertEntities(item, entityMap);
                        const isAcknowledging = acknowledgingId === item.id;

                        return (
                            <article
                                key={item.id}
                                className="px-4 sm:px-5 py-3.5 bg-white transition-colors hover:bg-[var(--color-surface-base)]/60"
                            >
                                <div className="flex items-center justify-between gap-2">
                                    <div className="flex items-center gap-2 min-w-0 flex-wrap">
                                        <StatusBadge
                                            status={severityStatus}
                                            className="text-[10px]"
                                        />

                                        {isPendingConfirm && (
                                            <span className="px-1.5 py-0.5 rounded border border-[var(--color-border-default)] bg-[var(--color-surface-card)] font-mono text-[10px] font-semibold uppercase tracking-wider text-[var(--color-text-secondary)] leading-tight">
                                                {t("pendingConfirmTag")}
                                            </span>
                                        )}
                                    </div>

                                    <div className="flex items-center gap-1 shrink-0 ml-auto">
                                        <span className="font-mono text-[11px] tabular-nums text-[var(--color-text-muted)] whitespace-nowrap">
                                            {formatRelativeTime(item.timestamp)}
                                        </span>
                                        <button
                                            type="button"
                                            onClick={() => dismissAlert(item.id)}
                                            title={t("muteForSession")}
                                            aria-label={t("muteForSession")}
                                            className="min-h-11 min-w-11 lg:min-h-0 lg:min-w-0 lg:w-6 lg:h-6 rounded text-[var(--color-text-muted)] hover:text-[var(--color-text-primary)] hover:bg-[var(--color-surface-card)] inline-flex items-center justify-center transition-colors shrink-0 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]"
                                        >
                                            <X className="w-3.5 h-3.5" aria-hidden="true" />
                                        </button>
                                    </div>
                                </div>

                                <h3 className="mt-1.5 text-xs sm:text-[13px] font-sans font-semibold text-[var(--color-text-primary)] leading-snug break-words">
                                    {typeLabel}
                                </h3>

                                <p
                                    className="mt-1 text-xs text-[var(--color-text-secondary)] leading-relaxed line-clamp-3 break-words"
                                    title={item.message}
                                >
                                    {item.message}
                                </p>

                                <div className="mt-2.5 flex flex-wrap items-center justify-between gap-2">
                                    <div className="flex items-center gap-1.5 min-w-0 flex-wrap">
                                        {flightCode && (
                                            <span className="inline-flex items-center gap-1 px-1.5 py-0.5 rounded bg-[var(--color-surface-base)] border border-[var(--color-border-default)] font-mono text-[10px] font-semibold text-[var(--color-text-secondary)]">
                                                <PlaneTakeoff
                                                    className="w-2.5 h-2.5 text-[var(--color-text-muted)] shrink-0"
                                                    aria-hidden="true"
                                                />
                                                <span>{flightCode}</span>
                                            </span>
                                        )}
                                        {droneCode && (
                                            <span className="inline-flex items-center gap-1 px-1.5 py-0.5 rounded bg-[var(--color-surface-base)] border border-[var(--color-border-default)] font-mono text-[10px] font-semibold text-[var(--color-text-secondary)]">
                                                <Drone
                                                    className="w-2.5 h-2.5 text-[var(--color-text-muted)] shrink-0"
                                                    aria-hidden="true"
                                                />
                                                <span>{droneCode}</span>
                                            </span>
                                        )}
                                    </div>

                                    <div className="flex items-center gap-1.5 shrink-0 ml-auto">
                                        {item.source === "alert" && (
                                            <ChamferButton
                                                variant="outline"
                                                size="xs"
                                                clip="xs"
                                                disabled={isAcknowledging}
                                                onClick={() => acknowledgeAlert(item.id)}
                                                innerClassName="font-sans text-[11px] font-semibold px-2.5"
                                            >
                                                {isAcknowledging ? (
                                                    <Loader2
                                                        className="w-3 h-3 animate-spin"
                                                        aria-hidden="true"
                                                    />
                                                ) : (
                                                    <Check className="w-3 h-3" aria-hidden="true" />
                                                )}
                                                <span>{t("ackShort")}</span>
                                            </ChamferButton>
                                        )}

                                        <ChamferButton
                                            variant="dark"
                                            size="xs"
                                            clip="xs"
                                            href={item.actionUrl}
                                            onClick={() => flushSync(closeDrawer)}
                                            className="lg:h-[30px] px-2.5 font-sans text-[11px] font-semibold"
                                        >
                                            <span>{item.actionLabel}</span>
                                        </ChamferButton>
                                    </div>
                                </div>
                            </article>
                        );
                    })}
                </div>
            )}
        </SideDrawer>
    );
}
