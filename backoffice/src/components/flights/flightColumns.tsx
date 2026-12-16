import type { useTranslations } from "next-intl";
import {
    ActionMenu,
    StatusBadge,
    type ActionMenuItem,
    type DataTableColumn,
} from "@/components/ui";
import { DEFAULT_FLIGHT_STATUS, type Flight } from "@/types";
import { formatDateTime, formatHubName } from "@/utils";

const EMPTY_ACTIONS: ActionMenuItem[] = [];

type FlightsTranslator = ReturnType<typeof useTranslations<"flights">>;

export interface FlightColumnParams {
    t: FlightsTranslator;
    hubMap: Map<string, string>;
    droneMap: Map<string, string>;
    actionsByFlightId: Map<string, ActionMenuItem[]>;
    onSelectFlight: (flight: Flight) => void;
}

export function resolveFlightRowDisplay(
    flight: Flight,
    t: FlightsTranslator,
    hubMap: Map<string, string>,
    droneMap: Map<string, string>
) {
    return {
        flightNum: flight.flightNumber || t("unnumbered"),
        droneName: flight.droneId
            ? droneMap.get(flight.droneId) || flight.droneId.slice(0, 8)
            : "--",
        depName: formatHubName(undefined, flight.departureHubId, hubMap),
        arrName: formatHubName(undefined, flight.arrivalHubId, hubMap),
        departureTime: flight.scheduledDeparture
            ? formatDateTime(flight.scheduledDeparture, "MMM dd, HH:mm")
            : "--",
    };
}

export function buildFlightColumns({
    t,
    hubMap,
    droneMap,
    actionsByFlightId,
    onSelectFlight,
}: FlightColumnParams): DataTableColumn<Flight>[] {
    return [
        {
            id: "flightNumber",
            header: t("table.flightNumber"),
            mono: true,
            bold: true,
            truncate: true,
            cellClassName: "min-w-[190px] max-w-[240px]",
            tooltip: (flight) => flight.flightNumber || t("unnumbered"),
            render: (flight) => (
                <button
                    type="button"
                    onClick={(e) => {
                        e.stopPropagation();
                        onSelectFlight(flight);
                    }}
                    className="font-mono font-bold text-[var(--color-accent-hover)] hover:underline text-left truncate max-w-full block focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded"
                >
                    {flight.flightNumber || t("unnumbered")}
                </button>
            ),
        },
        {
            id: "drone",
            header: t("table.drone"),
            mono: true,
            darkText: true,
            truncate: true,
            cellClassName: "min-w-[150px] max-w-[195px]",
            tooltip: (flight) => resolveFlightRowDisplay(flight, t, hubMap, droneMap).droneName,
            render: (flight) => resolveFlightRowDisplay(flight, t, hubMap, droneMap).droneName,
        },
        {
            id: "departureHub",
            header: t("table.departureHub"),
            muted: true,
            truncate: true,
            cellClassName: "max-w-[210px]",
            tooltip: (flight) => formatHubName(undefined, flight.departureHubId, hubMap),
            render: (flight) => formatHubName(undefined, flight.departureHubId, hubMap),
        },
        {
            id: "arrivalHub",
            header: t("table.arrivalHub"),
            muted: true,
            truncate: true,
            cellClassName: "max-w-[210px]",
            tooltip: (flight) => formatHubName(undefined, flight.arrivalHubId, hubMap),
            render: (flight) => formatHubName(undefined, flight.arrivalHubId, hubMap),
        },
        {
            id: "status",
            header: t("table.status"),
            render: (flight) => (
                <StatusBadge status={flight.status ?? DEFAULT_FLIGHT_STATUS} showDot={true} />
            ),
        },
        {
            id: "departure",
            header: t("table.departure"),
            mono: true,
            darkText: true,
            cellClassName: "whitespace-nowrap",
            render: (flight) => resolveFlightRowDisplay(flight, t, hubMap, droneMap).departureTime,
        },
        {
            id: "actions",
            header: t("table.actions"),
            align: "right",
            stopPropagation: true,
            render: (flight) => (
                <ActionMenu items={actionsByFlightId.get(flight.id) ?? EMPTY_ACTIONS} />
            ),
        },
    ];
}

export function renderFlightMobileCard(flight: Flight, params: FlightColumnParams) {
    const { flightNum, droneName, depName, arrName, departureTime } = resolveFlightRowDisplay(
        flight,
        params.t,
        params.hubMap,
        params.droneMap
    );
    return (
        <div className="px-4 py-2.5 flex items-start justify-between gap-3 bg-white hover:bg-[var(--color-surface-base)] transition-colors">
            <button
                type="button"
                onClick={() => params.onSelectFlight(flight)}
                className="min-w-0 flex-1 min-h-11 py-1 text-left space-y-1 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded group"
            >
                <div className="flex flex-wrap items-center gap-2">
                    <span className="font-mono text-sm font-bold text-[var(--color-accent-hover)] group-hover:underline break-all">
                        {flightNum}
                    </span>
                    <StatusBadge status={flight.status ?? DEFAULT_FLIGHT_STATUS} showDot={true} />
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
                <ActionMenu items={params.actionsByFlightId.get(flight.id) ?? EMPTY_ACTIONS} />
            </div>
        </div>
    );
}
