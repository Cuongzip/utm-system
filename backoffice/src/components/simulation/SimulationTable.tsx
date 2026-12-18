import { useState, useMemo } from "react";
import { useLocale, useTranslations } from "next-intl";
import { useRouter } from "next/navigation";
import { PlayCircle, Pause, Play, Square, Trash2, Eye, AlertTriangle, Search } from "lucide-react";
import {
    type ActionMenuItem,
    ConfirmDialog,
    TableFilterBar,
    type SelectOption,
    DataTable,
    EmptyState,
} from "@/components/ui";
import { InjectScenarioModal } from "./InjectScenarioModal";
import { useFlightsAll, useDronesAll, usePagination } from "@/hooks";
import type { AppLocale } from "@/i18n";
import { createStatusOptions, compareCreatedDesc } from "@/utils";
import { SIMULATION_STATUS, SIMULATION_SESSION_STATUSES, type SimulationSession } from "@/types";
import { buildSimulationColumns, renderSimulationMobileCard } from "./simulationColumns";

interface SimulationTableProps {
    sessions: SimulationSession[];
    loading: boolean;
    onPauseSession: (id: string) => void;
    onResumeSession: (id: string) => void;
    onStopSession: (id: string) => void;
    onDeleteSession: (id: string) => void;
    onRefresh: () => void;
}

export function SimulationTable({
    sessions = [],
    loading = false,
    onPauseSession,
    onResumeSession,
    onStopSession,
    onDeleteSession,
    onRefresh,
}: SimulationTableProps) {
    const t = useTranslations("simulation.table");
    const tCommon = useTranslations("common");
    const locale = useLocale() as AppLocale;
    const router = useRouter();
    const { data: flights = [] } = useFlightsAll();
    const { data: drones = [] } = useDronesAll();
    const [searchQuery, setSearchQuery] = useState("");
    const [statusFilter, setStatusFilter] = useState("all");
    const [sessionToDelete, setSessionToDelete] = useState<SimulationSession | null>(null);
    const [sessionForInject, setSessionForInject] = useState<SimulationSession | null>(null);

    const statusOptions: SelectOption[] = useMemo(
        () => createStatusOptions(SIMULATION_SESSION_STATUSES, undefined, undefined, locale),
        [locale]
    );

    const flightMap = useMemo(
        () => new Map(flights.filter((f) => f.id).map((f) => [f.id, f])),
        [flights]
    );

    const droneMap = useMemo(
        () =>
            new Map(
                drones
                    .filter((d) => d.id)
                    .map((d) => [d.id, d.registrationNumber || d.model || d.id])
            ),
        [drones]
    );

    const filteredSessions = useMemo(() => {
        const q = searchQuery.trim().toLowerCase();
        return [...sessions]
            .filter((s) => {
                if (statusFilter !== "all") {
                    const norm = String(s.status || "").toLowerCase();
                    if (norm !== statusFilter.toLowerCase()) return false;
                }
                if (!q) return true;
                const flight = s.flightId ? flightMap.get(s.flightId) : undefined;
                const flightNum = flight?.flightNumber || s.flightId || "";
                const effectiveDroneId = s.droneId || flight?.droneId;
                const droneReg = effectiveDroneId ? droneMap.get(effectiveDroneId) || "" : "";
                return (
                    s.id.toLowerCase().includes(q) ||
                    flightNum.toLowerCase().includes(q) ||
                    droneReg.toLowerCase().includes(q)
                );
            })
            .sort(compareCreatedDesc);
    }, [sessions, statusFilter, searchQuery, flightMap, droneMap]);

    const hasActiveFilters = searchQuery.trim() !== "" || statusFilter !== "all";
    const clearFilters = () => {
        setSearchQuery("");
        setStatusFilter("all");
    };

    const { currentPage, totalPages, totalItems, paginatedItems, setCurrentPage } =
        usePagination(filteredSessions);

    const getActions = (session: SimulationSession): ActionMenuItem[] => {
        const items: ActionMenuItem[] = [
            {
                label: t("viewDetails"),
                icon: <Eye className="w-3.5 h-3.5 text-slate-600" />,
                onClick: () => router.push(`/dashboard/simulation/${session.id}`),
            },
        ];
        const normStatus = String(session.status || "").toLowerCase();

        if (normStatus === SIMULATION_STATUS.RUNNING) {
            items.push(
                {
                    label: t("injectScenario"),
                    icon: <AlertTriangle className="w-3.5 h-3.5 text-slate-500" />,
                    onClick: () => setSessionForInject(session),
                },
                {
                    label: t("pause"),
                    icon: <Pause className="w-3.5 h-3.5 text-slate-500" />,
                    onClick: () => onPauseSession(session.id),
                },
                {
                    label: t("stop"),
                    icon: <Square className="w-3.5 h-3.5 text-slate-500" />,
                    onClick: () => onStopSession(session.id),
                }
            );
        } else if (normStatus === SIMULATION_STATUS.PAUSED) {
            items.push(
                {
                    label: t("resume"),
                    icon: <Play className="w-3.5 h-3.5 text-slate-500" />,
                    onClick: () => onResumeSession(session.id),
                },
                {
                    label: t("stop"),
                    icon: <Square className="w-3.5 h-3.5 text-slate-500" />,
                    onClick: () => onStopSession(session.id),
                }
            );
        }

        items.push({
            label: tCommon("delete"),
            icon: <Trash2 className="w-3.5 h-3.5" />,
            danger: true,
            onClick: () => setSessionToDelete(session),
        });
        return items;
    };

    const columns = buildSimulationColumns({ t, flightMap, droneMap, getActions });

    const emptyState = hasActiveFilters ? (
        <EmptyState
            icon={Search}
            title={t("emptyFilteredTitle")}
            description={t("emptyFilteredDesc")}
            action={{ label: t("clearFilters"), onClick: clearFilters, variant: "outline" }}
        />
    ) : (
        <EmptyState icon={PlayCircle} title={t("emptyTitle")} description={t("emptyDesc")} />
    );

    return (
        <div className="flex flex-col gap-4 w-full">
            <TableFilterBar
                searchPlaceholder={t("searchPlaceholder")}
                searchQuery={searchQuery}
                onSearchChange={(val) => {
                    setSearchQuery(val);
                    setCurrentPage(1);
                }}
                statusFilter={statusFilter}
                onStatusFilterChange={(val) => {
                    setStatusFilter(val);
                    setCurrentPage(1);
                }}
                statusOptions={statusOptions}
                onClearFilters={hasActiveFilters ? clearFilters : undefined}
                totalCount={sessions.length}
                filteredCount={filteredSessions.length}
                itemLabel={t("itemLabel")}
            />

            <DataTable
                items={paginatedItems}
                columns={columns}
                getRowKey={(s) => s.id}
                loading={loading}
                loadingMessage={t("loading")}
                mobileLayout="divide"
                rowClassName="cursor-pointer transition-colors"
                onRowClick={(session) => router.push(`/dashboard/simulation/${session.id}`)}
                emptyState={emptyState}
                renderMobileCard={(session) =>
                    renderSimulationMobileCard(session, { flightMap, droneMap, getActions })
                }
                pagination={{
                    currentPage,
                    totalPages,
                    totalItems,
                    onPageChange: setCurrentPage,
                    itemLabel: t("itemLabel"),
                }}
            />

            <ConfirmDialog
                isOpen={Boolean(sessionToDelete)}
                tone="danger"
                onClose={() => setSessionToDelete(null)}
                onConfirm={() => {
                    if (sessionToDelete) {
                        onDeleteSession(sessionToDelete.id);
                        setSessionToDelete(null);
                    }
                }}
                title={t("deleteTitle")}
                description={
                    <span>
                        {t("deleteDescPrefix")}
                        <strong className="text-slate-900 font-mono">
                            {sessionToDelete?.id
                                ? `SIM-${sessionToDelete.id.slice(0, 8).toUpperCase()}`
                                : ""}
                        </strong>
                        {t("deleteDescSuffix")}
                    </span>
                }
                confirmText={t("deleteConfirm")}
            />

            {sessionForInject && (
                <InjectScenarioModal
                    isOpen={Boolean(sessionForInject)}
                    sessionId={sessionForInject.id}
                    onClose={() => setSessionForInject(null)}
                    onSuccess={onRefresh}
                />
            )}
        </div>
    );
}
