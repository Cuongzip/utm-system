"use client";

import React from "react";
import { cn } from "@/lib";

export interface UnderlineTabItem<T extends string = string> {
    id: T;
    label: string;
    count?: number;
}

interface UnderlineTabsProps<T extends string = string> {
    tabs: readonly UnderlineTabItem<T>[];
    activeTab: T;
    onTabChange: (tab: T) => void;
    ariaLabel?: string;
    rightSlot?: React.ReactNode;
    className?: string;
}

export function UnderlineTabs<T extends string = string>({
    tabs,
    activeTab,
    onTabChange,
    ariaLabel = "Section views",
    rightSlot,
    className,
}: UnderlineTabsProps<T>) {
    return (
        <div
            className={cn(
                "flex flex-wrap items-center justify-between gap-3 border-b border-[var(--color-border-default)]",
                className
            )}
        >
            <div className="relative min-w-0 flex-1 max-w-full">
                <div
                    role="tablist"
                    aria-label={ariaLabel}
                    className="flex items-center gap-1 overflow-x-auto utm-scroll -mb-px max-w-full pr-6 sm:pr-0"
                >
                    {tabs.map((tab) => {
                        const selected = activeTab === tab.id;
                        return (
                            <button
                                key={tab.id}
                                type="button"
                                role="tab"
                                aria-selected={selected}
                                onClick={() => onTabChange(tab.id)}
                                className={cn(
                                    "px-3 sm:px-3.5 min-h-[44px] lg:min-h-0 py-2.5 text-xs font-sans font-semibold border-b-2 transition-colors whitespace-nowrap shrink-0 inline-flex items-center gap-2 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]",
                                    selected
                                        ? "border-[var(--color-accent)] text-[var(--color-accent-hover)]"
                                        : "border-transparent text-[var(--color-text-secondary)] hover:text-[var(--color-text-primary)]"
                                )}
                            >
                                <span>{tab.label}</span>
                                {tab.count !== undefined && tab.count > 0 && (
                                    <span
                                        className={cn(
                                            "px-1.5 py-0.5 rounded text-[10px] font-mono font-bold tabular-nums leading-none",
                                            selected
                                                ? "bg-[var(--color-accent-active)] text-white"
                                                : "bg-[#E2E8F0] text-[#334155]"
                                        )}
                                    >
                                        {tab.count}
                                    </span>
                                )}
                            </button>
                        );
                    })}
                </div>
                <div
                    aria-hidden="true"
                    className="pointer-events-none sm:hidden absolute inset-y-0 right-0 w-7 bg-gradient-to-l from-[var(--color-surface-base)] via-[var(--color-surface-base)]/80 to-transparent"
                />
            </div>

            {rightSlot && <div className="flex items-center gap-2 pb-1.5">{rightSlot}</div>}
        </div>
    );
}
