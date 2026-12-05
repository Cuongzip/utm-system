"use client";

import { useTranslations } from "next-intl";
import { cn } from "@/lib";
import { ROUTE_STYLE_TOKENS } from "./mapTokens";

export type TrajectoryLegendItem =
    "plan" | "flown" | "live" | "actual" | "remaining" | "forecast" | "cpa" | "preview" | "goto";

type MapLegendKey = "legendPlan" | "legendLive" | "legendActual" | "legendRemaining" | "legendGoto";
type ForesightLegendKey = "legendFlown" | "legendForecast" | "legendCpa" | "legendPreview";

type LegendVisualSpec = (
    | { namespace: "map"; labelKey: MapLegendKey }
    | { namespace: "foresight"; labelKey: ForesightLegendKey }
) & {
    stroke: string;
    strokeWidth: number;
    strokeDasharray?: string;
    strokeOpacity?: number;
    strokeLinecap?: "round" | "butt";
    darkBackdrop?: boolean;
    textClassName?: string;
};

const LEGEND_SPECS: Record<TrajectoryLegendItem, LegendVisualSpec> = {
    plan: {
        namespace: "map",
        labelKey: "legendPlan",
        stroke: ROUTE_STYLE_TOKENS.planned.color,
        strokeWidth: 2.2,
        strokeDasharray: "7 3",
    },
    flown: {
        namespace: "foresight",
        labelKey: "legendFlown",
        stroke: ROUTE_STYLE_TOKENS.actual.liveColor,
        strokeWidth: 3,
        strokeLinecap: "round",
    },
    live: {
        namespace: "map",
        labelKey: "legendLive",
        stroke: ROUTE_STYLE_TOKENS.actual.liveColor,
        strokeWidth: 3,
        strokeLinecap: "round",
    },
    actual: {
        namespace: "map",
        labelKey: "legendActual",
        stroke: ROUTE_STYLE_TOKENS.actual.replayColor,
        strokeWidth: 3,
        strokeLinecap: "round",
    },
    remaining: {
        namespace: "map",
        labelKey: "legendRemaining",
        stroke: ROUTE_STYLE_TOKENS.replayRemaining.color,
        strokeWidth: 2,
        strokeDasharray: "2 3",
        strokeOpacity: 0.65,
        textClassName: "text-slate-300",
    },
    forecast: {
        namespace: "foresight",
        labelKey: "legendForecast",
        stroke: ROUTE_STYLE_TOKENS.forecast.fallbackColor,
        strokeWidth: 2.6,
        strokeDasharray: "4 3",
        darkBackdrop: true,
    },
    cpa: {
        namespace: "foresight",
        labelKey: "legendCpa",
        stroke: ROUTE_STYLE_TOKENS.cpa.color,
        strokeWidth: 3.2,
        strokeLinecap: "round",
    },
    preview: {
        namespace: "foresight",
        labelKey: "legendPreview",
        stroke: ROUTE_STYLE_TOKENS.preview.color,
        strokeWidth: 3,
        strokeLinecap: "round",
    },
    goto: {
        namespace: "map",
        labelKey: "legendGoto",
        stroke: ROUTE_STYLE_TOKENS.goto.color,
        strokeWidth: 2.2,
        strokeDasharray: "5 3",
        textClassName: "text-amber-300",
    },
};

interface MapTrajectoryLegendProps {
    items: readonly TrajectoryLegendItem[];
    className?: string;
}

export function MapTrajectoryLegend({ items, className }: MapTrajectoryLegendProps) {
    const tMap = useTranslations("map");
    const tForesight = useTranslations("foresight");

    return (
        <div
            className={cn(
                "inline-flex items-center gap-x-2.5 sm:gap-x-3 whitespace-nowrap",
                className
            )}
        >
            {items.map((item) => {
                const spec = LEGEND_SPECS[item];
                const label =
                    spec.namespace === "map" ? tMap(spec.labelKey) : tForesight(spec.labelKey);

                return (
                    <span
                        key={item}
                        className={cn("inline-flex items-center gap-1.5", spec.textClassName)}
                    >
                        <svg
                            width="20"
                            height="6"
                            viewBox="0 0 20 6"
                            aria-hidden="true"
                            className="shrink-0"
                        >
                            {spec.darkBackdrop && (
                                <line
                                    x1="0"
                                    y1="3"
                                    x2="20"
                                    y2="3"
                                    stroke={ROUTE_STYLE_TOKENS.forecast.gapColor}
                                    strokeWidth="3"
                                    strokeOpacity="0.92"
                                />
                            )}
                            <line
                                x1="0"
                                y1="3"
                                x2="20"
                                y2="3"
                                stroke={spec.stroke}
                                strokeWidth={spec.strokeWidth}
                                strokeDasharray={spec.strokeDasharray}
                                strokeOpacity={spec.strokeOpacity}
                                strokeLinecap={spec.strokeLinecap}
                            />
                        </svg>
                        <span>{label}</span>
                    </span>
                );
            })}
        </div>
    );
}
