"use client";

import type { ComponentType } from "react";
import { cn } from "@/lib";

export type MapLayerTone = "airspace" | "hubs" | "traffic" | "adsb" | "foresight";

const LAYER_DOT_STYLES: Record<MapLayerTone, { active: string; inactive: string }> = {
    airspace: {
        active: "bg-rose-300",
        inactive: "bg-[#B91C1C]",
    },
    hubs: {
        active: "bg-sky-300",
        inactive: "bg-[var(--color-accent)]",
    },
    traffic: {
        active: "bg-emerald-300",
        inactive: "bg-[#047857]",
    },
    adsb: {
        active: "bg-amber-300",
        inactive: "bg-[#B45309]",
    },
    foresight: {
        active: "bg-sky-200",
        inactive: "bg-[var(--color-accent)]",
    },
};

interface MapLayerToggleProps {
    label: string;
    active: boolean;
    onToggle: () => void;
    tone: MapLayerTone;
    count?: number;
    title?: string;
    className?: string;
}

export function MapLayerToggle({
    label,
    active,
    onToggle,
    tone,
    count,
    title,
    className,
}: MapLayerToggleProps) {
    const dotTone = LAYER_DOT_STYLES[tone];

    return (
        <button
            type="button"
            aria-pressed={active}
            onClick={onToggle}
            title={title}
            className={cn(
                "inline-flex items-center gap-1.5 h-8 px-2.5 text-xs font-sans font-semibold transition-colors shrink-0 whitespace-nowrap cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]",
                active
                    ? "chamfer-xs bg-[var(--color-accent)] hover:bg-[var(--color-accent-hover)] text-white"
                    : "chamfer-border-xs [--chamfer-bg:#ffffff] hover:[--chamfer-bg:var(--color-surface-card)] hover:[--chamfer-border:var(--color-border-dark)] text-[var(--color-text-secondary)]",
                className
            )}
        >
            <span
                aria-hidden="true"
                className={cn(
                    "w-2 h-2 rounded-full shrink-0",
                    active ? dotTone.active : dotTone.inactive
                )}
            />
            <span className={typeof count === "number" ? "tabular-nums" : undefined}>
                {typeof count === "number" ? `${label} (${count})` : label}
            </span>
        </button>
    );
}

interface MapCameraButtonProps {
    label: string;
    icon: ComponentType<{ className?: string }>;
    onClick: () => void;
    active?: boolean;
    disabled?: boolean;
    title?: string;
    className?: string;
}

export function MapCameraButton({
    label,
    icon: Icon,
    onClick,
    active,
    disabled = false,
    title,
    className,
}: MapCameraButtonProps) {
    return (
        <button
            type="button"
            aria-pressed={active !== undefined ? active : undefined}
            disabled={disabled}
            onClick={onClick}
            title={title}
            className={cn(
                "inline-flex items-center gap-1.5 h-8 px-2.5 text-xs font-sans font-semibold transition-colors shrink-0 whitespace-nowrap cursor-pointer disabled:opacity-50 disabled:cursor-not-allowed focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]",
                active
                    ? "chamfer-xs bg-[var(--color-accent)] hover:bg-[var(--color-accent-hover)] text-white"
                    : "chamfer-border-xs [--chamfer-bg:#ffffff] hover:[--chamfer-bg:var(--color-surface-card)] hover:[--chamfer-border:var(--color-border-dark)] text-[var(--color-text-secondary)]",
                className
            )}
        >
            <Icon className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />
            <span>{label}</span>
        </button>
    );
}
