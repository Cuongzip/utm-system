import React, { useMemo, useState } from "react";
import { useLocale, useTranslations } from "next-intl";
import { AlertTriangle } from "lucide-react";
import { CustomSelect, FormInput, Modal, TacticalCallout } from "@/components/ui";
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

    const { data: advice, isLoading: adviceLoading } = useConflictAdvice(
        conflict.id,
        Boolean(conflict.id)
    );

    const isAltitudeStrategy =
        strategy === RESOLUTION_STRATEGY.ALTITUDE_CHANGE ||
        strategy === RESOLUTION_STRATEGY.DIVERT_ALTITUDE;
    const isSpeedStrategy = strategy === RESOLUTION_STRATEGY.SPEED_ADJUSTMENT;

    const applyAdviceOption = (option: ResolutionAdviceOption) => {
        setStrategy(matchResolutionStrategy(option.strategy));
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

            <ConflictAdviceList
                conflict={conflict}
                advice={advice}
                adviceLoading={adviceLoading}
                adviceOptions={adviceOptions}
                selectedAdviceRank={selectedAdviceRank}
                entityMap={entityMap}
                onSelectOption={applyAdviceOption}
            />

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
