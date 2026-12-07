"use client";

import { useState, type FormEvent } from "react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useTranslations } from "next-intl";
import { AlertTriangle } from "lucide-react";
import { toast } from "sonner";
import { Modal, StatusBadge, TacticalCallout } from "@/components/ui";
import { QUERY_KEYS, useCurrentUser, useFlightFeasibility } from "@/hooks";
import { flightService } from "@/services/flightService";
import { cn } from "@/lib";
import { parseApiError } from "@/utils";
import { FEASIBILITY_VERDICT, type FeasibilityVerdict } from "@/types";

interface FeasibilityOverrideModalProps {
    isOpen: boolean;
    flightId?: string;
    flightLabel: string;
    verdict?: FeasibilityVerdict;
    onClose: () => void;
}

export function FeasibilityOverrideModal({
    isOpen,
    flightId,
    flightLabel,
    verdict,
    onClose,
}: FeasibilityOverrideModalProps) {
    const t = useTranslations("flights");
    const tf = useTranslations("flights.feasibility");
    const queryClient = useQueryClient();
    const { data: currentUser } = useCurrentUser();

    const [reason, setReason] = useState("");
    const [fieldError, setFieldError] = useState<string | null>(null);
    const [apiError, setApiError] = useState<{ message: string; description?: string } | null>(
        null
    );
    const [prevOpen, setPrevOpen] = useState(isOpen);
    const [prevFlightId, setPrevFlightId] = useState(flightId);

    if (isOpen !== prevOpen || flightId !== prevFlightId) {
        setPrevOpen(isOpen);
        setPrevFlightId(flightId);
        if (isOpen) {
            setReason("");
            setFieldError(null);
            setApiError(null);
        }
    }

    const { data: liveFeasibility } = useFlightFeasibility(flightId, isOpen && Boolean(flightId));

    const handleClose = () => {
        setReason("");
        setFieldError(null);
        setApiError(null);
        onClose();
    };

    const overrideMutation = useMutation({
        mutationFn: (trimmedReason: string) =>
            flightService.overrideFeasibility(flightId!, {
                reason: trimmedReason,
                approvedBy: currentUser?.username || currentUser?.email || "atc-operator",
            }),
        meta: { suppressGlobalToast: true },
        onSuccess: () => {
            toast.success(t("toasts.overrideAuthorized"));
            if (flightId) {
                queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flightDetail(flightId) });
                queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flightFeasibility(flightId) });
            }
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flights });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flightsAll });
            handleClose();
        },
        onError: (err) => {
            const parsed = parseApiError(err, t("toasts.overrideFailed"));
            setApiError({ message: parsed.message, description: parsed.description });
        },
    });

    const handleSubmit = (e: FormEvent<HTMLFormElement>) => {
        e.preventDefault();
        setApiError(null);

        const trimmed = reason.trim();
        if (!trimmed) {
            setFieldError(t("validation.overrideReasonRequired"));
            return;
        }
        if (trimmed.length < 10) {
            setFieldError(t("validation.overrideReasonMinLength"));
            return;
        }
        if (!flightId) {
            return;
        }

        setFieldError(null);
        overrideMutation.mutate(trimmed);
    };

    const rawLiveVerdict = liveFeasibility?.verdict;
    const resolvedVerdict: FeasibilityVerdict =
        rawLiveVerdict === FEASIBILITY_VERDICT.GO ||
        rawLiveVerdict === FEASIBILITY_VERDICT.MARGINAL ||
        rawLiveVerdict === FEASIBILITY_VERDICT.NO_GO
            ? rawLiveVerdict
            : (verdict ?? FEASIBILITY_VERDICT.NO_GO);
    const verdictLabel =
        resolvedVerdict === FEASIBILITY_VERDICT.GO
            ? tf("feasible")
            : resolvedVerdict === FEASIBILITY_VERDICT.MARGINAL
              ? tf("marginal")
              : tf("noGo");

    const hasMetrics =
        liveFeasibility?.marginPct != null &&
        liveFeasibility.requiredWh != null &&
        liveFeasibility.usableWh != null;
    const formattedMargin = hasMetrics
        ? liveFeasibility!.marginPct! >= 0
            ? `+${liveFeasibility!.marginPct!.toFixed(1)}%`
            : `${liveFeasibility!.marginPct!.toFixed(1)}%`
        : null;
    const energyPct = hasMetrics
        ? liveFeasibility!.usableWh! > 0
            ? Math.min(
                  100,
                  Math.round((liveFeasibility!.requiredWh! / liveFeasibility!.usableWh!) * 100)
              )
            : 100
        : 0;
    const safeFlightLabel = flightLabel.replaceAll("-", "\u2011");

    return (
        <Modal
            isOpen={isOpen}
            onClose={handleClose}
            title={t("overrideModal.title")}
            maxWidth={520}
            onSubmit={handleSubmit}
            loading={overrideMutation.isPending}
            submitText={t("overrideModal.confirmBtn")}
            loadingText={t("overrideModal.submittingBtn")}
        >
            <div className="pb-3 border-b border-[var(--color-border-subtle)] space-y-1.5">
                <div className="flex items-center justify-between gap-2">
                    <span className="font-mono text-xs font-semibold text-[var(--color-text-primary)]">
                        {flightLabel}
                    </span>
                    <StatusBadge status={resolvedVerdict} label={verdictLabel} />
                </div>
                <p className="text-[13px] font-sans font-normal text-[var(--color-text-secondary)] leading-relaxed">
                    {t("overrideModal.subtitle", { flight: safeFlightLabel })}
                </p>
            </div>

            {hasMetrics && formattedMargin && (
                <div className="rounded-md border border-[var(--color-border-default)] bg-[var(--color-surface-panel)] overflow-hidden">
                    <div className="grid grid-cols-2 divide-x divide-[var(--color-border-subtle)] px-3.5 py-2.5">
                        <div>
                            <span className="text-[11px] font-sans font-medium text-[var(--color-text-muted)] block">
                                {tf("margin")}
                            </span>
                            <span
                                className={cn(
                                    "text-sm font-mono font-bold tabular-nums mt-0.5 block",
                                    resolvedVerdict === FEASIBILITY_VERDICT.NO_GO
                                        ? "text-red-600"
                                        : "text-amber-700"
                                )}
                            >
                                {formattedMargin}
                            </span>
                        </div>
                        <div className="pl-3.5">
                            <span className="text-[11px] font-sans font-medium text-[var(--color-text-muted)] block">
                                {tf("energyLabel")}
                            </span>
                            <span className="text-sm font-mono font-semibold text-[var(--color-text-primary)] tabular-nums mt-0.5 block">
                                {Math.round(liveFeasibility!.requiredWh!)} /{" "}
                                {Math.round(liveFeasibility!.usableWh!)} Wh
                            </span>
                        </div>
                    </div>

                    <div className="h-[3px] w-full bg-slate-200/80">
                        <div
                            className={cn(
                                "h-full transition-[width] duration-300",
                                resolvedVerdict === FEASIBILITY_VERDICT.NO_GO
                                    ? "bg-red-500"
                                    : "bg-amber-500"
                            )}
                            style={{ width: `${energyPct}%` }}
                        />
                    </div>
                </div>
            )}

            {apiError && (
                <TacticalCallout
                    tone="critical"
                    icon={AlertTriangle}
                    title={apiError.message}
                    description={apiError.description}
                />
            )}

            <div className="form-group">
                <label className="form-label" htmlFor="atcOverrideReason">
                    {t("overrideModal.reasonLabel")} <span className="text-red-600">*</span>
                </label>
                <textarea
                    id="atcOverrideReason"
                    rows={3}
                    value={reason}
                    disabled={overrideMutation.isPending}
                    placeholder={t("overrideModal.reasonPlaceholder")}
                    aria-invalid={Boolean(fieldError)}
                    aria-describedby={fieldError ? "atcOverrideReasonError" : undefined}
                    onChange={(e) => {
                        setReason(e.target.value);
                        if (fieldError) setFieldError(null);
                        if (apiError) setApiError(null);
                    }}
                    className={cn(
                        "form-input utm-scroll resize-none text-[13px] font-sans",
                        fieldError && "form-input-error"
                    )}
                />
                {fieldError && (
                    <span id="atcOverrideReasonError" role="alert" className="form-error-msg">
                        {fieldError}
                    </span>
                )}
            </div>
        </Modal>
    );
}
