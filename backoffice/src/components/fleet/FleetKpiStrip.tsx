import { useTranslations } from "next-intl";
import { CheckCircle2, Drone, PlaneTakeoff, Wrench } from "lucide-react";
import { KpiStrip, type KpiItem } from "@/components/ui";
import type { FleetOverview } from "@/types";

interface FleetKpiStripProps {
    overview?: FleetOverview;
    loading: boolean;
}

export function FleetKpiStrip({ overview, loading }: FleetKpiStripProps) {
    const t = useTranslations("fleet.kpi");
    const total = overview?.totalDrones ?? 0;
    const available = overview?.availableDrones ?? 0;
    const busy = overview?.busyDrones ?? 0;
    const charging = overview?.chargingDrones ?? 0;
    const maintenance = overview?.maintenanceDrones ?? 0;
    const offline = overview?.offlineDrones ?? 0;
    const nonOperational = charging + maintenance + offline;
    const hubCount = overview?.hubStatuses?.length ?? 0;

    const safeTotal = Math.max(total, 1);
    const availablePct = Math.round((available / safeTotal) * 100);
    const busyPct = Math.round((busy / safeTotal) * 100);
    const chargingPct = Math.round((charging / safeTotal) * 100);
    const otherPct = Math.max(0, 100 - availablePct - busyPct - chargingPct);

    const items: KpiItem[] = [
        {
            id: "total",
            label: t("totalDrones"),
            value: total,
            subValue: overview?.activeMissions
                ? t("activeMissions", { count: overview.activeMissions })
                : t("activeHubsSub", { count: hubCount }),
            icon: Drone,
        },
        {
            id: "available",
            label: t("available"),
            value: available,
            subValue: total > 0 ? t("pctReady", { pct: availablePct }) : "--",
            icon: CheckCircle2,
        },
        {
            id: "in-flight",
            label: t("inFlight"),
            value: busy,
            subValue: total > 0 ? t("pctActive", { pct: busyPct }) : "--",
            icon: PlaneTakeoff,
            tone: busy > 0 ? "accent" : "neutral",
        },
        {
            id: "charging-maint",
            label: t("chargingMaint"),
            value: nonOperational,
            subValue: t("chargeMaintOffSub", {
                charge: charging,
                maint: maintenance,
                off: offline,
            }),
            icon: Wrench,
        },
    ];

    const footerBar =
        !loading && total > 0 ? (
            <div className="px-4 py-2">
                <div className="h-1.5 w-full rounded-[2px] bg-slate-100 overflow-hidden flex">
                    <div
                        className="bg-[#047857] transition-[width] duration-300"
                        style={{ width: `${availablePct}%` }}
                        title={t("barAvailableTooltip", { pct: availablePct })}
                    />
                    <div
                        className="bg-[#0369A1] transition-[width] duration-300"
                        style={{ width: `${busyPct}%` }}
                        title={t("barInFlightTooltip", { pct: busyPct })}
                    />
                    <div
                        className="bg-slate-400 transition-[width] duration-300"
                        style={{ width: `${chargingPct}%` }}
                        title={t("barChargingTooltip", { pct: chargingPct })}
                    />
                    <div
                        className="bg-[#B45309] transition-[width] duration-300"
                        style={{ width: `${otherPct}%` }}
                        title={t("barMaintTooltip", { pct: otherPct })}
                    />
                </div>
            </div>
        ) : undefined;

    return <KpiStrip items={items} loading={loading} columns={4} footerBar={footerBar} />;
}
