"use client";

import React from "react";
import Link from "next/link";
import { cn } from "@/lib";
import { ChamferCard } from "./ChamferCard";
import { Skeleton } from "./Skeleton";

export type KpiTone = "neutral" | "accent" | "warning" | "critical";

export interface KpiItem {
    id: string;
    label: string;
    value: string | number;
    subValue?: React.ReactNode;
    icon?: React.ComponentType<{ className?: string }>;
    tone?: KpiTone;
    href?: string;
    active?: boolean;
    onClick?: () => void;
}

interface KpiStripProps {
    items: KpiItem[];
    loading?: boolean;
    columns?: 3 | 4 | 5 | 6;
    footerBar?: React.ReactNode;
    className?: string;
}

const GRID_COL_CLASSES: Record<NonNullable<KpiStripProps["columns"]>, string> = {
    3: "grid-cols-1 sm:grid-cols-3",
    4: "grid-cols-2 lg:grid-cols-4",
    5: "grid-cols-2 sm:grid-cols-3 xl:grid-cols-5",
    6: "grid-cols-2 sm:grid-cols-3 xl:grid-cols-6",
};

const TONE_CELL_CLASSES: Record<KpiTone, string> = {
    neutral: "bg-[var(--color-surface-panel)]",
    accent: "bg-[var(--color-surface-panel)]",
    warning: "bg-[var(--color-surface-panel)]",
    critical: "bg-[var(--color-surface-panel)]",
};

const TONE_VALUE_CLASSES: Record<KpiTone, string> = {
    neutral: "text-[var(--color-text-primary)]",
    accent: "text-[var(--color-accent-hover)]",
    warning: "text-[var(--color-status-connecting-text)]",
    critical: "text-[var(--color-status-alert-text)]",
};

const TONE_SUBVALUE_CLASSES: Record<KpiTone, string> = {
    neutral: "text-[var(--color-text-muted)]",
    accent: "text-[var(--color-accent-hover)] font-medium",
    warning: "text-[var(--color-status-connecting-text)] font-semibold",
    critical: "text-[var(--color-status-alert-text)] font-semibold",
};

const TONE_ICON_CLASSES: Record<KpiTone, string> = {
    neutral: "text-[var(--color-text-muted)]",
    accent: "text-[var(--color-accent)]",
    warning: "text-[var(--color-status-connecting-text)]",
    critical: "text-[var(--color-status-alert-text)]",
};

export function KpiStrip({ items, loading = false, columns, footerBar, className }: KpiStripProps) {
    const resolvedCols =
        columns ?? (items.length === 3 ? 3 : items.length === 5 ? 5 : items.length >= 6 ? 6 : 4);

    return (
        <ChamferCard
            size="md"
            className={cn("w-full shrink-0", className)}
            innerClassName="overflow-hidden"
        >
            <div
                className={cn(
                    "grid gap-px bg-[var(--color-border-default)] w-full",
                    GRID_COL_CLASSES[resolvedCols]
                )}
            >
                {items.map((item) => {
                    const Icon = item.icon;
                    const tone: KpiTone = item.tone ?? "neutral";
                    const isButton = Boolean(item.onClick);
                    const cellContent = (
                        <>
                            <div className="flex items-center justify-between gap-2 w-full">
                                <span className="text-xs font-sans font-semibold text-[var(--color-text-secondary)] truncate">
                                    {item.label}
                                </span>
                                {Icon && (
                                    <Icon
                                        className={cn("w-4 h-4 shrink-0", TONE_ICON_CLASSES[tone])}
                                        aria-hidden="true"
                                    />
                                )}
                            </div>

                            {loading ? (
                                <div className="flex items-baseline gap-2 pt-1" aria-busy="true">
                                    <Skeleton className="h-6 w-12" />
                                    <Skeleton className="h-3 w-16" />
                                </div>
                            ) : (
                                <div className="flex flex-wrap items-baseline justify-between gap-x-2 gap-y-0.5 pt-0.5">
                                    <span
                                        className={cn(
                                            "font-mono text-2xl font-bold tabular-nums tracking-tight leading-tight",
                                            TONE_VALUE_CLASSES[tone]
                                        )}
                                    >
                                        {item.value}
                                    </span>
                                    {item.subValue && (
                                        <span
                                            className={cn(
                                                "text-[11px] font-sans truncate",
                                                TONE_SUBVALUE_CLASSES[tone]
                                            )}
                                        >
                                            {item.subValue}
                                        </span>
                                    )}
                                </div>
                            )}
                        </>
                    );

                    if (isButton) {
                        return (
                            <button
                                key={item.id}
                                type="button"
                                aria-pressed={item.active}
                                onClick={item.onClick}
                                className={cn(
                                    "relative px-4 py-3 min-h-[44px] flex flex-col justify-start gap-1.5 text-left transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]",
                                    item.active
                                        ? "bg-[var(--color-accent-tint)] ring-1 ring-inset ring-[var(--color-accent)]/35"
                                        : cn(
                                              TONE_CELL_CLASSES[tone],
                                              "hover:bg-[var(--color-surface-card)]"
                                          )
                                )}
                            >
                                {cellContent}
                            </button>
                        );
                    }

                    if (item.href) {
                        return (
                            <Link
                                key={item.id}
                                href={item.href}
                                className={cn(
                                    "relative px-4 py-3 min-h-[44px] flex flex-col justify-start gap-1.5 text-left no-underline transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)] hover:bg-[var(--color-surface-card)]",
                                    TONE_CELL_CLASSES[tone]
                                )}
                            >
                                {cellContent}
                            </Link>
                        );
                    }

                    return (
                        <div
                            key={item.id}
                            className={cn(
                                "px-4 py-3 flex flex-col justify-start gap-1.5 min-w-0",
                                TONE_CELL_CLASSES[tone]
                            )}
                        >
                            {cellContent}
                        </div>
                    );
                })}
            </div>

            {footerBar && (
                <div className="border-t border-[var(--color-border-default)] bg-[var(--color-surface-panel)]">
                    {footerBar}
                </div>
            )}
        </ChamferCard>
    );
}
