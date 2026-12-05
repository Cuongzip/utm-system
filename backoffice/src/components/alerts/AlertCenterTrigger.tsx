"use client";

import { useTranslations } from "next-intl";
import { Bell, BellRing, Siren } from "lucide-react";
import { useLiveAlerts } from "@/hooks";
import { cn } from "@/lib";

interface AlertCenterTriggerProps {
    variant?: "icon" | "docked";
    tone?: "light" | "dark";
    className?: string;
}

export function AlertCenterTrigger({
    variant = "icon",
    tone = "light",
    className,
}: AlertCenterTriggerProps) {
    const t = useTranslations("alerts");
    const tNav = useTranslations("nav");
    const { totalCount, highestTier, isDrawerOpen, openDrawer } = useLiveAlerts();

    const hasAlerts = totalCount > 0 && highestTier !== null;
    const countText = totalCount > 99 ? "99+" : String(totalCount);
    const ariaLabel = hasAlerts
        ? t("openAlertCenterWithCount", { count: totalCount })
        : t("openAlertCenter");

    const Icon = !hasAlerts ? Bell : highestTier === "critical" ? Siren : BellRing;

    if (variant === "docked") {
        return (
            <button
                type="button"
                onClick={openDrawer}
                title={ariaLabel}
                aria-label={ariaLabel}
                aria-expanded={isDrawerOpen}
                aria-haspopup="dialog"
                className={cn(
                    "group relative flex items-center justify-between gap-2 w-full px-3 py-1.5 rounded-md text-xs font-medium transition-colors text-left focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]",
                    isDrawerOpen
                        ? "text-[var(--color-accent-hover)] bg-[var(--color-accent-tint)] font-semibold ring-1 ring-inset ring-[var(--color-border-default)]"
                        : "text-[var(--color-text-secondary)] hover:text-[var(--color-text-primary)] hover:bg-[var(--color-surface-card)]",
                    className
                )}
            >
                <span className="flex items-center min-w-0">
                    <Bell
                        className={cn(
                            "h-4 w-4 mr-2.5 shrink-0",
                            isDrawerOpen
                                ? "text-[var(--color-accent-active)]"
                                : "text-[var(--color-text-muted)] group-hover:text-[var(--color-text-primary)]"
                        )}
                        aria-hidden="true"
                    />
                    <span className="truncate">{tNav("alerts")}</span>
                </span>
                {hasAlerts && (
                    <span
                        className={cn(
                            "px-1.5 py-0.5 rounded-[4px] font-mono text-[11px] font-bold tabular-nums leading-tight shrink-0 transition-colors",
                            isDrawerOpen ? "bg-[#0F172A] text-white" : "bg-[#E2E8F0] text-[#334155]"
                        )}
                    >
                        {countText}
                    </span>
                )}
            </button>
        );
    }

    if (tone === "dark") {
        return (
            <button
                type="button"
                onClick={openDrawer}
                title={ariaLabel}
                aria-label={ariaLabel}
                aria-expanded={isDrawerOpen}
                aria-haspopup="dialog"
                className={cn(
                    "relative inline-flex items-center justify-center gap-1.5 chamfer-border-xs font-mono text-[11px] font-bold transition-colors shrink-0 h-7 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-slate-300",
                    hasAlerts ? "pl-2 pr-1.5" : "w-7",
                    isDrawerOpen
                        ? "[--chamfer-border:#cbd5e1] [--chamfer-bg:#e2e8f0] text-slate-950"
                        : "[--chamfer-border:#64748b] [--chamfer-bg:#0b1220] hover:[--chamfer-bg:var(--color-accent-hover)] text-slate-100 hover:text-white",
                    className
                )}
            >
                <Icon className="w-4 h-4 shrink-0" aria-hidden="true" />
                {hasAlerts && (
                    <span
                        className={cn(
                            "min-w-[18px] h-[18px] px-1 rounded-[4px] inline-flex items-center justify-center text-[10px] font-mono font-bold tabular-nums leading-none",
                            isDrawerOpen ? "bg-[#0F172A] text-white" : "bg-slate-200 text-[#0F172A]"
                        )}
                    >
                        {countText}
                    </span>
                )}
            </button>
        );
    }

    return (
        <button
            type="button"
            onClick={openDrawer}
            title={ariaLabel}
            aria-label={ariaLabel}
            aria-expanded={isDrawerOpen}
            aria-haspopup="dialog"
            className={cn(
                "group relative p-[1px] chamfer-xs transition-colors shrink-0 focus-visible:outline-none",
                isDrawerOpen
                    ? "bg-[var(--color-accent)]"
                    : "bg-[var(--color-border-control)] hover:bg-[var(--color-border-dark)]"
            )}
        >
            <span
                className={cn(
                    "inline-flex items-center justify-center gap-1.5 chamfer-xs font-mono text-[11px] font-bold transition-colors h-8 group-focus-visible:ring-2 group-focus-visible:ring-inset group-focus-visible:ring-[var(--color-accent)]",
                    hasAlerts ? "px-2.5" : "w-8",
                    isDrawerOpen
                        ? "bg-[var(--color-accent-tint)] text-[var(--color-accent-hover)]"
                        : "bg-white text-[var(--color-text-secondary)] group-hover:bg-[var(--color-surface-card)] group-hover:text-[var(--color-text-primary)]",
                    className
                )}
            >
                <Icon className="w-4 h-4 shrink-0" aria-hidden="true" />
                {hasAlerts && (
                    <span
                        className={cn(
                            "min-w-[18px] h-[18px] px-1 rounded-[4px] inline-flex items-center justify-center text-[10px] font-mono font-bold tabular-nums leading-none",
                            isDrawerOpen ? "bg-[#0F172A] text-white" : "bg-[#E2E8F0] text-[#334155]"
                        )}
                    >
                        {countText}
                    </span>
                )}
            </span>
        </button>
    );
}
