"use client";

import { useMemo, useState } from "react";
import { useTranslations } from "next-intl";
import {
    PlaneTakeoff,
    Play,
    CheckCircle2,
    AlertTriangle,
    ShieldCheck,
    FileSearch,
    Pencil,
    Eye,
    Radio,
    RotateCcw,
} from "lucide-react";
import {
    ChamferCard,
    ChamferButton,
    StatusBadge,
    ActionMenu,
    type ActionMenuItem,
    ConfirmDialog,
    Table,
    TableHeader,
    TableBody,
    TableRow,
    TableHead,
    TableCell,
    TableLoading,
    EmptyState,
    Pagination,
} from "@/components/ui";
import { usePagination } from "@/hooks";
import {
    ACTIVE_FLIGHT_STATUSES,
    EDITABLE_FLIGHT_STATUSES,
    DEFAULT_FLIGHT_STATUS,
    FLIGHT_STATUS,
    FLIGHT_AUTHORIZATION_STATUS,
    type Flight,
    type FlightStatus,
    type FlightAuthorizationStatus,
} from "@/types";
import { formatDateTime, formatHubName } from "@/utils";

interface FlightsTableProps {
    flights: Flight[];
    loading: boolean;
    canAuthorize: boolean;
    selectedFlightId?: string | null;
    hasFilters?: boolean;
    onClearFilters?: () => void;
    onSelectFlight: (flight: Flight) => void;
    onOpenDeck?: (flight: Flight) => void;
    onViewDossier?: (flight: Flight) => void;
    onOpenBriefing: (flight: Flight) => void;
    onAuthorizeFlight: (flight: Flight) => void;
    onStartFlight: (flight: Flight) => void;
    onCompleteFlight: (flight: Flight) => void;
    onAbortFlight: (flight: Flight) => void;
    onNewFlight: () => void;
    hubMap: Map<string, string>;
    droneMap: Map<string, string>;
}

const EMPTY_FLIGHTS: Flight[] = [];
const EMPTY_STRING_MAP = new Map<string, string>();
const EMPTY_ACTIONS: ActionMenuItem[] = [];

export function FlightsTable({
    flights = EMPTY_FLIGHTS,
    loading = false,
    canAuthorize,
    selectedFlightId,
    hasFilters = false,
    onClearFilters,
    onSelectFlight,
    onOpenDeck,
    onViewDossier,
    onOpenBriefing,
    onAuthorizeFlight,
    onStartFlight,
    onCompleteFlight,
    onAbortFlight,
    onNewFlight,
    hubMap = EMPTY_STRING_MAP,
    droneMap = EMPTY_STRING_MAP,
}: FlightsTableProps) {
    const t = useTranslations("flights");
    const [flightToAbort, setFlightToAbort] = useState<Flight | null>(null);
    const { currentPage, totalPages, totalItems, paginatedItems, setCurrentPage } =
        usePagination(flights);

    const actionsByFlightId = useMemo(() => {
        const map = new Map<string, ActionMenuItem[]>();
        for (const flight of paginatedItems) {
            const status: FlightStatus = flight.status ?? DEFAULT_FLIGHT_STATUS;
            const authStatus: FlightAuthorizationStatus =
                flight.authorizationStatus ?? FLIGHT_AUTHORIZATION_STATUS.PENDING;
            const isEditable = EDITABLE_FLIGHT_STATUSES.includes(status);
            const isAirborne = ACTIVE_FLIGHT_STATUSES.includes(status);
            const isPostFlight =
                status === FLIGHT_STATUS.COMPLETED ||
                status === FLIGHT_STATUS.EMERGENCY_LANDING ||
                status === FLIGHT_STATUS.CANCELLED;

            const primaryLabel = isAirborne
                ? t("actions.openDeck")
                : isPostFlight
                  ? t("actions.replayFlight")
                  : isEditable
                    ? t("actions.editPlan")
                    : t("actions.viewDetails");

            const primaryIcon = isAirborne ? (
                <Radio className="w-3.5 h-3.5 text-emerald-600" />
            ) : isPostFlight ? (
                <RotateCcw className="w-3.5 h-3.5 text-slate-500" />
            ) : isEditable ? (
                <Pencil className="w-3.5 h-3.5 text-slate-500" />
            ) : (
                <Eye className="w-3.5 h-3.5 text-slate-500" />
            );

            const items: ActionMenuItem[] = [
                {
                    label: primaryLabel,
                    icon: primaryIcon,
                    onClick: () => onSelectFlight(flight),
                },
                {
                    label: t("actions.briefing"),
                    icon: <FileSearch className="w-3.5 h-3.5 text-slate-500" />,
                    onClick: () => onOpenBriefing(flight),
                },
            ];

            if (isAirborne && onViewDossier) {
                items.push({
                    label: t("actions.viewDossier"),
                    icon: <Eye className="w-3.5 h-3.5 text-slate-500" />,
                    onClick: () => onViewDossier(flight),
                });
            }

            if (status === FLIGHT_STATUS.AUTHORIZED && onOpenDeck) {
                items.push({
                    label: t("actions.openDeck"),
                    icon: <Radio className="w-3.5 h-3.5 text-slate-500" />,
                    onClick: () => onOpenDeck(flight),
                });
            }

            if (
                canAuthorize &&
                (status === FLIGHT_STATUS.PLANNED || status === FLIGHT_STATUS.SCHEDULED) &&
                authStatus === FLIGHT_AUTHORIZATION_STATUS.PENDING
            ) {
                items.push({
                    label: t("actions.authorize"),
                    icon: <ShieldCheck className="w-3.5 h-3.5 text-slate-500" />,
                    onClick: () => onAuthorizeFlight(flight),
                });
            }

            if (status === FLIGHT_STATUS.AUTHORIZED) {
                items.push({
                    label: t("actions.start"),
                    icon: <Play className="w-3.5 h-3.5 text-slate-500" />,
                    onClick: () => onStartFlight(flight),
                });
            }

            if (isAirborne) {
                items.push({
                    label: t("actions.complete"),
                    icon: <CheckCircle2 className="w-3.5 h-3.5 text-slate-500" />,
                    onClick: () => onCompleteFlight(flight),
                });
                items.push({
                    label: t("actions.abort"),
                    icon: <AlertTriangle className="w-3.5 h-3.5" />,
                    danger: true,
                    onClick: () => setFlightToAbort(flight),
                });
            }

            map.set(flight.id, items);
        }
        return map;
    }, [
        paginatedItems,
        t,
        canAuthorize,
        onSelectFlight,
        onOpenBriefing,
        onViewDossier,
        onOpenDeck,
        onAuthorizeFlight,
        onStartFlight,
        onCompleteFlight,
    ]);

    return (
        <div className="flex flex-col gap-4 w-full">
            <ChamferCard size="lg" className="w-full">
                <div className="hidden lg:block">
                    <Table fixed={false}>
                        <TableHeader>
                            <TableRow>
                                <TableHead>{t("table.flightNumber")}</TableHead>
                                <TableHead>{t("table.drone")}</TableHead>
                                <TableHead>{t("table.departureHub")}</TableHead>
                                <TableHead>{t("table.arrivalHub")}</TableHead>
                                <TableHead>{t("table.status")}</TableHead>
                                <TableHead>{t("table.departure")}</TableHead>
                                <TableHead align="right">{t("table.actions")}</TableHead>
                            </TableRow>
                        </TableHeader>
                        <TableBody>
                            {loading ? (
                                <TableLoading colSpan={7} message={t("table.loading")} />
                            ) : flights.length === 0 ? (
                                <TableRow>
                                    <TableCell colSpan={7} className="py-10 text-center">
                                        <EmptyState
                                            as="h2"
                                            icon={PlaneTakeoff}
                                            title={
                                                hasFilters
                                                    ? t("empty.filteredTitle")
                                                    : t("empty.title")
                                            }
                                            description={
                                                hasFilters
                                                    ? t("empty.filteredDesc")
                                                    : t("empty.desc")
                                            }
                                            action={
                                                hasFilters && onClearFilters ? (
                                                    <ChamferButton
                                                        variant="outline"
                                                        size="sm"
                                                        onClick={onClearFilters}
                                                    >
                                                        {t("empty.clearFilters")}
                                                    </ChamferButton>
                                                ) : (
                                                    {
                                                        label: t("empty.newFlight"),
                                                        onClick: onNewFlight,
                                                    }
                                                )
                                            }
                                        />
                                    </TableCell>
                                </TableRow>
                            ) : (
                                paginatedItems.map((flight) => {
                                    const isSelected = selectedFlightId === flight.id;
                                    const flightNum = flight.flightNumber || t("unnumbered");

                                    const droneName = flight.droneId
                                        ? droneMap.get(flight.droneId) || flight.droneId.slice(0, 8)
                                        : "--";

                                    const depName = formatHubName(
                                        undefined,
                                        flight.departureHubId,
                                        hubMap
                                    );

                                    const arrName = formatHubName(
                                        undefined,
                                        flight.arrivalHubId,
                                        hubMap
                                    );

                                    const departureTime = flight.scheduledDeparture
                                        ? formatDateTime(flight.scheduledDeparture, "MMM dd, HH:mm")
                                        : "--";

                                    return (
                                        <TableRow
                                            key={flight.id}
                                            selected={isSelected}
                                            onClick={() => onSelectFlight(flight)}
                                        >
                                            <TableCell
                                                mono
                                                bold
                                                truncate
                                                className="min-w-[190px] max-w-[240px]"
                                                tooltip={flightNum}
                                            >
                                                <button
                                                    type="button"
                                                    onClick={(e) => {
                                                        e.stopPropagation();
                                                        onSelectFlight(flight);
                                                    }}
                                                    className="font-mono font-bold text-[var(--color-accent-hover)] hover:underline text-left truncate max-w-full block focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded"
                                                >
                                                    {flightNum}
                                                </button>
                                            </TableCell>
                                            <TableCell
                                                mono
                                                darkText
                                                truncate
                                                className="min-w-[150px] max-w-[195px]"
                                                tooltip={droneName}
                                            >
                                                {droneName}
                                            </TableCell>
                                            <TableCell
                                                muted
                                                truncate
                                                className="max-w-[210px]"
                                                tooltip={depName}
                                            >
                                                {depName}
                                            </TableCell>
                                            <TableCell
                                                muted
                                                truncate
                                                className="max-w-[210px]"
                                                tooltip={arrName}
                                            >
                                                {arrName}
                                            </TableCell>
                                            <TableCell>
                                                <StatusBadge
                                                    status={flight.status ?? DEFAULT_FLIGHT_STATUS}
                                                    showDot={true}
                                                />
                                            </TableCell>
                                            <TableCell mono darkText className="whitespace-nowrap">
                                                {departureTime}
                                            </TableCell>
                                            <TableCell
                                                align="right"
                                                onClick={(e) => e.stopPropagation()}
                                            >
                                                <ActionMenu
                                                    items={
                                                        actionsByFlightId.get(flight.id) ??
                                                        EMPTY_ACTIONS
                                                    }
                                                />
                                            </TableCell>
                                        </TableRow>
                                    );
                                })
                            )}
                        </TableBody>
                    </Table>
                </div>

                <div className="lg:hidden">
                    {loading ? (
                        <div className="p-4 text-xs text-[var(--color-text-muted)]">
                            {t("table.loading")}
                        </div>
                    ) : flights.length === 0 ? (
                        <div className="p-4">
                            <EmptyState
                                as="h2"
                                icon={PlaneTakeoff}
                                title={hasFilters ? t("empty.filteredTitle") : t("empty.title")}
                                description={hasFilters ? t("empty.filteredDesc") : t("empty.desc")}
                                action={
                                    hasFilters && onClearFilters ? (
                                        <ChamferButton
                                            variant="outline"
                                            size="sm"
                                            onClick={onClearFilters}
                                        >
                                            {t("empty.clearFilters")}
                                        </ChamferButton>
                                    ) : (
                                        {
                                            label: t("empty.newFlight"),
                                            onClick: onNewFlight,
                                        }
                                    )
                                }
                            />
                        </div>
                    ) : (
                        <div className="grid grid-cols-1 md:grid-cols-2 gap-px bg-[var(--color-border-subtle)]">
                            {paginatedItems.map((flight) => {
                                const flightNum = flight.flightNumber || t("unnumbered");
                                const droneName = flight.droneId
                                    ? droneMap.get(flight.droneId) || flight.droneId.slice(0, 8)
                                    : "--";
                                const depName = formatHubName(
                                    undefined,
                                    flight.departureHubId,
                                    hubMap
                                );
                                const arrName = formatHubName(
                                    undefined,
                                    flight.arrivalHubId,
                                    hubMap
                                );
                                const departureTime = flight.scheduledDeparture
                                    ? formatDateTime(flight.scheduledDeparture, "MMM dd, HH:mm")
                                    : "--";

                                return (
                                    <div
                                        key={flight.id}
                                        className="px-4 py-2.5 flex items-start justify-between gap-3 bg-white hover:bg-[var(--color-surface-base)] transition-colors"
                                    >
                                        <button
                                            type="button"
                                            onClick={() => onSelectFlight(flight)}
                                            className="min-w-0 flex-1 min-h-11 py-1 text-left space-y-1 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded group"
                                        >
                                            <div className="flex flex-wrap items-center gap-2">
                                                <span className="font-mono text-sm font-bold text-[var(--color-accent-hover)] group-hover:underline break-all">
                                                    {flightNum}
                                                </span>
                                                <StatusBadge
                                                    status={flight.status ?? DEFAULT_FLIGHT_STATUS}
                                                    showDot={true}
                                                />
                                            </div>
                                            <div className="text-xs text-[var(--color-text-secondary)] truncate">
                                                {depName} → {arrName}
                                            </div>
                                            <div className="flex flex-wrap items-center gap-x-3 gap-y-0.5 text-[11px] font-mono text-[var(--color-text-muted)]">
                                                <span>{droneName}</span>
                                                <span>{departureTime}</span>
                                            </div>
                                        </button>
                                        <div className="shrink-0">
                                            <ActionMenu
                                                items={
                                                    actionsByFlightId.get(flight.id) ??
                                                    EMPTY_ACTIONS
                                                }
                                            />
                                        </div>
                                    </div>
                                );
                            })}
                        </div>
                    )}
                </div>

                <Pagination
                    currentPage={currentPage}
                    totalPages={totalPages}
                    totalItems={totalItems}
                    onPageChange={setCurrentPage}
                    itemLabel={t("itemLabel")}
                />
            </ChamferCard>

            <ConfirmDialog
                isOpen={Boolean(flightToAbort)}
                onClose={() => setFlightToAbort(null)}
                onConfirm={() => {
                    if (flightToAbort) {
                        onAbortFlight(flightToAbort);
                        setFlightToAbort(null);
                    }
                }}
                title={t("abortDialog.title")}
                description={
                    <span>
                        {t("abortDialog.descBefore")}{" "}
                        <strong className="text-slate-900">
                            {flightToAbort?.flightNumber || flightToAbort?.id}
                        </strong>
                        {t("abortDialog.descAfter")}
                    </span>
                }
                confirmText={t("abortDialog.confirm")}
            />
        </div>
    );
}
