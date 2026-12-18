import React, { useId, useMemo, useRef, useState } from "react";
import { useTranslations } from "next-intl";
import { Check, ChevronDown, Search, X } from "lucide-react";
import { StatusBadge, Popover, PopoverContent, PopoverTrigger } from "@/components/ui";
import { isTelemetryFresh } from "@/hooks";
import { cn } from "@/lib";
import {
    ACTIVE_FLIGHT_STATUSES,
    DEFAULT_FLIGHT_STATUS,
    type Flight,
    type TelemetryRecord,
} from "@/types";

interface FlightSelectorPopoverProps {
    isOpen: boolean;
    onOpenChange: (open: boolean) => void;
    flight: Flight | null;
    flights: Flight[];
    droneRegMap?: Map<string, string>;
    selectedFlightId: string | null;
    onSelectFlight: (flightId: string) => void;
    telemetryMap: Record<string, TelemetryRecord>;
    hasAlert: boolean;
    droneRegistration: string;
    uavId: string;
}

export function FlightSelectorPopover({
    isOpen,
    onOpenChange,
    flight,
    flights = [],
    droneRegMap,
    selectedFlightId,
    onSelectFlight,
    telemetryMap = {},
    hasAlert = false,
    droneRegistration = "--",
    uavId = "STANDBY",
}: FlightSelectorPopoverProps) {
    const t = useTranslations("controlCenter");
    const tc = useTranslations("common");
    const listboxId = useId();
    const [query, setQuery] = useState("");
    const [highlightedIndex, setHighlightedIndex] = useState(0);
    const inputRef = useRef<HTMLInputElement>(null);
    const listRef = useRef<HTMLDivElement>(null);

    const activeId = flight?.id || selectedFlightId;
    const totalAirborneCount = useMemo(
        () =>
            flights.filter((item) => item.status && ACTIVE_FLIGHT_STATUSES.includes(item.status))
                .length,
        [flights]
    );

    const enrichedFlights = useMemo(() => {
        if (!isOpen) return [];
        return flights.map((item) => {
            const reg = item.droneId
                ? droneRegMap?.get(item.droneId) || t("assignedUav")
                : t("unassigned");
            const status = item.status ?? DEFAULT_FLIGHT_STATUS;
            const code = item.flightNumber || "Flight";
            const isAirborne = ACTIVE_FLIGHT_STATUSES.includes(status);
            const hasLive = isAirborne && isTelemetryFresh(telemetryMap[item.id]);
            return { item, reg, status, code, isAirborne, hasLive };
        });
    }, [isOpen, flights, droneRegMap, telemetryMap, t]);

    const filteredFlights = useMemo(() => {
        const q = query.trim().toLowerCase();
        if (!q) return enrichedFlights;
        return enrichedFlights.filter(
            ({ code, reg, status }) =>
                code.toLowerCase().includes(q) ||
                reg.toLowerCase().includes(q) ||
                status.replace(/_/g, " ").toLowerCase().includes(q)
        );
    }, [enrichedFlights, query]);

    const filteredAirborneCount = useMemo(
        () => filteredFlights.filter((f) => f.isAirborne).length,
        [filteredFlights]
    );
    const filteredStandbyCount = filteredFlights.length - filteredAirborneCount;
    const showGroupHeaders = filteredAirborneCount > 0 && filteredStandbyCount > 0;

    const safeHighlightIndex =
        filteredFlights.length === 0
            ? -1
            : Math.min(Math.max(0, highlightedIndex), filteredFlights.length - 1);

    const handleOpenChange = (nextOpen: boolean) => {
        if (nextOpen) {
            setQuery("");
            const idx = flights.findIndex((f) => f.id === activeId);
            setHighlightedIndex(idx >= 0 ? idx : 0);
        }
        onOpenChange(nextOpen);
    };

    const handleSelect = (id: string) => {
        onSelectFlight(id);
        onOpenChange(false);
        setQuery("");
    };

    const scrollItemIntoView = (idx: number) => {
        const container = listRef.current;
        if (!container) return;
        const el = container.querySelector<HTMLElement>(`[data-flight-opt="${idx}"]`);
        el?.scrollIntoView({ block: "nearest" });
    };

    const handleKeyDown = (e: React.KeyboardEvent) => {
        if (e.key === "ArrowDown") {
            e.preventDefault();
            if (filteredFlights.length === 0) return;
            const next = (safeHighlightIndex + 1) % filteredFlights.length;
            setHighlightedIndex(next);
            scrollItemIntoView(next);
        } else if (e.key === "ArrowUp") {
            e.preventDefault();
            if (filteredFlights.length === 0) return;
            const prev = (safeHighlightIndex - 1 + filteredFlights.length) % filteredFlights.length;
            setHighlightedIndex(prev);
            scrollItemIntoView(prev);
        } else if (e.key === "Enter") {
            e.preventDefault();
            if (safeHighlightIndex >= 0 && filteredFlights[safeHighlightIndex]) {
                handleSelect(filteredFlights[safeHighlightIndex].item.id);
            }
        } else if (e.key === "Escape") {
            e.preventDefault();
            onOpenChange(false);
        }
    };

    return (
        <Popover open={isOpen} onOpenChange={handleOpenChange}>
            <PopoverTrigger asChild>
                <button
                    type="button"
                    role="combobox"
                    aria-expanded={isOpen}
                    aria-controls={listboxId}
                    aria-label={t("selectActiveFlight")}
                    className="w-full min-h-11 min-w-0 max-w-full overflow-hidden rounded-[6px] border border-[var(--color-border-control)] bg-white hover:border-[var(--color-border-dark)] px-3 py-2 flex items-center justify-between gap-2 text-left transition-colors focus-visible:outline-none focus-visible:border-[var(--color-accent)] focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]"
                >
                    <div className="min-w-0 flex-1">
                        <div className="flex items-center justify-between gap-2 min-w-0">
                            <span className="text-xs font-bold font-mono text-slate-900 truncate">
                                {uavId}
                            </span>
                            {hasAlert ? (
                                <StatusBadge status="alert" label={t("lowBat")} />
                            ) : flight ? (
                                <StatusBadge
                                    status={flight.status ?? DEFAULT_FLIGHT_STATUS}
                                    className="shrink-0"
                                />
                            ) : null}
                        </div>
                        <div className="text-[11px] text-slate-500 font-mono truncate mt-0.5">
                            {flight
                                ? totalAirborneCount > 1
                                    ? `${droneRegistration} · ${t("airborneCountSuffix", { count: totalAirborneCount })}`
                                    : droneRegistration
                                : t("noActiveFlight")}
                        </div>
                    </div>
                    <ChevronDown
                        className={cn(
                            "h-3.5 w-3.5 text-slate-500 shrink-0 transition-transform duration-150",
                            isOpen && "rotate-180"
                        )}
                        aria-hidden="true"
                    />
                </button>
            </PopoverTrigger>
            <PopoverContent
                align="start"
                sideOffset={4}
                collisionPadding={12}
                onOpenAutoFocus={(e) => {
                    if (flights.length > 3) {
                        e.preventDefault();
                        requestAnimationFrame(() => inputRef.current?.focus());
                    }
                }}
                onKeyDown={handleKeyDown}
                onWheel={(e) => e.stopPropagation()}
                onTouchMove={(e) => e.stopPropagation()}
                className="z-[var(--z-popover)] min-w-[var(--radix-popover-trigger-width)] w-max max-w-[max(var(--radix-popover-trigger-width),min(380px,calc(100vw-1.5rem)))] p-0 overflow-hidden rounded-[6px] border border-slate-200 bg-white text-slate-800 shadow-xl flex flex-col focus:outline-none"
            >
                {flights.length > 3 && (
                    <div className="px-2.5 py-2 border-b border-[var(--color-border-subtle)] flex items-center gap-2 shrink-0 bg-[var(--color-surface-base)]/80">
                        <Search
                            className="w-3.5 h-3.5 text-[var(--color-text-muted)] shrink-0"
                            aria-hidden="true"
                        />
                        <input
                            ref={inputRef}
                            type="text"
                            value={query}
                            onChange={(e) => {
                                setQuery(e.target.value);
                                setHighlightedIndex(0);
                            }}
                            placeholder={t("filterFlightsPlaceholder")}
                            aria-label={t("filterFlightsPlaceholder")}
                            className="w-full rounded px-1 py-0.5 bg-transparent text-xs font-mono text-[var(--color-text-primary)] placeholder:text-[var(--color-text-muted)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]"
                        />
                        {query && (
                            <button
                                type="button"
                                onClick={() => {
                                    setQuery("");
                                    setHighlightedIndex(0);
                                    inputRef.current?.focus();
                                }}
                                aria-label={tc("clearSearch")}
                                className="text-[var(--color-text-muted)] hover:text-[var(--color-text-primary)] rounded p-0.5 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] shrink-0"
                            >
                                <X className="w-3.5 h-3.5" aria-hidden="true" />
                            </button>
                        )}
                    </div>
                )}

                <div
                    id={listboxId}
                    ref={listRef}
                    role="listbox"
                    className="max-h-64 overflow-y-auto overscroll-contain utm-scroll p-1 divide-y divide-slate-100"
                >
                    {filteredFlights.length === 0 ? (
                        <div className="px-3 py-5 text-center text-xs font-sans text-[var(--color-text-muted)]">
                            {flights.length === 0 ? t("noActiveFlights") : t("noMatchingFlights")}
                        </div>
                    ) : (
                        filteredFlights.map(
                            ({ item, reg, status, code, isAirborne, hasLive }, idx) => {
                                const isSelected = item.id === activeId;
                                const isHighlighted = idx === safeHighlightIndex;
                                const prevIsAirborne =
                                    idx > 0 ? filteredFlights[idx - 1]?.isAirborne : null;
                                const renderAirborneHeader =
                                    showGroupHeaders && idx === 0 && isAirborne;
                                const renderStandbyHeader =
                                    showGroupHeaders &&
                                    !isAirborne &&
                                    (idx === 0 || prevIsAirborne === true);

                                return (
                                    <React.Fragment key={item.id}>
                                        {renderAirborneHeader && (
                                            <div className="px-2.5 py-1.5 text-[11px] font-sans font-semibold text-[var(--color-text-muted)]">
                                                {t("groupAirborne", {
                                                    count: filteredAirborneCount,
                                                })}
                                            </div>
                                        )}
                                        {renderStandbyHeader && (
                                            <div className="px-2.5 py-1.5 text-[11px] font-sans font-semibold text-[var(--color-text-muted)]">
                                                {t("groupStandby", {
                                                    count: filteredStandbyCount,
                                                })}
                                            </div>
                                        )}
                                        <button
                                            type="button"
                                            role="option"
                                            aria-selected={isSelected}
                                            data-flight-opt={idx}
                                            onMouseEnter={() => setHighlightedIndex(idx)}
                                            onClick={() => handleSelect(item.id)}
                                            className={cn(
                                                "relative w-full flex items-center justify-between gap-3 py-2 pl-7 pr-2.5 rounded-[4px] text-left transition-colors cursor-pointer outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]",
                                                isHighlighted
                                                    ? "bg-slate-100 text-slate-900"
                                                    : "text-slate-700 hover:bg-slate-100"
                                            )}
                                        >
                                            <span className="absolute left-2 flex h-3.5 w-3.5 items-center justify-center">
                                                {isSelected && (
                                                    <Check
                                                        className="h-3.5 w-3.5 text-slate-800 stroke-[2.5]"
                                                        aria-hidden="true"
                                                    />
                                                )}
                                            </span>

                                            <div className="min-w-0 flex-1">
                                                <div
                                                    className={cn(
                                                        "text-xs font-mono truncate",
                                                        isSelected
                                                            ? "font-bold text-slate-900"
                                                            : "font-semibold text-slate-800"
                                                    )}
                                                >
                                                    {code}
                                                </div>
                                                <div className="text-[11px] font-mono text-slate-500 truncate">
                                                    {hasLive ? `${reg} · ${t("liveTag")}` : reg}
                                                </div>
                                            </div>

                                            <StatusBadge status={status} className="shrink-0" />
                                        </button>
                                    </React.Fragment>
                                );
                            }
                        )
                    )}
                </div>
            </PopoverContent>
        </Popover>
    );
}
