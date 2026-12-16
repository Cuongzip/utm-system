"use client";

import React, { useMemo, useState } from "react";
import { useLocale, useTranslations } from "next-intl";
import { Compass, Check, AlertTriangle } from "lucide-react";
import {
    Modal,
    CustomSelect,
    FormInput,
    Skeleton,
    StatusBadge,
    TacticalCallout,
} from "@/components/ui";
import { isSeraRuleKey } from "@/types";
import { useConflictAdvice, useEntityCodeMap } from "@/hooks";
import { formatStatusFallback, type AppLocale } from "@/i18n";
import { formatLocalizedMessage, localizeServerText } from "@/utils";
import { validateSchema } from "@/utils/validation/validateSchema";
import { resolveConflictBody } from "@/generated/safety/zod/conflicts/conflicts";
import {
    RESOLUTION_STRATEGIES,
    RESOLUTION_STRATEGY,
    type Conflict,
    type ResolveConflictPayload,
    type ResolutionAdviceOption,
    type ResolutionStrategy,
} from "@/types";

interface ResolveConflictModalProps {
    isOpen: boolean;
    conflict: Conflict | null;
    onClose: () => void;
    onResolve: (id: string, payload: ResolveConflictPayload) => Promise<void> | void;
    isSubmitting: boolean;
}

function matchResolutionStrategy(raw?: string): ResolutionStrategy {
    if (!raw) return RESOLUTION_STRATEGY.ALTITUDE_CHANGE;
    const normalized = raw.toLowerCase();
    const matched = RESOLUTION_STRATEGIES.find((s) => s.toLowerCase() === normalized);
    return matched ?? RESOLUTION_STRATEGY.ALTITUDE_CHANGE;
}

interface ResolveConflictModalBodyProps {
    conflict: Conflict;
    onClose: () => void;
    onResolve: (id: string, payload: ResolveConflictPayload) => Promise<void> | void;
    isSubmitting: boolean;
}

function ResolveConflictModalBody({
    conflict,
    onClose,
    onResolve,
    isSubmitting,
}: ResolveConflictModalBodyProps) {
    const locale = useLocale() as AppLocale;
    const t = useTranslations("conflicts");
    const entityMap = useEntityCodeMap();
    const [strategy, setStrategy] = useState<ResolutionStrategy>(
        RESOLUTION_STRATEGY.ALTITUDE_CHANGE
    );
    const [notes, setNotes] = useState("");
    const [targetAltitudeM, setTargetAltitudeM] = useState<string>("");
    const [targetSpeed, setTargetSpeed] = useState<string>("");
    const [selectedAdviceRank, setSelectedAdviceRank] = useState<number | null>(null);
    const [selectedRecommendedActions, setSelectedRecommendedActions] = useState<Record<
        string,
        unknown
    > | null>(null);

    const strategyOptions = useMemo(
        () =>
            RESOLUTION_STRATEGIES.map((s) => ({
                value: s,
                label: t.has(`strategies.${s}`) ? t(`strategies.${s}`) : formatStatusFallback(s),
            })),
        [t]
    );

    const formatStrategyLabel = (raw?: string) => {
        if (!raw) return "";
        const normalized = raw.toLowerCase();
        const knownKeys = [
            "hover",
            "reroute",
            "divert_altitude",
            "return_to_base",
            "speed_adjustment",
            "altitude_change",
            "hold",
            "auto_cleared",
        ] as const;
        if ((knownKeys as readonly string[]).includes(normalized)) {
            return t(`strategies.${normalized as (typeof knownKeys)[number]}`);
        }
        return formatStatusFallback(raw);
    };

    const { data: advice, isLoading: adviceLoading } = useConflictAdvice(
        conflict.id,
        Boolean(conflict.id)
    );

    const isAltitudeStrategy =
        strategy === RESOLUTION_STRATEGY.ALTITUDE_CHANGE ||
        strategy === RESOLUTION_STRATEGY.DIVERT_ALTITUDE;
    const isSpeedStrategy = strategy === RESOLUTION_STRATEGY.SPEED_ADJUSTMENT;

    const applyAdviceOption = (option: ResolutionAdviceOption) => {
        const mappedStrategy = matchResolutionStrategy(option.strategy);
        setStrategy(mappedStrategy);
        setSelectedAdviceRank(option.rank);
        setNotes(
            option.rationaleMessage || option.rationale
                ? formatLocalizedMessage(option.rationaleMessage, locale, {
                      entityMap,
                      fallbackText: option.rationale,
                  })
                : ""
        );

        const actions = option.recommendedActions || {};
        setSelectedRecommendedActions(actions);
        const altCandidate =
            actions.targetAltitude ??
            actions.targetAltitudeM ??
            actions.altitudeM ??
            actions.newAltitudeM;
        setTargetAltitudeM(altCandidate != null ? String(altCandidate) : "");

        const speedCandidate = actions.targetSpeed ?? actions.speedMs ?? actions.targetSpeedMs;
        setTargetSpeed(speedCandidate != null ? String(speedCandidate) : "");
    };

    const handleSubmit = async (e: React.FormEvent<HTMLFormElement>) => {
        e.preventDefault();

        const resolvedTargetFlightId =
            (selectedRecommendedActions?.targetFlightId as string | undefined) ??
            advice?.giveWayFlightId ??
            conflict.giveWayFlightId ??
            undefined;

        const actions: Record<string, unknown> = {
            ...(selectedRecommendedActions ?? {}),
            ...(resolvedTargetFlightId ? { targetFlightId: resolvedTargetFlightId } : {}),
            notes: notes.trim() || undefined,
            appliedAt: new Date().toISOString(),
        };

        if (isAltitudeStrategy && targetAltitudeM !== "") {
            const numericAlt = Number(targetAltitudeM);
            actions.targetAltitude = numericAlt;
            actions.targetAltitudeM = numericAlt;
        }

        if (isSpeedStrategy && targetSpeed !== "") {
            actions.targetSpeed = Number(targetSpeed);
        }

        const validation = validateSchema<ResolveConflictPayload>(resolveConflictBody, {
            strategy,
            actions,
        });
        if (!validation.success) return;

        await onResolve(conflict.id, validation.data);
    };

    const conflictTitle =
        conflict.conflictType && t.has(`types.${conflict.conflictType}`)
            ? t(`types.${conflict.conflictType}`)
            : conflict.conflictType
              ? formatStatusFallback(conflict.conflictType)
              : t("fallbackType");

    const adviceOptions = advice?.options
        ? [...advice.options].sort((a, b) => a.rank - b.rank)
        : [];

    return (
        <Modal
            isOpen
            onClose={onClose}
            title={t("modal.title")}
            maxWidth="520px"
            onSubmit={handleSubmit}
            loading={isSubmitting}
            submitText={t("modal.submitText")}
            loadingText={t("modal.loadingText")}
        >
            <TacticalCallout
                tone="warning"
                icon={AlertTriangle}
                title={conflictTitle}
                description={
                    conflict.description
                        ? localizeServerText(conflict.description, locale, {
                              entityMap,
                              data: conflict.data,
                          })
                        : undefined
                }
                rightSlot={
                    <span className="text-[11px] font-mono text-[var(--color-text-muted)] uppercase">
                        CNF-{conflict.id.slice(0, 6).toUpperCase()}
                    </span>
                }
            />

            {(adviceLoading || adviceOptions.length > 0) && (
                <div className="space-y-2">
                    <div className="flex items-center justify-between gap-2">
                        <div className="flex items-center gap-1.5 font-sans text-[11px] font-bold uppercase tracking-wider text-slate-800">
                            <Compass className="w-3.5 h-3.5 text-slate-600" />
                            <span>{t("modal.advisorTitle")}</span>
                            {advice && (
                                <span
                                    className={`px-1.5 py-0.5 rounded text-[10px] font-sans font-bold tracking-wide ${
                                        advice.source === "ai"
                                            ? "bg-[var(--color-accent-tint)] text-[var(--color-accent)] border border-[var(--color-border-strong)]"
                                            : "bg-slate-100 text-slate-600 border border-slate-200"
                                    }`}
                                >
                                    {advice.source === "ai"
                                        ? t("modal.sourceAi")
                                        : t("modal.sourceGeometry")}
                                </span>
                            )}
                        </div>
                        <span className="font-sans font-medium text-[10px] text-[var(--color-text-muted)] uppercase">
                            {t("modal.selectManeuver")}
                        </span>
                    </div>
                    {(advice?.encounterGeometry ||
                        conflict.encounterGeometry ||
                        advice?.giveWayFlightId ||
                        conflict.giveWayFlightId ||
                        advice?.rightOfWayRule ||
                        conflict.rightOfWayRule) && (
                        <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-[11px] font-sans text-slate-600 bg-white border border-slate-200 rounded px-2.5 py-1.5">
                            {(() => {
                                const rawGeometry =
                                    advice?.encounterGeometry ?? conflict.encounterGeometry;
                                const normalizedGeometry = rawGeometry
                                    ? rawGeometry.toLowerCase()
                                    : null;
                                return normalizedGeometry &&
                                    normalizedGeometry !== "unknown" &&
                                    normalizedGeometry !== "airspace_or_single" ? (
                                    <StatusBadge status={normalizedGeometry} />
                                ) : null;
                            })()}
                            {(advice?.giveWayFlightId ?? conflict.giveWayFlightId) && (
                                <span>
                                    <span className="text-[var(--color-text-muted)]">
                                        {t("giveWayLabel")}
                                    </span>
                                    <span className="font-mono font-semibold text-slate-900">
                                        {entityMap.get(
                                            advice?.giveWayFlightId ??
                                                conflict.giveWayFlightId ??
                                                ""
                                        ) ||
                                            (
                                                advice?.giveWayFlightId ??
                                                conflict.giveWayFlightId ??
                                                ""
                                            ).slice(0, 8)}
                                    </span>
                                </span>
                            )}
                            {(() => {
                                const rowRule = advice?.rightOfWayRule ?? conflict.rightOfWayRule;
                                if (!rowRule) return null;
                                return (
                                    <span>
                                        <span className="text-[var(--color-text-muted)]">
                                            {t("rowRuleLabel")}
                                        </span>
                                        <span className="text-slate-700">
                                            {isSeraRuleKey(rowRule)
                                                ? t(`seraRules.${rowRule}`)
                                                : rowRule}
                                        </span>
                                    </span>
                                );
                            })()}
                        </div>
                    )}
                    {(advice?.summaryMessage || advice?.summary) && (
                        <p className="text-[11px] text-slate-600 leading-snug">
                            {formatLocalizedMessage(advice.summaryMessage, locale, {
                                entityMap,
                                fallbackText: advice.summary,
                            })}
                        </p>
                    )}

                    {adviceLoading ? (
                        <div
                            role="status"
                            aria-busy="true"
                            aria-label={t("modal.computingAria")}
                            className="space-y-1.5"
                        >
                            {Array.from({ length: 2 }).map((_, idx) => (
                                <div
                                    key={idx}
                                    className="p-2.5 rounded-md border border-[var(--color-border-default)] bg-[var(--color-surface-panel)] flex flex-col gap-1.5"
                                >
                                    <div className="flex items-center justify-between">
                                        <Skeleton className="h-3.5 w-36" />
                                        <Skeleton className="h-3 w-20" />
                                    </div>
                                    <Skeleton className="h-3 w-56" />
                                </div>
                            ))}
                            <span className="sr-only">{t("modal.computingAria")}</span>
                        </div>
                    ) : (
                        <div className="space-y-1.5">
                            {adviceOptions.slice(0, 3).map((opt) => {
                                const isSelected = selectedAdviceRank === opt.rank;
                                const isRecommended = opt.rank === 1;
                                return (
                                    <button
                                        key={opt.rank}
                                        type="button"
                                        onClick={() => applyAdviceOption(opt)}
                                        className={`w-full text-left p-2.5 rounded-md border transition-colors cursor-pointer text-xs ${
                                            isSelected
                                                ? "border-[var(--color-border-dark)] bg-[var(--color-surface-card)]"
                                                : "border-[var(--color-border-default)] bg-[var(--color-surface-panel)] hover:border-[var(--color-border-strong)] hover:bg-[var(--color-surface-subtle)]"
                                        }`}
                                    >
                                        <div className="flex items-center justify-between gap-2">
                                            <div className="flex items-center gap-1.5 font-sans font-bold text-slate-900">
                                                {isSelected && (
                                                    <Check className="w-3.5 h-3.5 text-slate-900 shrink-0" />
                                                )}
                                                <span>{formatStrategyLabel(opt.strategy)}</span>
                                                {isRecommended && (
                                                    <span className="px-1.5 py-0.5 rounded bg-[var(--color-accent)] text-white text-[10px]">
                                                        {t("modal.recommended")}
                                                    </span>
                                                )}
                                            </div>
                                            <span className="font-mono text-[11px] text-[var(--color-text-muted)] shrink-0 tabular-nums">
                                                {t("modal.sepGain", {
                                                    gain: Math.round(opt.expectedSeparationGainM),
                                                })}
                                                {opt.estimatedDelaySeconds > 0
                                                    ? ` · +${opt.estimatedDelaySeconds}s`
                                                    : ""}
                                            </span>
                                        </div>
                                        {(opt.rationaleMessage || opt.rationale) && (
                                            <p className="mt-1 text-[11px] text-slate-600 leading-snug">
                                                {formatLocalizedMessage(
                                                    opt.rationaleMessage,
                                                    locale,
                                                    {
                                                        entityMap,
                                                        fallbackText: opt.rationale,
                                                    }
                                                )}
                                            </p>
                                        )}
                                    </button>
                                );
                            })}
                        </div>
                    )}
                </div>
            )}

            <div className="form-group">
                <label className="form-label" htmlFor="resolution-strategy">
                    {t("modal.strategyLabel")} <span className="text-red-600">*</span>
                </label>
                <CustomSelect
                    id="resolution-strategy"
                    value={strategy}
                    onValueChange={(val: string) => {
                        setStrategy(val as ResolutionStrategy);
                        setSelectedAdviceRank(null);
                        setSelectedRecommendedActions(null);
                    }}
                    options={strategyOptions}
                    placeholder={t("modal.strategyPlaceholder")}
                />
            </div>

            {isAltitudeStrategy && (
                <FormInput
                    id="target-altitude"
                    label={t("modal.targetAltitude")}
                    type="number"
                    value={targetAltitudeM}
                    onChange={(e) => setTargetAltitudeM(e.target.value)}
                    placeholder={t("modal.targetAltitudePlaceholder")}
                />
            )}

            {isSpeedStrategy && (
                <FormInput
                    id="target-speed"
                    label={t("modal.targetSpeed")}
                    type="number"
                    value={targetSpeed}
                    onChange={(e) => setTargetSpeed(e.target.value)}
                    placeholder={t("modal.targetSpeedPlaceholder")}
                />
            )}

            <div className="form-group">
                <label className="form-label" htmlFor="resolution-notes">
                    {t("modal.operatorNotes")}
                </label>
                <textarea
                    id="resolution-notes"
                    rows={3}
                    value={notes}
                    onChange={(e) => setNotes(e.target.value)}
                    placeholder={t("modal.notesPlaceholder")}
                    className="form-input utm-scroll resize-none"
                />
            </div>
        </Modal>
    );
}

export function ResolveConflictModal({
    isOpen,
    conflict,
    onClose,
    onResolve,
    isSubmitting = false,
}: ResolveConflictModalProps) {
    if (!isOpen || !conflict) return null;

    return (
        <ResolveConflictModalBody
            key={conflict.id}
            conflict={conflict}
            onClose={onClose}
            onResolve={onResolve}
            isSubmitting={isSubmitting}
        />
    );
}
