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
    ChamferButton,
    type ActionMenuItem,
    ConfirmDialog,
    DataTable,
    EmptyState,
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
import { buildFlightColumns, renderFlightMobileCard } from "./flightColumns";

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
                { label: primaryLabel, icon: primaryIcon, onClick: () => onSelectFlight(flight) },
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
                items.push(
                    {
                        label: t("actions.complete"),
                        icon: <CheckCircle2 className="w-3.5 h-3.5 text-slate-500" />,
                        onClick: () => onCompleteFlight(flight),
                    },
                    {
                        label: t("actions.abort"),
                        icon: <AlertTriangle className="w-3.5 h-3.5" />,
                        danger: true,
                        onClick: () => setFlightToAbort(flight),
                    }
                );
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

    const columnParams = { t, hubMap, droneMap, actionsByFlightId, onSelectFlight };
    const columns = buildFlightColumns(columnParams);

    const emptyState = (
        <EmptyState
            as="h2"
            icon={PlaneTakeoff}
            title={hasFilters ? t("empty.filteredTitle") : t("empty.title")}
            description={hasFilters ? t("empty.filteredDesc") : t("empty.desc")}
            action={
                hasFilters && onClearFilters ? (
                    <ChamferButton variant="outline" size="sm" onClick={onClearFilters}>
                        {t("empty.clearFilters")}
                    </ChamferButton>
                ) : (
                    { label: t("empty.newFlight"), onClick: onNewFlight }
                )
            }
        />
    );

    return (
        <div className="flex flex-col gap-4 w-full">
            <DataTable
                items={paginatedItems}
                columns={columns}
                getRowKey={(flight) => flight.id}
                loading={loading}
                loadingMessage={t("table.loading")}
                isRowSelected={(flight) => selectedFlightId === flight.id}
                onRowClick={onSelectFlight}
                emptyState={emptyState}
                renderMobileCard={(flight) => renderFlightMobileCard(flight, columnParams)}
                pagination={{
                    currentPage,
                    totalPages,
                    totalItems,
                    onPageChange: setCurrentPage,
                    itemLabel: t("itemLabel"),
                }}
            />

            <ConfirmDialog
                isOpen={Boolean(flightToAbort)}
                tone="danger"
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
