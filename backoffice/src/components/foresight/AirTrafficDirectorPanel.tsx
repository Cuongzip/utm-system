import { memo, useEffect, useMemo, useState } from "react";
import { useTranslations } from "next-intl";
import { useMutation } from "@tanstack/react-query";
import { AlertTriangle } from "lucide-react";
import { ChamferCard, ConfirmDialog } from "@/components/ui";
import { useAppLocale } from "@/i18n";
import { formatLocalizedMessage } from "@/utils";
import {
    advise,
    applyResolution,
    simulateResolution,
} from "@/generated/safety/api/4d-foresight-deconfliction/4d-foresight-deconfliction";
import type {
    ForesightPredictedConflict,
    ForesightResolutionOption,
    ForesightPrediction,
} from "@/types";
import { AutoAtcControls } from "./AutoAtcControls";
import { DeconflictionAdvisorCard } from "./DeconflictionAdvisorCard";

interface AirTrafficDirectorPanelProps {
    conflict: ForesightPredictedConflict;
    horizonSec: number;
    autoResolveEnabled?: boolean;
    isUpdatingAutoResolve?: boolean;
    onToggleAutoResolve?: () => void;
    simulatedPrediction: ForesightPrediction | null;
    activePreviewIndex: number | null;
    onPreviewSimulated: (
        sim: ForesightPrediction,
        optionIndex: number,
        targetObjectId: string | null
    ) => void;
    onClearPreview: () => void;
    onAppliedResolution: (updated: ForesightPrediction) => void;
    onFocusCpa: () => void;
    onClose: () => void;
}

export const AirTrafficDirectorPanel = memo(function AirTrafficDirectorPanel({
    conflict,
    horizonSec,
    autoResolveEnabled = true,
    isUpdatingAutoResolve = false,
    onToggleAutoResolve,
    simulatedPrediction,
    activePreviewIndex,
    onPreviewSimulated,
    onClearPreview,
    onAppliedResolution,
    onFocusCpa,
    onClose,
}: AirTrafficDirectorPanelProps) {
    const t = useTranslations("foresight");
    const locale = useAppLocale();
    const [applyingIndex, setApplyingIndex] = useState<number | null>(null);
    const [previewingIndex, setPreviewingIndex] = useState<number | null>(null);
    const [pendingApply, setPendingApply] = useState<{
        option: ForesightResolutionOption;
        idx: number;
    } | null>(null);
    const [statusNoteState, setStatusNoteState] = useState<{
        conflictId: string | undefined;
        message: string;
    } | null>(null);
    const statusNote =
        statusNoteState !== null && statusNoteState.conflictId === conflict.id
            ? statusNoteState.message
            : null;

    const adviseMutation = useMutation({
        mutationFn: () => advise({ conflict }),
        meta: { defaultErrorMessage: t("director.adviseFailed") },
    });

    const simulateMutation = useMutation({
        mutationFn: ({ option }: { option: ForesightResolutionOption; idx: number }) =>
            simulateResolution({
                maneuvers: [
                    {
                        objectId: option.objectId ?? conflict.primary?.id,
                        kind: option.kind,
                        delaySec: option.delaySec,
                        altitudeDeltaM: option.altitudeDeltaM,
                        lateralOffsetM: option.lateralOffsetM,
                        targetSpeedMps: option.targetSpeedMps,
                    },
                ],
                horizon: horizonSec,
                step: 10,
            }),
        meta: { defaultErrorMessage: t("director.simulateFailed") },
        onMutate: ({ idx }) => {
            setPreviewingIndex(idx);
            setStatusNoteState(null);
        },
        onSuccess: (sim, { option, idx }) => {
            onPreviewSimulated(sim, idx, option.objectId ?? conflict.primary?.id ?? null);
        },
        onSettled: () => setPreviewingIndex(null),
    });

    const applyMutation = useMutation({
        mutationFn: ({ option }: { option: ForesightResolutionOption; idx: number }) =>
            applyResolution({
                maneuver: {
                    objectId: option.objectId ?? conflict.primary?.id,
                    kind: option.kind,
                    delaySec: option.delaySec,
                    altitudeDeltaM: option.altitudeDeltaM,
                    lateralOffsetM: option.lateralOffsetM,
                    targetSpeedMps: option.targetSpeedMps,
                },
                conflictId: conflict.id,
                horizon: horizonSec,
                step: 10,
            }),
        meta: { defaultErrorMessage: t("director.applyFailed") },
        onMutate: ({ idx }) => {
            setApplyingIndex(idx);
            setStatusNoteState(null);
        },
        onSuccess: (updated) => {
            const remaining = updated.predictedConflicts ?? [];
            onAppliedResolution(updated);
            if (remaining.length > 0) {
                const sep = Math.round(remaining[0]?.minSeparationM ?? 0);
                setStatusNoteState({
                    conflictId: conflict.id,
                    message: t("director.appliedRemainingNote", { sep }),
                });
            }
        },
        onSettled: () => setApplyingIndex(null),
    });

    const adviseTrigger = adviseMutation.mutate;
    useEffect(() => {
        adviseTrigger();
    }, [conflict.id, adviseTrigger]);

    useEffect(() => {
        const onKeyDown = (e: KeyboardEvent) => {
            if (e.key !== "Escape") return;
            if (
                pendingApply ||
                document.querySelector(
                    '[role="dialog"][data-state="open"], [role="alertdialog"][data-state="open"]'
                )
            ) {
                return;
            }
            onClose();
        };
        document.addEventListener("keydown", onKeyDown);
        return () => document.removeEventListener("keydown", onKeyDown);
    }, [pendingApply, onClose]);

    const advice = adviseMutation.data;
    const isMutating = simulateMutation.isPending || applyMutation.isPending;
    const primaryLabel = conflict.primary?.label || "UAV-1";
    const secondaryLabel = conflict.secondary?.label || "UAV-2";
    const previewRemainingCount = simulatedPrediction?.predictedConflicts?.length ?? 0;
    const isPreviewClear = Boolean(simulatedPrediction) && previewRemainingCount === 0;

    const orderedOptions = useMemo(
        () =>
            (advice?.options ?? [])
                .map((option, originalIndex) => ({ option, originalIndex }))
                .sort((a, b) => {
                    const aRec = advice?.recommendedIndex === a.originalIndex ? 0 : 1;
                    const bRec = advice?.recommendedIndex === b.originalIndex ? 0 : 1;
                    return aRec - bRec || a.originalIndex - b.originalIndex;
                }),
        [advice?.options, advice?.recommendedIndex]
    );
    const highlightedOriginalIdx =
        activePreviewIndex !== null ? activePreviewIndex : advice?.recommendedIndex;

    const pendingApplyAircraft = pendingApply
        ? pendingApply.option.objectId === conflict.secondary?.id
            ? secondaryLabel
            : primaryLabel
        : primaryLabel;
    const pendingApplyLabel = pendingApply
        ? formatLocalizedMessage(pendingApply.option.labelMessage, locale, {
              fallbackText: pendingApply.option.label,
          }) ||
          pendingApply.option.kind ||
          t("director.optionFallback", { index: pendingApply.idx + 1 })
        : "";

    return (
        <>
            <div
                role="region"
                aria-label={t("director.title")}
                className="absolute top-14 right-3 bottom-3 z-[var(--z-map-panel)] flex flex-col justify-start pointer-events-none max-w-[calc(100%-1.5rem)]"
            >
                <ChamferCard
                    size="sm"
                    className="pointer-events-auto w-[348px] max-w-full max-h-full bg-slate-500/80 p-[1px] drop-shadow-[0_12px_24px_rgba(15,23,42,0.38)]"
                    innerClassName="bg-[#1E293B]/96 text-slate-100 overflow-hidden"
                >
                    <AutoAtcControls
                        conflict={conflict}
                        primaryLabel={primaryLabel}
                        secondaryLabel={secondaryLabel}
                        autoResolveEnabled={autoResolveEnabled}
                        isUpdatingAutoResolve={isUpdatingAutoResolve}
                        onToggleAutoResolve={onToggleAutoResolve}
                        simulatedPrediction={simulatedPrediction}
                        activePreviewIndex={activePreviewIndex}
                        isPreviewClear={isPreviewClear}
                        previewRemainingCount={previewRemainingCount}
                        onClearPreview={onClearPreview}
                        onFocusCpa={onFocusCpa}
                        onClose={onClose}
                    />

                    <div className="overflow-y-auto utm-scroll-dark flex flex-col text-xs min-h-0">
                        <DeconflictionAdvisorCard
                            conflict={conflict}
                            primaryLabel={primaryLabel}
                            secondaryLabel={secondaryLabel}
                            advice={advice}
                            isAdvisePending={adviseMutation.isPending}
                            orderedOptions={orderedOptions}
                            simulatedPrediction={simulatedPrediction}
                            activePreviewIndex={activePreviewIndex}
                            isPreviewClear={isPreviewClear}
                            highlightedOriginalIdx={highlightedOriginalIdx}
                            previewingIndex={previewingIndex}
                            applyingIndex={applyingIndex}
                            isMutating={isMutating}
                            onRetryAdvise={() => adviseMutation.mutate()}
                            onClearPreview={onClearPreview}
                            onSimulateOption={(option, idx) =>
                                simulateMutation.mutate({ option, idx })
                            }
                            onApplyOption={(option, idx) => setPendingApply({ option, idx })}
                        />

                        {statusNote && (
                            <div className="p-3 border-t border-slate-700/80">
                                <div
                                    role="status"
                                    className="rounded-[4px] bg-[#0F172A]/70 border border-rose-400/45 px-2.5 py-1.5 text-[11px] text-rose-200 flex items-center gap-1.5"
                                >
                                    <AlertTriangle
                                        className="w-3.5 h-3.5 shrink-0 text-rose-300"
                                        aria-hidden="true"
                                    />
                                    <span>{statusNote}</span>
                                </div>
                            </div>
                        )}
                    </div>
                </ChamferCard>
            </div>

            <ConfirmDialog
                isOpen={Boolean(pendingApply)}
                tone="danger"
                onClose={() => setPendingApply(null)}
                onConfirm={() => {
                    if (!pendingApply) return;
                    const target = pendingApply;
                    setPendingApply(null);
                    applyMutation.mutate(target);
                }}
                title={t("director.confirmApplyTitle")}
                description={t("director.confirmApplyDesc", {
                    maneuver: pendingApplyLabel,
                    aircraft: pendingApplyAircraft,
                })}
                confirmText={t("director.confirmApplyBtn")}
                loading={applyMutation.isPending}
            />
        </>
    );
});
