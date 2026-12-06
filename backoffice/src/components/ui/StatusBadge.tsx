"use client";

import { useLocale } from "next-intl";
import { cn } from "@/lib";
import { translateStatusLabel, type AppLocale } from "@/i18n";

type StatusType =
    | "online"
    | "offline"
    | "connecting"
    | "alert"
    | "active"
    | "available"
    | "idle"
    | "in_flight"
    | "in flight"
    | "charging"
    | "maintenance"
    | "inactive"
    | "critical"
    | "high"
    | "medium"
    | "low"
    | "ok"
    | "no_fly_zone"
    | string;

type DotShape = "diamond" | "circle";

interface StatusBadgeProps {
    status: StatusType;
    label?: string;
    showDot?: boolean;
    dotShape?: DotShape;
    tone?: "light" | "dark";
    className?: string;
}

const DOT_COLOR_MAP: Record<string, string> = {
    online: "bg-emerald-600",
    live: "bg-emerald-600",
    active: "bg-emerald-600",
    running: "bg-emerald-600",
    available: "bg-emerald-600",
    conforming: "bg-emerald-600",
    conformant: "bg-emerald-600",
    approved: "bg-emerald-600",
    accepted: "bg-[#334155]",
    activated: "bg-emerald-600",
    sail_i: "bg-emerald-600",
    sail_ii: "bg-emerald-600",
    completed: "bg-emerald-600",
    success: "bg-emerald-600",
    resolved: "bg-emerald-600",
    ok: "bg-emerald-600",
    nominal: "bg-emerald-600",
    go: "bg-emerald-600",
    green: "bg-emerald-600",
    approve: "bg-emerald-600",
    vfr: "bg-emerald-600",
    safe: "bg-emerald-600",
    optimal: "bg-emerald-600",
    acceptable: "bg-emerald-600",

    alert: "bg-red-600",
    red: "bg-red-600",
    deny: "bg-red-600",
    error: "bg-red-600",
    failed: "bg-red-600",
    aborted: "bg-red-600",
    contingent: "bg-red-600",
    rid_emergency: "bg-red-600",
    conformance_timeout: "bg-red-600",
    cancelled: "bg-red-600",
    no_fly_zone: "bg-red-600",
    nfz: "bg-red-600",
    prohibited: "bg-red-600",
    critical: "bg-red-600",
    emergency: "bg-red-600",
    emergency_landing: "bg-red-600",
    diverted: "bg-red-600",
    no_go: "bg-red-600",
    unsafe: "bg-red-600",
    severe: "bg-red-600",
    lifr: "bg-red-600",
    ifr: "bg-red-600",
    detected: "bg-red-600",
    escalated: "bg-red-600",
    battery_drain: "bg-red-600",
    gps_failure: "bg-red-600",
    c2_lost: "bg-red-600",
    motor_failure: "bg-red-600",
    geofence_breach: "bg-red-600",
    revoked: "bg-red-600",
    sail_v: "bg-red-600",
    sail_vi: "bg-red-600",
    certified: "bg-red-600",

    warning: "bg-amber-600",
    amber: "bg-amber-600",
    yellow: "bg-amber-600",
    caution: "bg-amber-600",
    go_with_conditions: "bg-amber-600",
    approve_with_conditions: "bg-amber-600",
    req_authorisation: "bg-amber-600",
    conditional: "bg-amber-600",
    mvfr: "bg-amber-600",
    moderate: "bg-amber-600",
    suspended: "bg-amber-600",
    non_conforming: "bg-amber-600",
    nonconforming: "bg-amber-600",
    sail_iii: "bg-amber-600",
    sail_iv: "bg-amber-600",
    remote_id_system_failure: "bg-amber-600",
    restricted: "bg-amber-600",
    high: "bg-amber-600",
    medium: "bg-amber-600",
    paused: "bg-amber-600",
    elevated: "bg-amber-600",
    marginal: "bg-amber-600",
    notified: "bg-amber-600",
    resolving: "bg-amber-600",
    pending_confirmation: "bg-amber-600",

    connecting: "bg-amber-600",
    charging: "bg-indigo-600",
    maintenance: "bg-amber-600",
    syncing: "bg-amber-600",

    in_flight: "bg-[#334155]",
    "in flight": "bg-[#334155]",
    airborne: "bg-[#334155]",
    executing: "bg-emerald-700",
    in_progress: "bg-emerald-700",

    scheduled: "bg-slate-600",
    planned: "bg-slate-600",
    pending: "bg-slate-500",
    standby: "bg-slate-600",
    authorized: "bg-[#334155]",
    ready: "bg-[#334155]",
    corridor_transit: "bg-slate-600",
    ground: "bg-slate-600",
    acknowledged: "bg-slate-600",
    hub_corridor: "bg-slate-600",
    no_restriction: "bg-slate-600",

    offline: "bg-slate-500",
    inactive: "bg-slate-500",
    idle: "bg-slate-500",
    draft: "bg-slate-500",
    stopped: "bg-slate-500",
    dismissed: "bg-slate-500",
    rejected: "bg-slate-500",
    retired: "bg-slate-500",
    low: "bg-slate-500",
    info: "bg-slate-500",
    undeclared: "bg-slate-500",
    ended: "bg-slate-500",
};

export function StatusBadge({
    status,
    label,
    showDot = true,
    dotShape = "diamond",
    tone = "light",
    className,
}: StatusBadgeProps) {
    const locale = useLocale() as AppLocale;
    const normalized = (status || "").toLowerCase().replace(/[-\s]/g, "_");
    const displayLabel =
        label !== undefined
            ? label
            : (translateStatusLabel(status, locale) ??
              (status || "UNKNOWN").replace(/_/g, " ").toUpperCase());

    const dotShapeClass =
        dotShape === "diamond" ? "rounded-[1px] rotate-45" : "rounded-full rotate-0";
    const dotColorClass = DOT_COLOR_MAP[normalized] || "bg-slate-500";

    return (
        <span
            className={cn(
                "relative inline-flex items-center gap-1.5 p-0 text-[11px] font-bold font-sans uppercase leading-tight whitespace-nowrap tracking-wide bg-transparent border-none",
                tone === "dark" ? "text-slate-100" : "text-[var(--color-text-primary)]",
                className
            )}
        >
            {showDot && (
                <span
                    aria-hidden="true"
                    className={cn(
                        "w-1.5 h-1.5 shrink-0 inline-block",
                        dotShapeClass,
                        dotColorClass
                    )}
                />
            )}
            {displayLabel !== "" && <span>{displayLabel}</span>}
        </span>
    );
}
