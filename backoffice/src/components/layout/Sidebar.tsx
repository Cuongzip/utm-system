"use client";

import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { useTranslations } from "next-intl";
import Link from "next/link";
import Image from "next/image";
import { usePathname } from "next/navigation";
import {
    LayoutDashboard,
    Radar,
    Radio,
    Compass,
    PlaneTakeoff,
    Drone,
    Building2,
    Landmark,
    Shield,
    AlertOctagon,
    PlayCircle,
    Siren,
    Layers,
    CloudSun,
    Code2,
    Settings,
    Menu,
    X,
    Headset,
} from "lucide-react";

import {
    useConflictsActive,
    useEmergencyActiveIncidents,
    usePermissions,
    type Permissions,
} from "@/hooks";
import { CLOSED_INCIDENT_STATUSES } from "@/types";
import { AlertCenterTrigger } from "@/components/alerts";
import { AuthenticationInfo } from "./AuthenticationInfo";

const COPILOT_TOGGLE_EVENT = "utm:copilot-toggle";

type SidebarTabId =
    | "dashboard"
    | "controlCenter"
    | "connectivity"
    | "missions"
    | "flights"
    | "fleet"
    | "drones"
    | "hubs"
    | "organizations"
    | "airspace"
    | "weather"
    | "conflicts"
    | "simulation"
    | "emergency"
    | "developer"
    | "settings";

type SectionKey = "operations" | "planningAssets" | "safetyWeather" | "platform";

interface NavItemConfig {
    id: SidebarTabId;
    href: string;
    icon: React.ComponentType<{ className?: string }>;
    isVisible?: (permissions: Permissions) => boolean;
}

interface NavSectionConfig {
    sectionKey: SectionKey;
    items: NavItemConfig[];
}

const NAV_SECTIONS: NavSectionConfig[] = [
    {
        sectionKey: "operations",
        items: [
            { id: "dashboard", href: "/dashboard", icon: LayoutDashboard },
            { id: "controlCenter", href: "/dashboard/control-center", icon: Radar },
            { id: "connectivity", href: "/dashboard/connectivity", icon: Radio },
            { id: "simulation", href: "/dashboard/simulation", icon: PlayCircle },
        ],
    },
    {
        sectionKey: "planningAssets",
        items: [
            { id: "missions", href: "/dashboard/missions", icon: Compass },
            { id: "flights", href: "/dashboard/flights", icon: PlaneTakeoff },
            {
                id: "fleet",
                href: "/dashboard/fleet",
                icon: Layers,
                isVisible: (p) => p.canManageFleet,
            },
            { id: "drones", href: "/dashboard/drones", icon: Drone },
            { id: "hubs", href: "/dashboard/hubs", icon: Building2 },
            { id: "organizations", href: "/dashboard/organizations", icon: Landmark },
        ],
    },
    {
        sectionKey: "safetyWeather",
        items: [
            { id: "airspace", href: "/dashboard/airspace", icon: Shield },
            { id: "weather", href: "/dashboard/weather", icon: CloudSun },
            { id: "conflicts", href: "/dashboard/conflicts", icon: AlertOctagon },
            { id: "emergency", href: "/dashboard/emergency", icon: Siren },
        ],
    },
    {
        sectionKey: "platform",
        items: [
            {
                id: "developer",
                href: "/dashboard/developer",
                icon: Code2,
                isVisible: (p) => p.canManageApiKeys,
            },
            { id: "settings", href: "/dashboard/settings", icon: Settings },
        ],
    },
];

function formatNavCount(count: number): string {
    return count > 99 ? "99+" : String(count);
}

export function Sidebar() {
    const t = useTranslations("nav");
    const pathname = usePathname();
    const permissions = usePermissions();
    const { data: activeConflicts = [] } = useConflictsActive();
    const { data: activeIncidents = [] } = useEmergencyActiveIncidents();
    const [mobileOpen, setMobileOpen] = useState(false);
    const menuTriggerRef = useRef<HTMLButtonElement>(null);

    const conflictsCount = activeConflicts.length;
    const emergencyCount = useMemo(
        () =>
            activeIncidents.filter(
                (inc) => !inc.status || !CLOSED_INCIDENT_STATUSES.includes(inc.status)
            ).length,
        [activeIncidents]
    );

    const visibleSections = NAV_SECTIONS.map((section) => ({
        ...section,
        items: section.items.filter((item) => !item.isVisible || item.isVisible(permissions)),
    })).filter((section) => section.items.length > 0);

    const isImmersiveCockpit = /^\/dashboard\/flights\/[^/]+\/cockpit(?:\/|$)/.test(pathname);

    const closeMobileMenu = useCallback((restoreFocus = false) => {
        setMobileOpen(false);
        if (restoreFocus) {
            requestAnimationFrame(() => menuTriggerRef.current?.focus());
        }
    }, []);

    const toggleCopilot = useCallback(() => {
        window.dispatchEvent(new Event(COPILOT_TOGGLE_EVENT));
    }, []);

    useEffect(() => {
        if (!mobileOpen) return;
        const handleKeyDown = (e: KeyboardEvent) => {
            if (e.key === "Escape") {
                closeMobileMenu(true);
            }
        };
        document.addEventListener("keydown", handleKeyDown);
        return () => document.removeEventListener("keydown", handleKeyDown);
    }, [mobileOpen, closeMobileMenu]);

    if (isImmersiveCockpit) {
        return null;
    }

    return (
        <>
            <header className="lg:hidden h-14 px-3 bg-white border-b border-[var(--color-border-default)] flex items-center justify-between gap-2 shrink-0 z-30">
                <div className="flex items-center gap-2 min-w-0">
                    <button
                        ref={menuTriggerRef}
                        type="button"
                        onClick={() => setMobileOpen(true)}
                        aria-label={t("openMenu")}
                        aria-expanded={mobileOpen}
                        aria-controls="main-sidebar-nav"
                        className="group relative p-[1px] -ml-1 chamfer-xs bg-[var(--color-border-control)] hover:bg-[var(--color-border-dark)] transition-colors focus-visible:outline-none shrink-0"
                    >
                        <span className="min-h-11 px-2.5 chamfer-xs bg-white group-hover:bg-[var(--color-surface-card)] group-focus-visible:ring-2 group-focus-visible:ring-inset group-focus-visible:ring-[var(--color-accent)] text-[var(--color-text-primary)] transition-colors inline-flex items-center gap-1.5">
                            <Menu className="w-4 h-4 shrink-0" aria-hidden="true" />
                            <span className="text-xs font-semibold leading-none">
                                {t("menuLabel")}
                            </span>
                        </span>
                    </button>

                    <Link
                        href="/dashboard"
                        className="min-h-11 px-1.5 inline-flex items-center gap-2 rounded-md focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]"
                    >
                        <div className="w-7 h-7 chamfer-border-xs [--chamfer-border:var(--color-border-strong)] [--chamfer-bg:var(--color-surface-card)] flex items-center justify-center p-1 shrink-0">
                            <Image
                                src="/svg/utm-logo.svg"
                                alt="UTM Logo"
                                width={20}
                                height={20}
                                className="h-5 w-5 object-contain"
                                priority
                            />
                        </div>
                        <span className="text-sm font-bold tracking-widest text-[var(--color-text-primary)] leading-none">
                            UTM
                        </span>
                    </Link>
                </div>

                <div className="flex items-center gap-2 shrink-0">
                    <AlertCenterTrigger variant="icon" className="min-h-11 min-w-11" />
                    <button
                        type="button"
                        onClick={toggleCopilot}
                        aria-label={t("copilot")}
                        title={t("copilot")}
                        className="group relative p-[1px] chamfer-xs bg-[var(--color-border-control)] hover:bg-[var(--color-border-dark)] transition-colors focus-visible:outline-none shrink-0"
                    >
                        <span className="min-h-11 min-w-11 px-2.5 chamfer-xs bg-white group-hover:bg-[var(--color-surface-card)] group-focus-visible:ring-2 group-focus-visible:ring-inset group-focus-visible:ring-[var(--color-accent)] text-[var(--color-text-secondary)] group-hover:text-[var(--color-text-primary)] transition-colors inline-flex items-center justify-center gap-1.5">
                            <Headset className="w-4 h-4 shrink-0" aria-hidden="true" />
                            <span className="hidden sm:inline text-xs font-semibold">
                                {t("copilotShort")}
                            </span>
                        </span>
                    </button>
                </div>
            </header>

            {mobileOpen && (
                <div
                    className="lg:hidden fixed inset-0 bg-[#0F172A]/50 z-40"
                    onClick={() => closeMobileMenu(true)}
                    aria-hidden="true"
                />
            )}

            <nav
                id="main-sidebar-nav"
                aria-label={t("mainNavigation")}
                className={`fixed inset-y-0 left-0 z-50 w-64 lg:w-60 bg-white text-[var(--color-text-secondary)] flex flex-col shrink-0 border-r border-[var(--color-border-default)] h-full overflow-hidden transition-transform duration-200 lg:static lg:translate-x-0 lg:z-30 ${
                    mobileOpen ? "translate-x-0 shadow-2xl" : "-translate-x-full"
                }`}
            >
                <div className="h-16 flex items-center justify-between px-4 lg:px-5 border-b border-[var(--color-border-default)] shrink-0">
                    <Link
                        href="/dashboard"
                        onClick={() => closeMobileMenu(false)}
                        className="flex items-center gap-3 min-h-11 rounded-md focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]"
                    >
                        <div className="w-8 h-8 chamfer-border-xs [--chamfer-border:var(--color-border-strong)] [--chamfer-bg:var(--color-surface-card)] flex items-center justify-center p-1">
                            <Image
                                src="/svg/utm-logo.svg"
                                alt="UTM Logo"
                                width={24}
                                height={24}
                                className="h-6 w-6 object-contain"
                                priority
                            />
                        </div>
                        <span className="block text-sm font-bold tracking-widest text-[var(--color-text-primary)] leading-none">
                            UTM
                        </span>
                    </Link>

                    <button
                        type="button"
                        onClick={() => closeMobileMenu(true)}
                        aria-label={t("closeMenu")}
                        className="lg:hidden min-h-11 min-w-11 rounded-md text-[var(--color-text-secondary)] hover:text-[var(--color-text-primary)] hover:bg-[var(--color-surface-card)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] transition-colors inline-flex items-center justify-center"
                    >
                        <X className="w-5 h-5" aria-hidden="true" />
                    </button>
                </div>

                <div className="flex-1 min-h-0 overflow-y-auto utm-scroll px-3 pt-2.5 pb-6 lg:pt-3 lg:pb-4 space-y-2.5 lg:space-y-4 text-xs font-medium">
                    {visibleSections.map((section) => (
                        <div key={section.sectionKey} className="space-y-0.5">
                            <div className="px-3 pb-1 text-[11px] font-sans font-semibold tracking-wide text-[var(--color-text-muted)] select-none">
                                {t(`sections.${section.sectionKey}`)}
                            </div>
                            {section.items.map((item) => {
                                const Icon = item.icon;
                                const isActive =
                                    item.href === "/dashboard"
                                        ? pathname === "/dashboard"
                                        : pathname.startsWith(item.href);
                                const badgeCount =
                                    item.id === "conflicts"
                                        ? conflictsCount
                                        : item.id === "emergency"
                                          ? emergencyCount
                                          : 0;

                                return (
                                    <Link
                                        key={item.id}
                                        href={item.href}
                                        onClick={() => closeMobileMenu(false)}
                                        aria-current={isActive ? "page" : undefined}
                                        className={`group relative flex items-center justify-between gap-2 w-full px-3 min-h-[44px] lg:min-h-0 py-2.5 lg:py-1.5 rounded-md transition-colors text-left focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] ${
                                            isActive
                                                ? "text-[var(--color-accent-hover)] bg-[var(--color-accent-tint)] font-semibold ring-1 ring-inset ring-[var(--color-border-default)]"
                                                : "text-[var(--color-text-secondary)] hover:text-[var(--color-text-primary)] hover:bg-[var(--color-surface-card)]"
                                        }`}
                                    >
                                        <span className="flex items-center min-w-0">
                                            <Icon
                                                className={`h-4 w-4 mr-2.5 shrink-0 ${
                                                    isActive
                                                        ? "text-[var(--color-accent-active)]"
                                                        : "text-[var(--color-text-muted)] group-hover:text-[var(--color-text-primary)]"
                                                }`}
                                                aria-hidden="true"
                                            />
                                            <span className="truncate">
                                                {t(`items.${item.id}`)}
                                            </span>
                                        </span>

                                        {badgeCount > 0 && (
                                            <span
                                                className={`px-1.5 py-0.5 rounded-[4px] font-mono text-[11px] font-bold tabular-nums leading-tight shrink-0 transition-colors ${
                                                    isActive
                                                        ? "bg-[#0F172A] text-white"
                                                        : "bg-[#E2E8F0] text-[#334155]"
                                                }`}
                                            >
                                                {formatNavCount(badgeCount)}
                                            </span>
                                        )}
                                    </Link>
                                );
                            })}
                        </div>
                    ))}
                </div>

                <div className="hidden lg:flex flex-col gap-0.5 px-3 py-2 border-t border-[var(--color-border-subtle)] bg-white shrink-0">
                    <AlertCenterTrigger variant="docked" />
                    <button
                        type="button"
                        onClick={toggleCopilot}
                        aria-label={t("copilot")}
                        title={t("copilot")}
                        className="group relative flex items-center justify-between gap-2 w-full px-3 py-1.5 rounded-md text-xs font-medium text-[var(--color-text-secondary)] hover:text-[var(--color-text-primary)] hover:bg-[var(--color-surface-card)] transition-colors text-left focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]"
                    >
                        <span className="flex items-center min-w-0">
                            <Headset
                                className="h-4 w-4 mr-2.5 shrink-0 text-[var(--color-text-muted)] group-hover:text-[var(--color-text-primary)]"
                                aria-hidden="true"
                            />
                            <span className="truncate">{t("copilotShort")}</span>
                        </span>
                    </button>
                </div>

                <div className="shrink-0">
                    <AuthenticationInfo />
                </div>
            </nav>
        </>
    );
}
