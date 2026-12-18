"use client";

import { useLocale } from "next-intl";
import { cn } from "@/lib";
import { formatStatusFallback, translateStatusLabel, type AppLocale } from "@/i18n";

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

type AviationStatusChannel =
    | "online"
    | "ready"
    | "scheduled"
    | "caution"
    | "warning"
    | "alert"
    | "cancelled"
    | "completed"
    | "dormant";

interface StatusBadgeProps {
    status: StatusType;
    label?: string;
    showDot?: boolean;
    dotShape?: "circle";
    tone?: "light" | "dark";
    className?: string;
}

interface ChannelVisualStyle {
    dot: { light: string; dark: string };
}

const CHANNEL_VISUALS: Record<AviationStatusChannel, ChannelVisualStyle> = {
    online: {
        dot: { light: "bg-[#10B981]", dark: "bg-emerald-400" },
    },
    ready: {
        dot: { light: "bg-[#0284C7]", dark: "bg-sky-400" },
    },
    scheduled: {
        dot: { light: "bg-[#7C3AED]", dark: "bg-violet-400" },
    },
    caution: {
        dot: { light: "bg-[#F59E0B]", dark: "bg-amber-400" },
    },
    warning: {
        dot: { light: "bg-[#EA580C]", dark: "bg-orange-400" },
    },
    alert: {
        dot: { light: "bg-[#DC2626]", dark: "bg-red-400" },
    },
    cancelled: {
        dot: { light: "bg-[#DB2777]", dark: "bg-pink-400" },
    },
    completed: {
        dot: { light: "bg-[#334155]", dark: "bg-slate-200" },
    },
    dormant: {
        dot: { light: "bg-[#94A3B8]", dark: "bg-slate-500" },
    },
};

const STATUS_CHANNEL_MAP: Record<string, AviationStatusChannel> = {
    active: "online",
    online: "online",
    live: "online",
    running: "online",
    in_flight: "online",
    "in flight": "online",
    airborne: "online",
    executing: "online",
    in_progress: "online",
    conforming: "online",
    conformant: "online",
    connected: "online",
    healthy: "online",
    activated: "online",
    nominal: "online",
    ok: "online",
    go: "online",
    feasible: "online",
    green: "online",
    approve: "online",
    vfr: "online",
    safe: "online",
    optimal: "online",
    acceptable: "online",
    success: "online",
    granted: "online",
    cta2063_verified: "online",
    vn_reg_verified: "online",
    geometry_compliant: "online",
    no_restriction: "online",
    sail_i: "online",
    sail_ii: "online",

    ready: "ready",
    available: "ready",
    authorized: "ready",
    approved: "ready",
    accepted: "ready",
    assigned: "ready",
    info: "ready",
    low: "ready",
    controlled: "ready",
    corridor_transit: "ready",
    hub_corridor: "ready",
    hub_zone: "ready",

    scheduled: "scheduled",
    planned: "scheduled",
    queued: "scheduled",
    pending: "scheduled",
    armed: "scheduled",
    resolving: "scheduled",
    advisory: "scheduled",
    survey: "scheduled",

    charging: "caution",
    paused: "caution",
    connecting: "caution",
    syncing: "caution",
    medium: "caution",
    moderate: "caution",
    marginal: "caution",
    caution: "caution",
    amber: "caution",
    yellow: "caution",
    pending_verification: "caution",
    pending_confirmation: "caution",
    acknowledged: "caution",
    acked: "caution",
    notified: "caution",
    go_with_conditions: "caution",
    approve_with_conditions: "caution",
    req_authorisation: "caution",
    conditional: "caution",
    mvfr: "caution",
    sail_iii: "caution",
    sail_iv: "caution",

    maintenance: "warning",
    warning: "warning",
    high: "warning",
    degraded: "warning",
    elevated: "warning",
    suspended: "warning",
    restricted: "warning",
    temporary_restriction: "warning",
    uas_tfr: "warning",
    fdc_tfr: "warning",
    convective: "warning",
    low_stock: "warning",
    flight_suspension: "warning",
    remote_id_system_failure: "warning",
    sail_v: "warning",
    sail_vi: "warning",

    critical: "alert",
    emergency: "alert",
    alert: "alert",
    unack: "alert",
    breach: "alert",
    non_conforming: "alert",
    nonconforming: "alert",
    fault: "alert",
    no_go: "alert",
    red: "alert",
    deny: "alert",
    error: "alert",
    failed: "alert",
    aborted: "alert",
    contingent: "alert",
    forced_landing: "alert",
    permit_cancellation: "alert",
    geometry_non_compliant: "alert",
    rid_emergency: "alert",
    conformance_timeout: "alert",
    no_fly_zone: "alert",
    nfz: "alert",
    prohibited: "alert",
    emergency_exclusion: "alert",
    emergency_landing: "alert",
    diverted: "alert",
    unsafe: "alert",
    severe: "alert",
    lifr: "alert",
    ifr: "alert",
    detected: "alert",
    escalated: "alert",
    battery_drain: "alert",
    gps_failure: "alert",
    c2_lost: "alert",
    motor_failure: "alert",
    geofence_breach: "alert",

    cancelled: "cancelled",
    canceled: "cancelled",
    stopped: "cancelled",
    dismissed: "cancelled",
    retired: "cancelled",
    decommissioned: "cancelled",
    revoked: "cancelled",
    rejected: "cancelled",
    expired: "cancelled",

    completed: "completed",
    resolved: "completed",
    closed: "completed",
    ended: "completed",

    standby: "dormant",
    offline: "dormant",
    disconnected: "dormant",
    idle: "dormant",
    inactive: "dormant",
    draft: "dormant",
    archived: "dormant",
    ground: "dormant",
    undeclared: "dormant",
    unknown: "dormant",
    unverified: "dormant",
    id_unverified: "dormant",
    geometry_unverified: "dormant",
    none: "dormant",
};

const STATIC_CLASSIFICATION_STATUSES = new Set<string>([
    "cuc_a05",
    "cuc_tac_chien",
    "bo_tu_lenh_quan_khu",
    "bo_chqs_tinh",
    "provincial_police",
    "commune_police",
    "mnd_exempt",
    "mps_exempt",
    "urgent_rescue_exempt",
    "foreign_caa",
    "micro_under_250g",
    "light_250g_2kg",
    "medium_2kg_25kg",
    "heavy_25kg_150kg",
    "large_over_150kg",
    "international",
    "evtol_vertiport",
    "cargo_uas",
    "transport",
    "hospital",
    "general_aviation",
    "notam_d",
    "fdc",
    "certified",
    "airspace_or_single",
    "head_on",
    "converging",
    "overtaking",
]);

export function getStatusDotClass(status: StatusType, tone: "light" | "dark" = "light"): string {
    const normalized = (status || "").toLowerCase().replace(/[-\s]/g, "_");
    const channel: AviationStatusChannel = STATUS_CHANNEL_MAP[normalized] ?? "dormant";
    return CHANNEL_VISUALS[channel].dot[tone];
}

export function StatusBadge({
    status,
    label,
    showDot,
    tone = "light",
    className,
}: StatusBadgeProps) {
    const locale = useLocale() as AppLocale;
    const normalized = (status || "").toLowerCase().replace(/[-\s]/g, "_");
    const displayLabel =
        label !== undefined
            ? label
            : (translateStatusLabel(status, locale) ?? formatStatusFallback(status || "unknown"));

    const isStaticClassification = STATIC_CLASSIFICATION_STATUSES.has(normalized);
    if (isStaticClassification && showDot !== true) {
        return (
            <span
                data-led-state="static"
                className={cn(
                    "inline-flex items-center px-1.5 py-0.5 rounded text-[11px] font-medium font-sans leading-tight whitespace-nowrap border",
                    tone === "dark"
                        ? "bg-slate-800/80 border-slate-600/80 text-slate-200"
                        : "bg-[var(--color-surface-card)] border-[var(--color-border-default)] text-[var(--color-text-secondary)]",
                    className
                )}
            >
                {displayLabel}
            </span>
        );
    }

    const shouldShowDot = showDot ?? true;
    const channel: AviationStatusChannel = STATUS_CHANNEL_MAP[normalized] ?? "dormant";
    const visual = CHANNEL_VISUALS[channel];

    return (
        <span
            data-led-state={shouldShowDot ? "solid" : "none"}
            data-status-channel={channel}
            className={cn(
                "relative inline-flex items-center gap-1.5 p-0 text-[11px] font-bold font-sans uppercase leading-none whitespace-nowrap tracking-wide bg-transparent border-none",
                tone === "dark" ? "text-slate-100" : "text-[var(--color-text-primary)]",
                className
            )}
        >
            {shouldShowDot && (
                <span
                    aria-hidden="true"
                    className={cn(
                        "w-1.5 h-1.5 rounded-full shrink-0 inline-block",
                        visual.dot[tone]
                    )}
                />
            )}
            {displayLabel !== "" && <span className="leading-none">{displayLabel}</span>}
        </span>
    );
}
