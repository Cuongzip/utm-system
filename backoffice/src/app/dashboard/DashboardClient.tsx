"use client";

import { useMemo } from "react";
import { useTranslations } from "next-intl";
import { AlertTriangle, RefreshCw } from "lucide-react";
import {
    ChamferButton,
    ErrorState,
    PageHeader,
    StatusBadge,
    TacticalCallout,
} from "@/components/ui";
import { DashboardKpiStrip } from "@/components/dashboard/DashboardKpiStrip";
import { DashboardTacticalMap } from "@/components/dashboard/DashboardTacticalMap";
import { DashboardFlightLog } from "@/components/dashboard/DashboardFlightLog";
import { ActiveAlerts } from "@/components/control-center/ActiveAlerts";
import { useBffDashboardSnapshot, useLiveTelemetry } from "@/hooks";
import {
    ACTIVE_FLIGHT_STATUSES,
    ACTIVE_HUB_STATUS,
    ALERT_STATUS,
    type AirspaceZone,
    type AlertVm,
    type Conflict,
    type Drone,
    type Flight,
    type Hub,
} from "@/types";

const EMPTY_FLIGHTS: Flight[] = [];
const EMPTY_HUBS: Hub[] = [];
const EMPTY_DRONES: Drone[] = [];
const EMPTY_ALERTS: AlertVm[] = [];
const EMPTY_CONFLICTS: Conflict[] = [];
const EMPTY_ZONES: AirspaceZone[] = [];

export function DashboardClient() {
    const t = useTranslations("dashboard");
    const tc = useTranslations("common");
    const {
        data: snapshot,
        isLoading: isLoadingSnapshot,
        isError: isErrorSnapshot,
        refetch: refetchSnapshot,
        isFetching: isFetchingSnapshot,
    } = useBffDashboardSnapshot();

    const allFlights = snapshot?.flights ?? EMPTY_FLIGHTS;
    const hubs = snapshot?.hubs ?? EMPTY_HUBS;
    const drones = snapshot?.drones ?? EMPTY_DRONES;
    const activeAlerts = snapshot?.activeAlerts ?? EMPTY_ALERTS;
    const activeConflicts = snapshot?.activeConflicts ?? EMPTY_CONFLICTS;
    const zones = snapshot?.airspaceZones ?? EMPTY_ZONES;

    const snapshotActiveFlights = snapshot?.activeFlights;
    const snapshotOnlineHubs = snapshot?.summary?.onlineHubs;

    const activeFlights = useMemo(() => {
        if (snapshotActiveFlights) return snapshotActiveFlights;
        return allFlights.filter((f) => f.status && ACTIVE_FLIGHT_STATUSES.includes(f.status));
    }, [snapshotActiveFlights, allFlights]);

    const { telemetryMap, trailHistoryMap, isSocketConnected, activeTelemetryCount } =
        useLiveTelemetry(activeFlights);

    const onlineHubsCount = useMemo(() => {
        if (snapshotOnlineHubs !== undefined) return snapshotOnlineHubs;
        return hubs.filter((h) => (h.status ?? ACTIVE_HUB_STATUS) === ACTIVE_HUB_STATUS).length;
    }, [snapshotOnlineHubs, hubs]);

    const actionableAlertsCount = useMemo(() => {
        return activeAlerts.filter(
            (a) =>
                a.status !== ALERT_STATUS.RESOLVED &&
                a.status !== ALERT_STATUS.DISMISSED &&
                a.status !== ALERT_STATUS.ACKNOWLEDGED
        ).length;
    }, [activeAlerts]);

    const degradedSources = snapshot?.degradedSources ?? [];
    const degradedCount = degradedSources.length;

    const headerBadge = useMemo(() => {
        if (isLoadingSnapshot) {
            return { status: "syncing" as const, label: undefined };
        }
        if (isErrorSnapshot && !snapshot) {
            return { status: "offline" as const, label: undefined };
        }
        if (degradedCount > 0) {
            return { status: "degraded" as const, label: undefined };
        }
        if (activeTelemetryCount > 0) {
            return {
                status: "live" as const,
                label: t("liveWsCount", { count: activeTelemetryCount }),
            };
        }
        if (isSocketConnected) {
            return { status: "online" as const, label: undefined };
        }
        return { status: "standby" as const, label: undefined };
    }, [
        isLoadingSnapshot,
        isErrorSnapshot,
        snapshot,
        degradedCount,
        activeTelemetryCount,
        isSocketConnected,
        t,
    ]);

    const showAlertColumn = activeConflicts.length > 0 || actionableAlertsCount > 0;

    return (
        <div className="p-4 sm:p-6 lg:p-8 space-y-5 w-full shrink-0">
            <PageHeader
                title={t("title")}
                badges={<StatusBadge status={headerBadge.status} label={headerBadge.label} />}
            />

            {degradedCount > 0 && (
                <TacticalCallout
                    tone="warning"
                    icon={AlertTriangle}
                    title={t("degradedTitle")}
                    description={t("degradedDesc", { sources: degradedSources.join(", ") })}
                    rightSlot={
                        <ChamferButton
                            variant="outline"
                            size="xs"
                            clip="xs"
                            disabled={isFetchingSnapshot}
                            onClick={() => refetchSnapshot()}
                        >
                            <RefreshCw
                                className={`w-3 h-3 ${isFetchingSnapshot ? "animate-spin" : ""}`}
                                aria-hidden="true"
                            />
                            <span>{tc("retry")}</span>
                        </ChamferButton>
                    }
                />
            )}

            {isErrorSnapshot && !snapshot ? (
                <ErrorState
                    title={t("snapshotErrorTitle")}
                    description={t("snapshotErrorDesc")}
                    onRetry={() => refetchSnapshot()}
                />
            ) : (
                <>
                    <DashboardKpiStrip
                        activeFlightsCount={activeFlights.length}
                        hubsCount={onlineHubsCount}
                        totalHubsCount={hubs.length}
                        fleetCount={drones.length}
                        conflictsCount={activeConflicts.length}
                        activeTelemetryCount={activeTelemetryCount}
                        isLoading={isLoadingSnapshot}
                    />

                    <DashboardTacticalMap
                        activeFlights={activeFlights}
                        hubs={hubs}
                        airspaceZones={zones}
                        telemetryMap={telemetryMap}
                        trailHistoryMap={trailHistoryMap}
                    />

                    <div
                        className={
                            showAlertColumn
                                ? "grid grid-cols-1 lg:grid-cols-2 gap-5 w-full items-stretch"
                                : "w-full"
                        }
                    >
                        <DashboardFlightLog
                            flights={allFlights}
                            hubs={hubs}
                            isLoading={isLoadingSnapshot}
                            className="h-full"
                        />
                        {showAlertColumn && <ActiveAlerts fixedHeight={false} className="h-full" />}
                    </div>
                </>
            )}
        </div>
    );
}
