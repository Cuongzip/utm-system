"use client";

import { useTranslations } from "next-intl";
import { Maximize, Radio } from "lucide-react";
import { StatusBadge } from "@/components/ui";
import { cn } from "@/lib";

interface ReplayMapToolbarProps {
    followUav: boolean;
    isRouteFitted?: boolean;
    onToggleFollowUav: () => void;
    onFitRoute: () => void;
    filterAirspace: boolean;
    onToggleAirspace: () => void;
    filterHubs: boolean;
    onToggleHubs: () => void;
    filterAdsb: boolean;
    onToggleAdsb: () => void;
}

export function ReplayMapToolbar({
    followUav,
    isRouteFitted = false,
    onToggleFollowUav,
    onFitRoute,
    filterAirspace,
    onToggleAirspace,
    filterHubs,
    onToggleHubs,
    filterAdsb,
    onToggleAdsb,
}: ReplayMapToolbarProps) {
    const td = useTranslations("flights.deck");
    const tCtrl = useTranslations("controlCenter");

    return (
        <div className="px-3.5 py-2 flex flex-wrap items-center justify-between gap-2 border-b border-[var(--color-border-default)] bg-white z-10">
            <div className="flex items-center gap-2">
                <StatusBadge status="standby" label={td("replayBadge")} />
                <button
                    type="button"
                    aria-pressed={followUav}
                    onClick={onToggleFollowUav}
                    className={cn(
                        "inline-flex items-center gap-1 h-8 px-2.5 text-xs font-sans font-semibold transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset",
                        followUav
                            ? "chamfer-xs bg-[var(--color-accent)] hover:bg-[var(--color-accent-hover)] active:bg-[var(--color-accent-active)] text-white focus-visible:ring-white"
                            : "chamfer-border-xs [--chamfer-bg:#ffffff] hover:[--chamfer-bg:var(--color-surface-card)] hover:[--chamfer-border:var(--color-border-dark)] text-[var(--color-text-secondary)] focus-visible:ring-[var(--color-accent)]"
                    )}
                >
                    <Radio className="w-3 h-3" aria-hidden="true" />
                    <span>{td("followUav")}</span>
                </button>
                <button
                    type="button"
                    aria-pressed={isRouteFitted}
                    onClick={onFitRoute}
                    className={cn(
                        "inline-flex items-center gap-1 h-8 px-2.5 text-xs font-sans font-semibold transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset",
                        isRouteFitted
                            ? "chamfer-xs bg-[var(--color-accent)] hover:bg-[var(--color-accent-hover)] active:bg-[var(--color-accent-active)] text-white focus-visible:ring-white"
                            : "chamfer-border-xs [--chamfer-bg:#ffffff] hover:[--chamfer-bg:var(--color-surface-card)] hover:[--chamfer-border:var(--color-border-dark)] active:[--chamfer-bg:var(--color-accent)] active:[--chamfer-border:var(--color-accent)] active:text-white text-[var(--color-text-secondary)] focus-visible:ring-[var(--color-accent)]"
                    )}
                >
                    <Maximize className="w-3 h-3" aria-hidden="true" />
                    <span>{td("fitRoute")}</span>
                </button>
            </div>

            <div className="flex flex-wrap items-center gap-1.5">
                <button
                    type="button"
                    aria-pressed={filterAirspace}
                    onClick={onToggleAirspace}
                    className={cn(
                        "inline-flex items-center gap-1.5 h-8 px-2.5 text-xs font-sans font-semibold transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]",
                        filterAirspace
                            ? "chamfer-xs bg-[var(--color-accent)] hover:bg-[var(--color-accent-hover)] text-white"
                            : "chamfer-border-xs [--chamfer-bg:#ffffff] hover:[--chamfer-bg:var(--color-surface-card)] hover:[--chamfer-border:var(--color-border-dark)] text-[var(--color-text-secondary)]"
                    )}
                >
                    <span
                        aria-hidden="true"
                        className={cn(
                            "w-1.5 h-1.5 rounded-full shrink-0",
                            filterAirspace ? "bg-rose-300" : "bg-[var(--color-status-alert-text)]"
                        )}
                    />
                    <span>{tCtrl("layerAirspace")}</span>
                </button>
                <button
                    type="button"
                    aria-pressed={filterHubs}
                    onClick={onToggleHubs}
                    className={cn(
                        "inline-flex items-center gap-1.5 h-8 px-2.5 text-xs font-sans font-semibold transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]",
                        filterHubs
                            ? "chamfer-xs bg-[var(--color-accent)] hover:bg-[var(--color-accent-hover)] text-white"
                            : "chamfer-border-xs [--chamfer-bg:#ffffff] hover:[--chamfer-bg:var(--color-surface-card)] hover:[--chamfer-border:var(--color-border-dark)] text-[var(--color-text-secondary)]"
                    )}
                >
                    <span
                        aria-hidden="true"
                        className={cn(
                            "w-1.5 h-1.5 rounded-full shrink-0",
                            filterHubs ? "bg-sky-300" : "bg-[var(--color-accent)]"
                        )}
                    />
                    <span>{tCtrl("layerHubs")}</span>
                </button>
                <button
                    type="button"
                    aria-pressed={filterAdsb}
                    onClick={onToggleAdsb}
                    className={cn(
                        "inline-flex items-center gap-1.5 h-8 px-2.5 text-xs font-sans font-semibold transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]",
                        filterAdsb
                            ? "chamfer-xs bg-[var(--color-accent)] hover:bg-[var(--color-accent-hover)] text-white"
                            : "chamfer-border-xs [--chamfer-bg:#ffffff] hover:[--chamfer-bg:var(--color-surface-card)] hover:[--chamfer-border:var(--color-border-dark)] text-[var(--color-text-secondary)]"
                    )}
                >
                    <span
                        aria-hidden="true"
                        className={cn(
                            "w-1.5 h-1.5 rounded-full shrink-0",
                            filterAdsb ? "bg-amber-300" : "bg-[var(--color-status-connecting-text)]"
                        )}
                    />
                    <span>{tCtrl("layerAdsb")}</span>
                </button>
            </div>
        </div>
    );
}
