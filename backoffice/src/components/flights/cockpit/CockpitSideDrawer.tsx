import { memo, useState, useMemo, useEffect } from "react";
import { useTranslations } from "next-intl";
import { Activity, ShieldAlert, Terminal, X } from "lucide-react";
import { AltitudeProfile } from "@/components/map";
import {
    useConflictsActive,
    useEmergencyActiveIncidents,
    useEntityCodeMap,
    useFlightCommands,
} from "@/hooks";
import { cn } from "@/lib";
import { computeLiveAltitudeProgress, type RouteDistanceNode } from "../routeProgressUtils";
import type { AirspaceZone, Flight, Hub, TelemetryRecord } from "@/types";
import { CockpitCommandLogPanel } from "./CockpitCommandLogPanel";
import { CockpitSafetyPanel, type OnboardDiagnosticFlag } from "./CockpitSafetyPanel";

type CockpitDrawerTab = "commands" | "safety" | "profile" | null;

const EMPTY_WAYPOINTS: NonNullable<Flight["waypoints"]> = [];
const NOOP = () => {};

interface CockpitSideDrawerProps {
    flight: Flight;
    hubs: Hub[];
    departureHub: Hub | null;
    arrivalHub: Hub | null;
    airspaceZones: AirspaceZone[];
    telemetry: TelemetryRecord | null;
    timeline: TelemetryRecord[];
    visibleTrail: TelemetryRecord[];
    routeDistanceNodes: RouteDistanceNode[];
}

export const CockpitSideDrawer = memo(function CockpitSideDrawer({
    flight,
    hubs,
    departureHub,
    arrivalHub,
    airspaceZones,
    telemetry,
    timeline,
    visibleTrail,
    routeDistanceNodes,
}: CockpitSideDrawerProps) {
    const t = useTranslations("flights.deck");
    const tc = useTranslations("common");
    const entityMap = useEntityCodeMap();

    const { data: flightCommands = [] } = useFlightCommands(flight.id, Boolean(flight.id));
    const { data: activeConflicts = [] } = useConflictsActive();
    const { data: activeIncidents = [] } = useEmergencyActiveIncidents();

    const hubCodeMap = useMemo(() => {
        const m = new Map<string, string>();
        for (const h of hubs) {
            if (h.id) m.set(h.id, h.code || h.name || h.id);
        }
        return m;
    }, [hubs]);

    const sortedCommands = useMemo(() => {
        return [...flightCommands].sort((a, b) => {
            const tA = Date.parse(a.issuedAt || a.createdOn || "") || 0;
            const tB = Date.parse(b.issuedAt || b.createdOn || "") || 0;
            return tB - tA;
        });
    }, [flightCommands]);

    const flightConflicts = useMemo(
        () =>
            activeConflicts.filter(
                (c) => c.primaryFlightId === flight.id || c.secondaryFlightId === flight.id
            ),
        [activeConflicts, flight.id]
    );

    const flightIncidents = useMemo(
        () =>
            activeIncidents.filter(
                (inc) =>
                    inc.flightId === flight.id ||
                    (!inc.flightId && Boolean(flight.droneId) && inc.droneId === flight.droneId)
            ),
        [activeIncidents, flight.id, flight.droneId]
    );

    const onboardFlags = useMemo<OnboardDiagnosticFlag[]>(() => {
        const errs = (telemetry?.errors ?? []).map((msg) => ({ level: "error" as const, msg }));
        const warns = (telemetry?.warnings ?? []).map((msg) => ({
            level: "warning" as const,
            msg,
        }));
        return [...errs, ...warns];
    }, [telemetry]);

    const safetyCount = flightConflicts.length + flightIncidents.length + onboardFlags.length;

    const [userSelection, setUserSelection] = useState<{
        flightId: string;
        tab: CockpitDrawerTab;
    } | null>(null);
    const [dismissedAutoFlightId, setDismissedAutoFlightId] = useState<string | null>(null);

    const openTab: CockpitDrawerTab =
        userSelection && userSelection.flightId === flight.id
            ? userSelection.tab
            : safetyCount > 0 && dismissedAutoFlightId !== flight.id
              ? "safety"
              : null;

    // Only run the 800-point route projection when the 4D Profile tab is actually visible.
    const liveAltitudeProgress = useMemo(
        () =>
            openTab === "profile"
                ? computeLiveAltitudeProgress(
                      telemetry,
                      timeline,
                      visibleTrail,
                      routeDistanceNodes,
                      false
                  )
                : null,
        [openTab, telemetry, timeline, visibleTrail, routeDistanceNodes]
    );

    const closePanel = () => {
        setDismissedAutoFlightId(flight.id);
        setUserSelection({ flightId: flight.id, tab: null });
    };

    useEffect(() => {
        if (openTab === null) return;
        const onKeyDown = (e: KeyboardEvent) => {
            if (e.key === "Escape") {
                setDismissedAutoFlightId(flight.id);
                setUserSelection({ flightId: flight.id, tab: null });
            }
        };
        document.addEventListener("keydown", onKeyDown);
        return () => document.removeEventListener("keydown", onKeyDown);
    }, [openTab, flight.id]);

    const toggleTab = (tab: Exclude<CockpitDrawerTab, null>) => {
        const nextTab = openTab === tab ? null : tab;
        if (nextTab === null) setDismissedAutoFlightId(flight.id);
        setUserSelection({ flightId: flight.id, tab: nextTab });
    };

    return (
        <div
            className={cn(
                "absolute top-14 right-3.5 flex flex-col items-end gap-2 max-w-[calc(100vw-1.75rem)] pointer-events-none",
                openTab !== null ? "z-[var(--z-map-panel)]" : "z-[var(--z-map-hud-active)]"
            )}
        >
            <div className="flex flex-wrap items-center justify-end gap-1.5 pointer-events-auto">
                <button
                    type="button"
                    aria-pressed={openTab === "commands"}
                    onClick={() => toggleTab("commands")}
                    className={cn(
                        "min-h-11 lg:min-h-0 lg:h-8 px-2.5 chamfer-xs border text-[11px] font-sans font-semibold inline-flex items-center gap-1.5 shadow-sm transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-slate-300",
                        openTab === "commands"
                            ? "bg-slate-200 border-slate-200 text-slate-950 font-bold"
                            : "bg-[#0B1220] border-[#64748B]/75 text-slate-200 hover:bg-slate-800 hover:text-white"
                    )}
                >
                    <Terminal className="w-3.5 h-3.5" aria-hidden="true" />
                    <span>
                        {t("drawerCommands")}{" "}
                        <span className="font-mono tabular-nums">({sortedCommands.length})</span>
                    </span>
                </button>

                <button
                    type="button"
                    aria-pressed={openTab === "safety"}
                    onClick={() => toggleTab("safety")}
                    className={cn(
                        "min-h-11 lg:min-h-0 lg:h-8 px-2.5 chamfer-xs border text-[11px] font-sans font-semibold inline-flex items-center gap-1.5 shadow-sm transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-slate-300",
                        openTab === "safety"
                            ? "bg-slate-200 border-slate-200 text-slate-950 font-bold"
                            : safetyCount > 0
                              ? "bg-red-950 border-red-500/80 text-red-100 hover:bg-red-900"
                              : "bg-[#0B1220] border-[#64748B]/75 text-slate-200 hover:bg-slate-800 hover:text-white"
                    )}
                >
                    <ShieldAlert className="w-3.5 h-3.5" aria-hidden="true" />
                    <span>{t("tabSafety")}</span>
                    {safetyCount > 0 && (
                        <span className="px-1.5 py-0.5 rounded-full bg-red-600 text-white font-mono tabular-nums text-[10px] font-bold leading-tight">
                            {safetyCount}
                        </span>
                    )}
                </button>

                <button
                    type="button"
                    aria-pressed={openTab === "profile"}
                    onClick={() => toggleTab("profile")}
                    className={cn(
                        "min-h-11 lg:min-h-0 lg:h-8 px-2.5 chamfer-xs border text-[11px] font-sans font-semibold inline-flex items-center gap-1.5 shadow-sm transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-slate-300",
                        openTab === "profile"
                            ? "bg-slate-200 border-slate-200 text-slate-950 font-bold"
                            : "bg-[#0B1220] border-[#64748B]/75 text-slate-200 hover:bg-slate-800 hover:text-white"
                    )}
                >
                    <Activity className="w-3.5 h-3.5" aria-hidden="true" />
                    <span>{t("drawerProfile4d")}</span>
                </button>
            </div>

            {openTab !== null && (
                <div className="w-[calc(100vw-1.75rem)] sm:w-[360px] max-h-[calc(100vh-14rem)] rounded-md border border-[#64748B]/75 bg-[#0B1220] text-slate-100 shadow-2xl overflow-hidden flex flex-col pointer-events-auto">
                    <div className="px-3 py-2 border-b border-slate-700/80 flex items-center justify-between">
                        <span className="font-sans text-[11px] font-bold uppercase tracking-wider text-slate-200">
                            {openTab === "commands"
                                ? t("flightCommandLog")
                                : openTab === "safety"
                                  ? t("tabSafety")
                                  : t("drawerProfile4d")}
                        </span>
                        <button
                            type="button"
                            onClick={closePanel}
                            aria-label={tc("close")}
                            className="min-h-11 min-w-11 lg:min-h-0 lg:min-w-0 lg:w-6 lg:h-6 rounded hover:bg-[var(--color-accent-hover)] inline-flex items-center justify-center text-slate-300 hover:text-white cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-slate-300"
                        >
                            <X className="w-3.5 h-3.5" aria-hidden="true" />
                        </button>
                    </div>

                    {openTab === "commands" && (
                        <CockpitCommandLogPanel
                            flight={flight}
                            sortedCommands={sortedCommands}
                            hubCodeMap={hubCodeMap}
                            entityMap={entityMap}
                        />
                    )}

                    {openTab === "safety" && (
                        <CockpitSafetyPanel
                            flight={flight}
                            flightIncidents={flightIncidents}
                            flightConflicts={flightConflicts}
                            onboardFlags={onboardFlags}
                            safetyCount={safetyCount}
                            entityMap={entityMap}
                        />
                    )}

                    {openTab === "profile" && (
                        <AltitudeProfile
                            waypoints={flight.waypoints ?? EMPTY_WAYPOINTS}
                            selectedWaypointId={null}
                            onWaypointClick={NOOP}
                            onPointClick={NOOP}
                            departureHub={departureHub}
                            arrivalHub={arrivalHub}
                            airspaceZones={airspaceZones}
                            liveProgress={liveAltitudeProgress}
                            cruisingAltitudeM={flight.cruisingAltitudeM}
                            tone="dark"
                            hideHeader
                        />
                    )}
                </div>
            )}
        </div>
    );
});
