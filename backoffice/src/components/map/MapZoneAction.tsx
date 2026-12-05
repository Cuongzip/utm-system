"use client";

import { useTranslations } from "next-intl";
import { Layers } from "lucide-react";
import { cn } from "@/lib";

interface MapZoneActionProps {
    active: boolean;
    onToggle: () => void;
    count: number;
}

export function MapZoneAction({ active, onToggle, count }: MapZoneActionProps) {
    const t = useTranslations("map");
    return (
        <button
            type="button"
            onClick={onToggle}
            className={cn(
                "inline-flex items-center gap-1.5 px-2.5 h-[34px] text-xs font-semibold transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]",
                active
                    ? "chamfer-border-xs [--chamfer-border:var(--color-border-control)] [--chamfer-bg:var(--color-surface-card)] text-[var(--color-text-primary)] font-bold"
                    : "chamfer-xs text-[var(--color-text-muted)] hover:bg-[var(--color-surface-card)]"
            )}
            title={t("toggleZonesTitle")}
        >
            <Layers className="w-3.5 h-3.5" />
            <span>{t("zonesCount", { count })}</span>
        </button>
    );
}
