import type React from "react";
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
    BookOpen,
    Settings,
} from "lucide-react";
import type { Permissions } from "@/hooks";

export type SidebarTabId =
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
    | "guide"
    | "settings";

export type SectionKey = "operations" | "planningAssets" | "safetyWeather" | "platform";

export interface NavItemConfig {
    id: SidebarTabId;
    href: string;
    icon: React.ComponentType<{ className?: string }>;
    isVisible?: (permissions: Permissions) => boolean;
}

export interface NavSectionConfig {
    sectionKey: SectionKey;
    items: NavItemConfig[];
}

export const NAV_SECTIONS: NavSectionConfig[] = [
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
            { id: "guide", href: "/guide", icon: BookOpen },
            { id: "settings", href: "/dashboard/settings", icon: Settings },
        ],
    },
];
