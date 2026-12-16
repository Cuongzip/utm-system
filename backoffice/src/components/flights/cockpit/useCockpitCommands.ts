import { useState, useMemo, useEffect, useRef } from "react";
import { useTranslations } from "next-intl";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { toast } from "sonner";
import type { SelectOption } from "@/components/ui";
import {
    divertFlight,
    returnToHome,
    startFlight,
} from "@/generated/flight-ops/api/flights-flight-plans/flights-flight-plans";
import { sendCommand } from "@/generated/registry/api/drone-command-control/drone-command-control";
import type { DroneCommandPostVmCommandType } from "@/generated/registry/model";
import { QUERY_KEYS, useFlightCommands } from "@/hooks";
import { useAppLocale } from "@/i18n";
import { formatLocalizedMessage, localizeResponseAction } from "@/utils";
import type { GotoDraftTarget } from "../FlightDeckMapOverlay";
import {
    ACTIVE_FLIGHT_STATUSES,
    COMMAND_TYPE,
    CONTROLLABLE_FLIGHT_STATUSES,
    FLIGHT_STATUS,
    IN_PROGRESS_COMMAND_STATUSES,
    type CommandType,
    type Drone,
    type Flight,
    type Hub,
    type TelemetryRecord,
} from "@/types";
import {
    buildAirborneCommandButtons,
    buildDivertHubOptions,
    buildRtlCommandParameters,
    clampAdjustedAltitude,
    isContingencyActionResult,
    parseDivertParameters,
    validateAltitudeCommandInput,
    validateSpeedCommandInput,
    type AirborneCommandButton,
} from "./cockpitCommandHelpers";

export type { AirborneCommandButton };
export type VectorPopoverType = "alt" | "speed" | "goto" | "divert" | null;

export interface PendingConfirmState {
    title: string;
    description: string;
    confirmText: string;
    commandType: CommandType;
    parameters?: string;
}

interface UseCockpitCommandsParams {
    flight: Flight;
    drone: Drone | null;
    hubs: Hub[];
    telemetry: TelemetryRecord | null;
    gotoPickMode: boolean;
    onToggleGotoPickMode: (next: boolean) => void;
    gotoDraft: GotoDraftTarget | null;
    onChangeGotoDraft: (next: GotoDraftTarget | null) => void;
    activePopover: VectorPopoverType;
    onChangeActivePopover: (next: VectorPopoverType) => void;
}

export function useCockpitCommands({
    flight,
    drone,
    hubs,
    telemetry,
    gotoPickMode,
    onToggleGotoPickMode,
    gotoDraft,
    onChangeGotoDraft,
    activePopover,
    onChangeActivePopover,
}: UseCockpitCommandsParams) {
    const t = useTranslations("flights.deck");
    const tCtrl = useTranslations("controlCenter");
    const locale = useAppLocale();
    const queryClient = useQueryClient();

    const droneId = flight.droneId ?? null;
    const isControllableStatus = Boolean(
        flight.status && CONTROLLABLE_FLIGHT_STATUSES.includes(flight.status)
    );
    const isTerminal = Boolean(
        flight.status &&
        (flight.status === FLIGHT_STATUS.COMPLETED ||
            flight.status === FLIGHT_STATUS.EMERGENCY_LANDING ||
            flight.status === FLIGHT_STATUS.CANCELLED)
    );
    const isFlightActive = Boolean(flight.status && ACTIVE_FLIGHT_STATUSES.includes(flight.status));
    const isAuthorizedPreTakeoff = (flight.status ?? "").toLowerCase() === FLIGHT_STATUS.AUTHORIZED;
    const effectiveAltAgl = telemetry?.altitudeAgl ?? telemetry?.altitude;
    const isPhysicallyAirborne = Boolean(effectiveAltAgl != null && effectiveAltAgl > 1.5);
    const isAirborne = isFlightActive || isPhysicallyAirborne;
    const c2Enabled = Boolean(droneId) && isControllableStatus;
    const showPreTakeoffBar = c2Enabled && isAuthorizedPreTakeoff && !isPhysicallyAirborne;

    const [altitudeInput, setAltitudeInput] = useState<string>(() =>
        String(Math.round(flight.cruisingAltitudeM ?? 120))
    );
    const [speedInput, setSpeedInput] = useState<string>(() =>
        String(Math.round(drone?.cruiseSpeedMs ?? 15))
    );
    const [divertHubId, setDivertHubId] = useState<string>("");
    const [divertReason, setDivertReason] = useState<string>("");
    const [pendingConfirm, setPendingConfirm] = useState<PendingConfirmState | null>(null);

    const gotoCoordKey = gotoDraft
        ? `${gotoDraft.latitude.toFixed(6)}_${gotoDraft.longitude.toFixed(6)}`
        : "";
    const [prevGotoCoordKey, setPrevGotoCoordKey] = useState(gotoCoordKey);
    const [gotoAltInput, setGotoAltInput] = useState<string>(() =>
        gotoDraft ? String(gotoDraft.altitude) : ""
    );

    if (gotoCoordKey !== prevGotoCoordKey) {
        setPrevGotoCoordKey(gotoCoordKey);
        setGotoAltInput(gotoDraft ? String(gotoDraft.altitude) : "");
    }

    useEffect(() => {
        if (!activePopover) return;
        const onKeyDown = (e: KeyboardEvent) => {
            if (e.key === "Escape") {
                onChangeActivePopover(null);
                onToggleGotoPickMode(false);
            }
        };
        document.addEventListener("keydown", onKeyDown);
        return () => document.removeEventListener("keydown", onKeyDown);
    }, [activePopover, onChangeActivePopover, onToggleGotoPickMode]);

    const { data: flightCommands = [] } = useFlightCommands(flight.id, Boolean(flight.id));

    const activeCommandType = useMemo(() => {
        const running = flightCommands.find(
            (c) => c.status != null && IN_PROGRESS_COMMAND_STATUSES.includes(c.status.toLowerCase())
        );
        return running?.commandType ? running.commandType.toLowerCase() : null;
    }, [flightCommands]);

    const alternateHubOptions: SelectOption[] = useMemo(() => {
        if (activePopover !== "divert") return [];
        return buildDivertHubOptions(hubs, flight.arrivalHubId, telemetry, t("selectAlternateHub"));
    }, [activePopover, hubs, flight.arrivalHubId, telemetry, t]);

    const delayedRefreshTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
    useEffect(() => {
        return () => {
            if (delayedRefreshTimerRef.current) {
                clearTimeout(delayedRefreshTimerRef.current);
                delayedRefreshTimerRef.current = null;
            }
        };
    }, []);

    const invalidateAllAfterCommand = () => {
        queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flightCommands(flight.id) });
        if (droneId) queryClient.invalidateQueries({ queryKey: QUERY_KEYS.droneCommands(droneId) });
        queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flightDetail(flight.id) });
        queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flights });
        queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flightConformance(flight.id) });
        if (delayedRefreshTimerRef.current) clearTimeout(delayedRefreshTimerRef.current);
        delayedRefreshTimerRef.current = setTimeout(() => {
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flightDetail(flight.id) });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flightConformance(flight.id) });
        }, 650);
    };

    const sendCommandMutation = useMutation({
        mutationFn: async (vars: { commandType: CommandType; parameters?: string }) => {
            if (!droneId) throw new Error(tCtrl("disabledReasons.selectAircraft"));
            if (
                vars.commandType === COMMAND_TYPE.TAKEOFF &&
                (flight.status ?? "").toLowerCase() === FLIGHT_STATUS.AUTHORIZED
            ) {
                return startFlight(flight.id);
            }
            if (vars.commandType === COMMAND_TYPE.RTL) {
                return returnToHome(flight.id, { allowSafeFallback: true });
            }
            if (vars.commandType === COMMAND_TYPE.GOTO) {
                const divert = parseDivertParameters(vars.parameters);
                if (divert) return divertFlight(flight.id, divert);
            }
            return sendCommand(droneId, {
                commandType: vars.commandType.toLowerCase() as DroneCommandPostVmCommandType,
                flightId: flight.id,
                parameters: vars.parameters,
            });
        },
        onSuccess: (data, vars) => {
            if (isContingencyActionResult(data)) {
                queryClient.setQueryData(QUERY_KEYS.flightDetail(flight.id), data.flight);
                const localizedSummary = formatLocalizedMessage(data.summaryMessage, locale, {
                    fallbackText: data.summary,
                });
                const fellBackFromRth =
                    vars.commandType === COMMAND_TYPE.RTL && data.executedAction !== "rth";
                if (fellBackFromRth) toast.warning(localizedSummary);
                else toast.success(localizedSummary);
            } else {
                toast.success(
                    tCtrl("confirmDialogs.dispatchedToast", {
                        cmd: localizeResponseAction(vars.commandType, locale, true),
                    })
                );
            }
            setPendingConfirm(null);
            onToggleGotoPickMode(false);
            onChangeActivePopover(null);
            invalidateAllAfterCommand();
        },
        meta: { defaultErrorMessage: tCtrl("confirmDialogs.failedToast") },
    });

    const departureHub = useMemo(
        () => hubs.find((h) => h.id === flight.departureHubId) ?? null,
        [hubs, flight.departureHubId]
    );

    const airborneButtons = useMemo<AirborneCommandButton[]>(
        () =>
            buildAirborneCommandButtons({
                tCtrl,
                disabled: !c2Enabled || !isAirborne,
                rtlParameters: buildRtlCommandParameters(
                    departureHub,
                    effectiveAltAgl,
                    flight.cruisingAltitudeM
                ),
            }),
        [tCtrl, c2Enabled, isAirborne, departureHub, effectiveAltAgl, flight.cruisingAltitudeM]
    );

    const adjustAltitudeBy = (delta: number) => {
        const clamped = clampAdjustedAltitude(
            altitudeInput,
            delta,
            telemetry?.altitudeAgl ?? telemetry?.altitude ?? flight.cruisingAltitudeM ?? 120,
            drone?.maxAltitude ?? 400
        );
        setAltitudeInput(String(clamped));
    };

    const handleApplyAltitude = () => {
        const res = validateAltitudeCommandInput(altitudeInput, drone?.maxAltitude ?? 500);
        if (!res.ok) {
            toast.error(t("invalidAltitudeRange", { max: res.maxCeilingRounded }));
            return;
        }
        sendCommandMutation.mutate({
            commandType: COMMAND_TYPE.SET_ALTITUDE,
            parameters: JSON.stringify({ targetAltitude: res.roundedAltitudeM }),
        });
    };

    const handleApplySpeed = () => {
        const res = validateSpeedCommandInput(speedInput, drone?.maxSpeed ?? 30);
        if (!res.ok) {
            toast.error(t("invalidSpeedRange", { max: res.maxSpeedRounded }));
            return;
        }
        sendCommandMutation.mutate({
            commandType: COMMAND_TYPE.CONFIGURE,
            parameters: JSON.stringify({ targetSpeedMps: res.roundedSpeedMs }),
        });
    };

    const handleGotoAltInputChange = (raw: string) => {
        setGotoAltInput(raw);
        if (!gotoDraft) return;
        const v = Number.parseFloat(raw);
        if (Number.isFinite(v)) onChangeGotoDraft({ ...gotoDraft, altitude: v });
    };

    const handleDispatchGoto = () => {
        if (!gotoDraft) return;
        const res = validateAltitudeCommandInput(gotoAltInput, drone?.maxAltitude ?? 500);
        if (!res.ok) {
            toast.error(t("invalidAltitudeRange", { max: res.maxCeilingRounded }));
            return;
        }
        sendCommandMutation.mutate({
            commandType: COMMAND_TYPE.GOTO,
            parameters: JSON.stringify({
                latitude: gotoDraft.latitude,
                longitude: gotoDraft.longitude,
                altitude: res.roundedAltitudeM,
            }),
        });
    };

    const handleRequestDivert = () => {
        const targetHub = hubs.find((h) => h.id === divertHubId);
        if (
            targetHub?.location?.latitude === undefined ||
            targetHub.location.longitude === undefined
        ) {
            return;
        }
        const safeAlt = Math.max(40, Math.round(flight.cruisingAltitudeM ?? 80));
        setPendingConfirm({
            title: t("divertConfirmTitle"),
            description: t("divertConfirmDesc", {
                hub: targetHub.name || targetHub.code || targetHub.id,
            }),
            confirmText: t("divertBtn"),
            commandType: COMMAND_TYPE.GOTO,
            parameters: JSON.stringify({
                latitude: targetHub.location.latitude,
                longitude: targetHub.location.longitude,
                altitude: safeAlt,
                targetHubId: targetHub.id,
                reason: divertReason.trim() || undefined,
            }),
        });
    };

    const speedPreviewKmh = useMemo(() => {
        const v = Number.parseFloat(speedInput);
        return Number.isFinite(v) && v > 0 ? Math.round(v * 3.6) : null;
    }, [speedInput]);

    const toggleVectorPopover = (target: Exclude<VectorPopoverType, null>) => {
        const next = activePopover === target ? null : target;
        onChangeActivePopover(next);
        if (target === "goto" && next === "goto" && !gotoDraft) {
            onToggleGotoPickMode(true);
        } else if (next !== "goto" && gotoPickMode) {
            onToggleGotoPickMode(false);
        }
    };

    const isTakeoffPending =
        (sendCommandMutation.isPending &&
            sendCommandMutation.variables?.commandType === COMMAND_TYPE.TAKEOFF) ||
        activeCommandType === COMMAND_TYPE.TAKEOFF;

    return {
        isControllableStatus,
        isTerminal,
        isAirborne,
        c2Enabled,
        showPreTakeoffBar,
        altitudeInput,
        setAltitudeInput,
        speedInput,
        setSpeedInput,
        divertHubId,
        setDivertHubId,
        divertReason,
        setDivertReason,
        pendingConfirm,
        setPendingConfirm,
        gotoAltInput,
        handleGotoAltInputChange,
        activeCommandType,
        alternateHubOptions,
        sendCommandMutation,
        airborneButtons,
        adjustAltitudeBy,
        handleApplyAltitude,
        handleApplySpeed,
        handleDispatchGoto,
        handleRequestDivert,
        speedPreviewKmh,
        toggleVectorPopover,
        isTakeoffPending,
    };
}
