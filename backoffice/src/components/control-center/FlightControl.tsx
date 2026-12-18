import { memo, useState, useMemo } from "react";
import { useTranslations } from "next-intl";
import {
    PlaneTakeoff,
    PlaneLanding,
    Home,
    Pause,
    CircleDot,
    Play,
    OctagonAlert,
    Loader2,
} from "lucide-react";
import { ChamferCard, ConfirmDialog } from "@/components/ui";
import {
    returnToHome,
    startFlight,
} from "@/generated/flight-ops/api/flights-flight-plans/flights-flight-plans";
import { sendCommand } from "@/generated/registry/api/drone-command-control/drone-command-control";
import type { DroneCommandPostVmCommandType } from "@/generated/registry/model";
import { QUERY_KEYS, useDroneCommands, useFlightCommands } from "@/hooks";
import { useAppLocale } from "@/i18n";
import { cn } from "@/lib";
import { formatLocalizedMessage, localizeResponseAction } from "@/utils";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { toast } from "sonner";
import {
    ACTIVE_FLIGHT_STATUSES,
    COMMAND_TYPE,
    FLIGHT_STATUS,
    IN_PROGRESS_COMMAND_STATUSES,
    type CommandType,
    type DroneCommand,
    type FlightContingencyActionResult,
    type FlightStatus,
} from "@/types";

const FLIGHT_CONTROL_COMMAND_TYPES = new Set<string>([
    COMMAND_TYPE.TAKEOFF,
    COMMAND_TYPE.LAND,
    COMMAND_TYPE.RTL,
    COMMAND_TYPE.PAUSE,
    COMMAND_TYPE.HOVER,
    COMMAND_TYPE.RESUME,
    COMMAND_TYPE.EMERGENCY_STOP,
]);

interface FlightControlProps {
    droneId?: string | null;
    flightId?: string | null;
    flightStatus?: FlightStatus | null;
    altitudeM?: number | null;
    hasLiveLink?: boolean;
    rtlParameters?: string;
}

interface CommandActionConfig {
    type: CommandType;
    label: string;
    icon: React.ComponentType<{ className?: string }>;
    parameters?: string;
    confirmTitle?: string;
    confirmDescription?: string;
    confirmText?: string;
}

export const FlightControl = memo(function FlightControl({
    droneId,
    flightId,
    flightStatus,
    altitudeM,
    hasLiveLink,
    rtlParameters,
}: FlightControlProps) {
    const t = useTranslations("controlCenter");
    const tc = useTranslations("common");
    const locale = useAppLocale();
    const queryClient = useQueryClient();
    const [pendingConfirm, setPendingConfirm] = useState<CommandActionConfig | null>(null);
    const { data: flightCommands } = useFlightCommands(flightId, Boolean(flightId));
    const { data: droneCommandList } = useDroneCommands(flightId ? null : droneId);

    const activeCommandType = useMemo(() => {
        const items: DroneCommand[] = flightId
            ? (flightCommands ?? [])
            : (droneCommandList?.items ?? []);
        if (items.length === 0) return null;

        const sorted = [...items].sort((a, b) => {
            const tA = Date.parse(a.issuedAt || a.createdOn || "") || 0;
            const tB = Date.parse(b.issuedAt || b.createdOn || "") || 0;
            return tB - tA;
        });

        const latestControlCmd = sorted.find(
            (cmd) =>
                cmd.commandType != null &&
                FLIGHT_CONTROL_COMMAND_TYPES.has(cmd.commandType.toLowerCase())
        );

        if (
            !latestControlCmd?.status ||
            !IN_PROGRESS_COMMAND_STATUSES.includes(latestControlCmd.status.toLowerCase())
        ) {
            return null;
        }
        return latestControlCmd.commandType ? latestControlCmd.commandType.toLowerCase() : null;
    }, [flightId, flightCommands, droneCommandList]);

    const gridCommands: CommandActionConfig[] = useMemo(
        () => [
            {
                type: COMMAND_TYPE.TAKEOFF,
                label: t("commands.tkof"),
                icon: PlaneTakeoff,
            },
            {
                type: COMMAND_TYPE.LAND,
                label: t("commands.land"),
                icon: PlaneLanding,
                confirmTitle: t("confirmDialogs.landTitle"),
                confirmDescription: t("confirmDialogs.landDesc"),
                confirmText: t("confirmDialogs.landBtn"),
            },
            {
                type: COMMAND_TYPE.RTL,
                label: t("commands.rth"),
                icon: Home,
                parameters: rtlParameters,
                confirmTitle: t("confirmDialogs.rthTitle"),
                confirmDescription: t("confirmDialogs.rthDesc"),
                confirmText: t("confirmDialogs.rthBtn"),
            },
            {
                type: COMMAND_TYPE.PAUSE,
                label: t("commands.pause"),
                icon: Pause,
            },
            {
                type: COMMAND_TYPE.HOVER,
                label: t("commands.hover"),
                icon: CircleDot,
            },
            {
                type: COMMAND_TYPE.RESUME,
                label: t("commands.resume"),
                icon: Play,
            },
        ],
        [t, rtlParameters]
    );

    const emergencyStopConfig: CommandActionConfig = useMemo(
        () => ({
            type: COMMAND_TYPE.EMERGENCY_STOP,
            label: t("commands.emergencyStop"),
            icon: OctagonAlert,
            confirmTitle: t("confirmDialogs.estopTitle"),
            confirmDescription: t("confirmDialogs.estopDesc"),
            confirmText: t("confirmDialogs.estopBtn"),
        }),
        [t]
    );

    const isContingencyResult = (value: unknown): value is FlightContingencyActionResult =>
        Boolean(
            value && typeof value === "object" && "executedAction" in value && "flight" in value
        );

    const sendCommandMutation = useMutation({
        mutationFn: async (vars: { commandType: CommandType; parameters?: string }) => {
            if (!droneId) {
                throw new Error(t("disabledReasons.selectAircraft"));
            }
            if (
                vars.commandType === COMMAND_TYPE.TAKEOFF &&
                flightId &&
                (flightStatus ?? "").toLowerCase() === FLIGHT_STATUS.AUTHORIZED
            ) {
                return startFlight(flightId);
            }
            if (vars.commandType === COMMAND_TYPE.RTL && flightId) {
                return returnToHome(flightId, { allowSafeFallback: true });
            }
            return sendCommand(droneId, {
                commandType: vars.commandType.toLowerCase() as DroneCommandPostVmCommandType,
                flightId: flightId || undefined,
                parameters: vars.parameters,
            });
        },
        onSuccess: (data, vars) => {
            if (isContingencyResult(data)) {
                if (flightId) {
                    queryClient.setQueryData(QUERY_KEYS.flightDetail(flightId), data.flight);
                }
                const localizedSummary = formatLocalizedMessage(data.summaryMessage, locale, {
                    fallbackText: data.summary,
                });
                if (vars.commandType === COMMAND_TYPE.RTL && data.executedAction !== "rth") {
                    toast.warning(localizedSummary);
                } else {
                    toast.success(localizedSummary);
                }
            } else {
                toast.success(
                    t("confirmDialogs.dispatchedToast", {
                        cmd: localizeResponseAction(vars.commandType, locale, true),
                    })
                );
            }
            setPendingConfirm(null);
            if (droneId) {
                queryClient.invalidateQueries({ queryKey: QUERY_KEYS.droneCommands(droneId) });
            }
            if (flightId) {
                queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flightCommands(flightId) });
                queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flightDetail(flightId) });
            }
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flights });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.dronesAll });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.bffDashboardSnapshot });
            setTimeout(() => {
                queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flights });
                if (flightId) {
                    queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flightDetail(flightId) });
                }
                queryClient.invalidateQueries({ queryKey: QUERY_KEYS.bffDashboardSnapshot });
            }, 700);
        },
        meta: { defaultErrorMessage: t("confirmDialogs.failedToast") },
    });

    const isAvailable = Boolean(droneId);
    const isPhysicallyAirborne = Boolean(altitudeM != null && altitudeM > 1.5);
    const isFlightActive = Boolean(flightStatus && ACTIVE_FLIGHT_STATUSES.includes(flightStatus));
    const isAirborne = isFlightActive || isPhysicallyAirborne;

    const getDisabledReason = (commandType: CommandType): string | null => {
        if (!isAvailable) return t("disabledReasons.selectAircraft");
        if (commandType === COMMAND_TYPE.TAKEOFF) {
            if (isPhysicallyAirborne) {
                return t("disabledReasons.alreadyAirborne");
            }
            if (
                flightStatus &&
                flightStatus !== FLIGHT_STATUS.AUTHORIZED &&
                flightStatus !== FLIGHT_STATUS.ACTIVE
            ) {
                return t("disabledReasons.notDeparted");
            }
            return null;
        }
        if (!isAirborne) {
            return t("disabledReasons.notDeparted");
        }
        return null;
    };

    const handleTriggerCommand = (action: CommandActionConfig) => {
        if (action.confirmTitle) {
            setPendingConfirm(action);
            return;
        }
        sendCommandMutation.mutate({
            commandType: action.type,
            parameters: action.parameters,
        });
    };

    const isEstopExecuting =
        sendCommandMutation.isPending &&
        sendCommandMutation.variables?.commandType === emergencyStopConfig.type;

    const statusIndicator = !isAvailable
        ? t("noTarget")
        : flightStatus === FLIGHT_STATUS.AUTHORIZED
          ? t("readyForTakeoff")
          : hasLiveLink === false
            ? t("linkStandby")
            : t("c2Armed");

    return (
        <>
            <ChamferCard size="lg" className="min-h-[272px] lg:h-[272px]">
                <div className="px-4 py-3 border-b border-[var(--color-border-subtle)] flex items-center justify-between gap-3 shrink-0">
                    <h2 className="text-xs font-sans font-bold text-[var(--color-text-primary)] tracking-wide uppercase truncate">
                        {t("flightControl")}
                    </h2>
                    <span className="text-[11px] font-mono font-semibold text-[var(--color-text-muted)] shrink-0">
                        {statusIndicator}
                    </span>
                </div>
                <div className="p-4 pt-3.5 flex flex-col justify-between flex-1 min-h-0">
                    <div className="grid grid-cols-3 gap-px bg-[var(--color-border-default)] border border-[var(--color-border-default)] rounded-md overflow-hidden">
                        {gridCommands.map((action) => {
                            const Icon = action.icon;
                            const isDispatching =
                                sendCommandMutation.isPending &&
                                sendCommandMutation.variables?.commandType === action.type;
                            const isCommandActive = activeCommandType === action.type;
                            const disabledReason = getDisabledReason(action.type);
                            const isDisabled =
                                Boolean(disabledReason) || sendCommandMutation.isPending;

                            return (
                                <button
                                    key={action.type}
                                    type="button"
                                    disabled={isDisabled}
                                    aria-pressed={isCommandActive}
                                    title={
                                        disabledReason ??
                                        t("disabledReasons.dispatchCmd", { label: action.label })
                                    }
                                    onClick={() => handleTriggerCommand(action)}
                                    className={cn(
                                        "h-[62px] px-1 flex flex-col items-center justify-center gap-1.5 transition-colors disabled:bg-slate-50 disabled:text-[var(--color-text-muted)] disabled:cursor-not-allowed focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]",
                                        isCommandActive
                                            ? "bg-[var(--color-accent)] text-white hover:bg-[var(--color-accent-hover)]"
                                            : "bg-[var(--color-surface-panel)] hover:bg-[var(--color-surface-card)] active:bg-slate-200/70 text-[var(--color-text-primary)] disabled:hover:bg-slate-50"
                                    )}
                                >
                                    {isDispatching || isCommandActive ? (
                                        <Loader2
                                            className={cn(
                                                "h-4 w-4 animate-spin",
                                                isCommandActive
                                                    ? "text-white"
                                                    : "text-[var(--color-text-secondary)]"
                                            )}
                                            aria-hidden="true"
                                        />
                                    ) : (
                                        <Icon
                                            className={cn(
                                                "h-4 w-4",
                                                isDisabled
                                                    ? "text-[var(--color-text-muted)]"
                                                    : "text-[var(--color-text-secondary)]"
                                            )}
                                            aria-hidden="true"
                                        />
                                    )}
                                    <span className="text-[11px] font-bold font-sans tracking-wide leading-tight truncate max-w-full">
                                        {action.label}
                                    </span>
                                </button>
                            );
                        })}
                    </div>

                    <button
                        type="button"
                        disabled={!isAvailable || sendCommandMutation.isPending}
                        onClick={() => handleTriggerCommand(emergencyStopConfig)}
                        className="chamfer-sm w-full min-h-11 lg:min-h-0 lg:h-9 mt-3 lg:mt-0 bg-red-600 hover:bg-red-700 text-white flex items-center justify-center gap-2 text-xs font-bold font-sans tracking-wider transition-colors cursor-pointer disabled:opacity-65 disabled:cursor-not-allowed focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-white"
                    >
                        {isEstopExecuting ? (
                            <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" />
                        ) : (
                            <OctagonAlert className="h-4 w-4" aria-hidden="true" />
                        )}
                        <span>{emergencyStopConfig.label}</span>
                    </button>
                </div>
            </ChamferCard>

            <ConfirmDialog
                isOpen={Boolean(pendingConfirm)}
                tone={
                    pendingConfirm?.type === COMMAND_TYPE.EMERGENCY_STOP ||
                    pendingConfirm?.type === COMMAND_TYPE.LAND ||
                    pendingConfirm?.type === COMMAND_TYPE.RTL
                        ? "danger"
                        : "default"
                }
                onClose={() => setPendingConfirm(null)}
                onConfirm={() => {
                    if (pendingConfirm) {
                        sendCommandMutation.mutate({
                            commandType: pendingConfirm.type,
                            parameters: pendingConfirm.parameters,
                        });
                    }
                }}
                title={pendingConfirm?.confirmTitle ?? t("confirmDialogs.defaultTitle")}
                description={pendingConfirm?.confirmDescription ?? ""}
                confirmText={pendingConfirm?.confirmText ?? tc("confirm")}
                loading={sendCommandMutation.isPending}
            />
        </>
    );
});
