import { useState } from "react";
import { useTranslations } from "next-intl";
import { useRouter } from "next/navigation";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Play, Pause, Square, Loader2, Trash2 } from "lucide-react";
import { toast } from "sonner";
import { ChamferButton, ConfirmDialog } from "@/components/ui";
import {
    deleteSession,
    pauseSession,
    resumeSession,
    stopSession,
    updateTimeScale,
} from "@/generated/simulation/api/simulation/simulation";
import { QUERY_KEYS } from "@/hooks";
import { SIMULATION_STATUS, type SimulationSession } from "@/types";

interface SessionControlsPanelProps {
    session: SimulationSession;
    onRefresh: () => void;
}

const TIME_SCALE_OPTIONS = [1, 2, 5, 10] as const;

export function SessionControlsPanel({ session, onRefresh }: SessionControlsPanelProps) {
    const t = useTranslations("simulation.controls");
    const tTable = useTranslations("simulation.table");
    const tSim = useTranslations("simulation");
    const tCommon = useTranslations("common");
    const router = useRouter();
    const queryClient = useQueryClient();
    const sessionId = session.id;

    const [showDeleteConfirm, setShowDeleteConfirm] = useState(false);

    const normStatus = String(session.status || "").toLowerCase();
    const isRunning = normStatus === SIMULATION_STATUS.RUNNING;
    const isPaused = normStatus === SIMULATION_STATUS.PAUSED;
    const isStopped =
        normStatus === SIMULATION_STATUS.STOPPED || normStatus === SIMULATION_STATUS.COMPLETED;
    const currentTimeScale = session.timeScale ?? 1.0;

    const updateTimeScaleMutation = useMutation({
        mutationFn: (timeScale: number) => updateTimeScale(sessionId, { timeScale }),
        onSuccess: (updated) => {
            toast.success(t("timeScaleToast", { scale: updated.timeScale ?? 1 }));
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.simulationDetail(sessionId) });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.simulation });
            onRefresh();
        },
        meta: { defaultErrorMessage: t("timeScaleError") },
    });

    const pauseMutation = useMutation({
        mutationFn: () => pauseSession(sessionId),
        onSuccess: () => {
            toast.success(tSim("pausedToast"));
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.simulationDetail(sessionId) });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.simulation });
            onRefresh();
        },
        meta: { defaultErrorMessage: tSim("pauseError") },
    });

    const resumeMutation = useMutation({
        mutationFn: () => resumeSession(sessionId),
        onSuccess: () => {
            toast.success(tSim("resumedToast"));
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.simulationDetail(sessionId) });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.simulation });
            onRefresh();
        },
        meta: { defaultErrorMessage: tSim("resumeError") },
    });

    const stopMutation = useMutation({
        mutationFn: () => stopSession(sessionId),
        onSuccess: () => {
            toast.success(tSim("stoppedToast"));
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.simulationDetail(sessionId) });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.simulation });
            onRefresh();
        },
        meta: { defaultErrorMessage: tSim("stopError") },
    });

    const deleteMutation = useMutation({
        mutationFn: () => deleteSession(sessionId),
        onSuccess: () => {
            toast.success(t("deletedToast"));
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.simulation });
            router.push("/dashboard/simulation");
        },
        meta: { defaultErrorMessage: t("deleteError") },
    });

    return (
        <>
            <div className="flex flex-wrap items-center gap-2">
                <div
                    role="group"
                    aria-label={t("speedFactorAria")}
                    className="inline-flex items-center h-8 chamfer-border-xs [--chamfer-bg:var(--color-surface-panel)] p-0.5 gap-0.5"
                >
                    {TIME_SCALE_OPTIONS.map((scale) => {
                        const isSelected = Math.abs(currentTimeScale - scale) < 0.1;
                        const isPending =
                            updateTimeScaleMutation.isPending &&
                            updateTimeScaleMutation.variables === scale;

                        return (
                            <button
                                key={scale}
                                type="button"
                                disabled={!isRunning || updateTimeScaleMutation.isPending}
                                onClick={() => updateTimeScaleMutation.mutate(scale)}
                                className={`h-full px-2.5 text-xs font-mono font-bold chamfer-xs transition-colors flex items-center gap-1 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)] ${
                                    isSelected
                                        ? "bg-[var(--color-accent)] text-white"
                                        : "text-[var(--color-text-secondary)] hover:text-[var(--color-text-primary)] hover:bg-[var(--color-surface-card)] disabled:opacity-65 disabled:cursor-not-allowed"
                                }`}
                            >
                                {isPending && <Loader2 className="w-3 h-3 animate-spin" />}
                                <span>{scale}x</span>
                            </button>
                        );
                    })}
                </div>

                {isRunning && (
                    <ChamferButton
                        size="sm"
                        variant="dark"
                        clip="xs"
                        disabled={pauseMutation.isPending}
                        onClick={() => pauseMutation.mutate()}
                    >
                        {pauseMutation.isPending ? (
                            <Loader2 className="w-3.5 h-3.5 animate-spin" />
                        ) : (
                            <Pause className="w-3.5 h-3.5" />
                        )}
                        <span>{tTable("pause")}</span>
                    </ChamferButton>
                )}

                {isPaused && (
                    <ChamferButton
                        size="sm"
                        variant="dark"
                        clip="xs"
                        disabled={resumeMutation.isPending}
                        onClick={() => resumeMutation.mutate()}
                    >
                        {resumeMutation.isPending ? (
                            <Loader2 className="w-3.5 h-3.5 animate-spin" />
                        ) : (
                            <Play className="w-3.5 h-3.5" />
                        )}
                        <span>{tTable("resume")}</span>
                    </ChamferButton>
                )}

                {!isStopped && (
                    <ChamferButton
                        variant="outline"
                        size="sm"
                        clip="xs"
                        disabled={stopMutation.isPending}
                        onClick={() => stopMutation.mutate()}
                    >
                        {stopMutation.isPending ? (
                            <Loader2 className="w-3.5 h-3.5 animate-spin" />
                        ) : (
                            <Square className="w-3.5 h-3.5" />
                        )}
                        <span>{tTable("stop")}</span>
                    </ChamferButton>
                )}

                <ChamferButton
                    variant="outline"
                    size="sm"
                    clip="xs"
                    disabled={deleteMutation.isPending}
                    onClick={() => setShowDeleteConfirm(true)}
                    title={t("deleteTooltip")}
                >
                    {deleteMutation.isPending ? (
                        <Loader2 className="w-3.5 h-3.5 animate-spin" />
                    ) : (
                        <Trash2 className="w-3.5 h-3.5" />
                    )}
                    <span>{tCommon("delete")}</span>
                </ChamferButton>
            </div>

            <ConfirmDialog
                isOpen={showDeleteConfirm}
                tone="danger"
                onClose={() => setShowDeleteConfirm(false)}
                onConfirm={() => deleteMutation.mutate()}
                title={tTable("deleteTitle")}
                description={t("deleteConfirmDesc", {
                    tag: `SIM-${sessionId.slice(0, 8).toUpperCase()}`,
                })}
                confirmText={tTable("deleteConfirm")}
                loading={deleteMutation.isPending}
            />
        </>
    );
}
