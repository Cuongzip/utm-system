import React, { useMemo, useState } from "react";
import { useLocale, useTranslations } from "next-intl";
import {
    CollapsibleFormSection,
    CustomSelect,
    FormInput,
    Modal,
    StatusBadge,
} from "@/components/ui";
import { useConflictAdvice, useEntityCodeMap } from "@/hooks";
import { formatStatusFallback, type AppLocale } from "@/i18n";
import { formatLocalizedMessage } from "@/utils";
import { validateSchema } from "@/utils/validation/validateSchema";
import { resolveConflictBody } from "@/generated/safety/zod/conflicts/conflicts";
import {
    DEFAULT_CONFLICT_SEVERITY,
    RESOLUTION_STRATEGIES,
    RESOLUTION_STRATEGY,
    type Conflict,
    type ResolveConflictPayload,
    type ResolutionAdviceOption,
    type ResolutionStrategy,
} from "@/types";
import { ConflictAdviceList } from "./ConflictAdviceList";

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

interface ResolutionDraftState {
    strategy: ResolutionStrategy;
    notes: string;
    targetAltitudeM: string;
    targetSpeed: string;
    selectedAdviceRank: number | null;
    selectedRecommendedActions: Record<string, unknown> | null;
}

function buildDraftFromAdviceOption(
    option: ResolutionAdviceOption,
    locale: AppLocale,
    entityMap: ReadonlyMap<string, string>
): ResolutionDraftState {
    const actions = option.recommendedActions || {};
    const altCandidate =
        actions.targetAltitude ??
        actions.targetAltitudeM ??
        actions.altitudeM ??
        actions.newAltitudeM;
    const speedCandidate = actions.targetSpeed ?? actions.speedMs ?? actions.targetSpeedMs;

    return {
        strategy: matchResolutionStrategy(option.strategy),
        selectedAdviceRank: option.rank,
        notes:
            option.rationaleMessage || option.rationale
                ? formatLocalizedMessage(option.rationaleMessage, locale, {
                      entityMap,
                      fallbackText: option.rationale,
                  })
                : "",
        selectedRecommendedActions: actions,
        targetAltitudeM: altCandidate != null ? String(altCandidate) : "",
        targetSpeed: speedCandidate != null ? String(speedCandidate) : "",
    };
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
    const [manualDraft, setManualDraft] = useState<ResolutionDraftState | null>(null);
    const [manualSectionOpen, setManualSectionOpen] = useState(false);
    const [validationError, setValidationError] = useState<string | null>(null);

    const strategyOptions = useMemo(
        () =>
            RESOLUTION_STRATEGIES.map((s) => ({
                value: s,
                label: t.has(`strategies.${s}`) ? t(`strategies.${s}`) : formatStatusFallback(s),
            })),
        [t]
    );

    const { data: advice, isLoading: adviceLoading } = useConflictAdvice(
        conflict.id,
        Boolean(conflict.id)
    );

    const adviceOptions = useMemo(
        () => (advice?.options ? [...advice.options].sort((a, b) => a.rank - b.rank) : []),
        [advice]
    );

    const effectiveDraft = useMemo<ResolutionDraftState>(() => {
        if (manualDraft) return manualDraft;
        if (adviceOptions.length > 0) {
            return buildDraftFromAdviceOption(adviceOptions[0], locale, entityMap);
        }
        return {
            strategy: RESOLUTION_STRATEGY.ALTITUDE_CHANGE,
            notes: "",
            targetAltitudeM: "",
            targetSpeed: "",
            selectedAdviceRank: null,
            selectedRecommendedActions: null,
        };
    }, [manualDraft, adviceOptions, locale, entityMap]);

    const {
        strategy,
        notes,
        targetAltitudeM,
        targetSpeed,
        selectedAdviceRank,
        selectedRecommendedActions,
    } = effectiveDraft;

    const isAltitudeStrategy =
        strategy === RESOLUTION_STRATEGY.ALTITUDE_CHANGE ||
        strategy === RESOLUTION_STRATEGY.DIVERT_ALTITUDE;
    const isSpeedStrategy = strategy === RESOLUTION_STRATEGY.SPEED_ADJUSTMENT;

    const applyAdviceOption = (option: ResolutionAdviceOption) => {
        setManualDraft(buildDraftFromAdviceOption(option, locale, entityMap));
        setValidationError(null);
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
        if (!validation.success) {
            const firstErr = Object.values(validation.errors)[0];
            setValidationError(firstErr ?? t("modal.strategyPlaceholder"));
            return;
        }
        setValidationError(null);
        await onResolve(conflict.id, validation.data);
    };

    const conflictTitle =
        conflict.conflictType && t.has(`types.${conflict.conflictType}`)
            ? t(`types.${conflict.conflictType}`)
            : conflict.conflictType
              ? formatStatusFallback(conflict.conflictType)
              : t("fallbackType");

    const isManualOpen =
        manualSectionOpen ||
        (!adviceLoading && adviceOptions.length === 0) ||
        Boolean(validationError);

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
            <div className="-mx-4 sm:-mx-6 px-4 sm:px-6 pb-3.5 border-b border-[var(--color-border-subtle)] flex items-center justify-between gap-2">
                <div className="flex items-center gap-2 min-w-0">
                    <span className="text-xs font-mono font-semibold text-[var(--color-text-muted)] uppercase shrink-0">
                        CNF-{conflict.id.slice(0, 6).toUpperCase()}
                    </span>
                    <span className="text-[var(--color-border-strong)] shrink-0" aria-hidden="true">
                        ·
                    </span>
                    <span className="text-xs font-sans font-semibold text-[var(--color-text-primary)] truncate">
                        {conflictTitle}
                    </span>
                </div>
                <StatusBadge status={conflict.severity ?? DEFAULT_CONFLICT_SEVERITY} />
            </div>

            <ConflictAdviceList
                conflict={conflict}
                advice={advice}
                adviceLoading={adviceLoading}
                adviceOptions={adviceOptions}
                selectedAdviceRank={selectedAdviceRank}
                entityMap={entityMap}
                onSelectOption={applyAdviceOption}
            />

            <CollapsibleFormSection
                title={t("modal.manualOverrideSection")}
                open={isManualOpen}
                onToggle={() => setManualSectionOpen((prev) => !prev)}
                className={
                    !adviceLoading && adviceOptions.length === 0
                        ? "-mx-4 sm:-mx-6 px-4 sm:px-6 pt-0.5 border-t-0"
                        : "-mx-4 sm:-mx-6 px-4 sm:px-6 pt-4"
                }
            >
                <div className="form-group">
                    <label className="form-label" htmlFor="resolution-strategy">
                        {t("modal.strategyLabel")}{" "}
                        <span className="text-[var(--color-status-alert-text)]">*</span>
                    </label>
                    <CustomSelect
                        id="resolution-strategy"
                        value={strategy}
                        onValueChange={(val: string) => {
                            setManualDraft({
                                ...effectiveDraft,
                                strategy: val as ResolutionStrategy,
                                selectedAdviceRank: null,
                                selectedRecommendedActions: null,
                            });
                            setValidationError(null);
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
                        onChange={(e) =>
                            setManualDraft({
                                ...effectiveDraft,
                                targetAltitudeM: e.target.value,
                            })
                        }
                        placeholder={t("modal.targetAltitudePlaceholder")}
                    />
                )}

                {isSpeedStrategy && (
                    <FormInput
                        id="target-speed"
                        label={t("modal.targetSpeed")}
                        type="number"
                        value={targetSpeed}
                        onChange={(e) =>
                            setManualDraft({
                                ...effectiveDraft,
                                targetSpeed: e.target.value,
                            })
                        }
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
                        onChange={(e) =>
                            setManualDraft({
                                ...effectiveDraft,
                                notes: e.target.value,
                            })
                        }
                        placeholder={t("modal.notesPlaceholder")}
                        className="form-input utm-scroll resize-none"
                    />
                </div>
            </CollapsibleFormSection>

            {validationError && (
                <p role="alert" className="form-error-msg">
                    {validationError}
                </p>
            )}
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
