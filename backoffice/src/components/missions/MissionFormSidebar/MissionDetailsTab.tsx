"use client";

import { useMemo, useState } from "react";
import { useRouter } from "next/navigation";
import { useTranslations } from "next-intl";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { toast } from "sonner";
import { ChevronDown, ChevronRight, Pause, Play, Square } from "lucide-react";
import {
    AutoGenInput,
    ChamferButton,
    ConfirmDialog,
    CustomSelect,
    FormInput,
    StatusBadge,
    type SelectOption,
} from "@/components/ui";
import { QUERY_KEYS, useFlightsAll, useMissionExecutions } from "@/hooks";
import { missionService } from "@/services/missionService";
import { cn } from "@/lib";
import { MISSION_EXECUTION_STATUS, type Flight, type MissionFormPayload } from "@/types";

interface MissionDetailsTabProps {
    missionId?: string;
    formData: MissionFormPayload;
    onFormChange: <K extends keyof MissionFormPayload>(
        field: K,
        value: MissionFormPayload[K]
    ) => void;
    droneId: string;
    onDroneIdChange: (val: string) => void;
    droneOptions: SelectOption[];
    hubOptions: SelectOption[];
    arrivalHubOptions: SelectOption[];
    isEdit: boolean;
    isReadOnly: boolean;
    fieldErrors: Record<string, string>;
    onClearFieldError: (field: string) => void;
}

export function MissionDetailsTab({
    missionId,
    formData,
    onFormChange,
    droneId,
    onDroneIdChange,
    droneOptions,
    hubOptions,
    arrivalHubOptions,
    isEdit = false,
    isReadOnly = false,
    fieldErrors = {},
    onClearFieldError,
}: MissionDetailsTabProps) {
    const router = useRouter();
    const t = useTranslations("missions");
    const queryClient = useQueryClient();
    const [confirmAbortOpen, setConfirmAbortOpen] = useState(false);

    const { data: executions = [] } = useMissionExecutions(missionId, isEdit && Boolean(missionId));
    const { data: allFlights = [] } = useFlightsAll();

    const flightMap = useMemo(() => {
        const map = new Map<string, Flight>();
        for (const f of allFlights) {
            if (f.id) map.set(f.id, f);
        }
        return map;
    }, [allFlights]);

    const latestExecution = executions[0] ?? null;
    const latestExecStatus = (latestExecution?.status || "").toLowerCase();
    const canPauseExec = latestExecStatus === MISSION_EXECUTION_STATUS.IN_PROGRESS;
    const canResumeExec = latestExecStatus === MISSION_EXECUTION_STATUS.PAUSED;
    const canAbortExec = canPauseExec || canResumeExec;

    const effectiveDroneValue = droneId || latestExecution?.primaryDroneId || "";

    const invalidateExecutionQueries = () => {
        if (missionId) {
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.missionDetail(missionId) });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.missionExecutions(missionId) });
        }
        queryClient.invalidateQueries({ queryKey: QUERY_KEYS.missions });
        queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flights });
        queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flightsAll });
    };

    const pauseMutation = useMutation({
        mutationFn: (executionId: string) => missionService.pauseExecution(executionId),
        onSuccess: () => {
            toast.success(t("toasts.executionPaused"));
            invalidateExecutionQueries();
        },
        meta: { defaultErrorMessage: t("toasts.pauseFailed") },
    });

    const resumeMutation = useMutation({
        mutationFn: (executionId: string) => missionService.resumeExecution(executionId),
        onSuccess: () => {
            toast.success(t("toasts.executionResumed"));
            invalidateExecutionQueries();
        },
        meta: { defaultErrorMessage: t("toasts.resumeFailed") },
    });

    const abortMutation = useMutation({
        mutationFn: (executionId: string) => missionService.abortExecution(executionId),
        onSuccess: () => {
            toast.success(t("toasts.executionAborted"));
            setConfirmAbortOpen(false);
            invalidateExecutionQueries();
        },
        meta: { defaultErrorMessage: t("toasts.abortFailed") },
    });

    const isControlPending =
        pauseMutation.isPending || resumeMutation.isPending || abortMutation.isPending;

    const [profileExpanded, setProfileExpanded] = useState(false);
    const hasProfileErrors = Boolean(
        fieldErrors.flightType ||
        fieldErrors.operationCategory ||
        fieldErrors.vlosMode ||
        fieldErrors.lostC2LinkProcedure ||
        fieldErrors.priority
    );
    const isProfileOpen = profileExpanded || hasProfileErrors;

    const missionFlightTypeOptions: SelectOption[] = [
        { value: "delivery", label: t("details.flightTypeDelivery") },
        { value: "inspection", label: t("details.flightTypeInspection") },
        { value: "surveillance", label: t("details.flightTypeSurveillance") },
        { value: "survey", label: t("details.flightTypeSurvey") },
        { value: "emergency", label: t("details.flightTypeEmergency") },
        { value: "training", label: t("details.flightTypeTraining") },
        { value: "test", label: t("details.flightTypeTest") },
        { value: "repositioning", label: t("details.flightTypeRepositioning") },
    ];
    const missionCategoryOptions: SelectOption[] = [
        { value: "open", label: t("details.categoryOpen") },
        { value: "specific", label: t("details.categorySpecific") },
        { value: "certified", label: t("details.categoryCertified") },
    ];
    const missionVlosOptions: SelectOption[] = [
        { value: "vlos", label: t("details.vlosVlos") },
        { value: "evlos", label: t("details.vlosEvlos") },
        { value: "bvlos", label: t("details.vlosBvlos") },
    ];

    const selectedFlightType = formData.flightType || "delivery";
    const selectedCategory = formData.operationCategory || "specific";
    const selectedVlos = formData.vlosMode || "bvlos";
    const effectivePriority = formData.specialOperation ? 100 : (formData.priority ?? 0);
    const profileSummary = [
        missionFlightTypeOptions.find((o) => o.value === selectedFlightType)?.label ??
            selectedFlightType,
        missionCategoryOptions.find((o) => o.value === selectedCategory)?.label ?? selectedCategory,
        selectedVlos.toUpperCase(),
        t("details.priorityShort", { value: effectivePriority }),
    ].join(" · ");

    return (
        <div className="space-y-4">
            <AutoGenInput
                id="missionCode"
                label={t("details.code")}
                showAutoGen={!isEdit}
                disabled={isEdit || isReadOnly}
                required
                manualPlaceholder={t("details.codePlaceholder")}
                value={formData.code ?? ""}
                onChange={(e) => {
                    onFormChange("code", e.target.value);
                    onClearFieldError("code");
                }}
                error={fieldErrors.code}
            />

            <FormInput
                id="missionName"
                label={t("details.name")}
                required
                placeholder={t("details.namePlaceholder")}
                value={formData.name || ""}
                disabled={isReadOnly}
                onChange={(e) => {
                    onFormChange("name", e.target.value);
                    onClearFieldError("name");
                }}
                error={fieldErrors.name}
            />

            <div className="form-group">
                <label className="form-label" htmlFor="missionDesc">
                    {t("details.description")}
                </label>
                <textarea
                    id="missionDesc"
                    rows={3}
                    placeholder={t("details.descriptionPlaceholder")}
                    value={formData.description || ""}
                    disabled={isReadOnly}
                    onChange={(e) => onFormChange("description", e.target.value)}
                    className="form-input utm-scroll resize-none"
                />
            </div>

            <div className="form-group">
                <label className="form-label">{t("details.defaultDrone")}</label>
                <CustomSelect
                    value={effectiveDroneValue}
                    disabled={isReadOnly}
                    onValueChange={onDroneIdChange}
                    options={droneOptions}
                    placeholder={t("details.defaultDronePlaceholder")}
                />
            </div>

            <div className="form-group">
                <label className="form-label">
                    {t("details.departureHub")} <span className="text-red-500">*</span>
                </label>
                <CustomSelect
                    value={formData.departureHubId || ""}
                    disabled={isReadOnly}
                    onValueChange={(val) => {
                        onFormChange("departureHubId", val);
                        onClearFieldError("departureHubId");
                    }}
                    options={hubOptions}
                    placeholder={t("details.selectDepartureHub")}
                    className={cn(fieldErrors.departureHubId && "form-input-error")}
                />
                {fieldErrors.departureHubId && (
                    <span className="form-error-msg">{fieldErrors.departureHubId}</span>
                )}
            </div>

            <div className="form-group">
                <label className="form-label">{t("details.arrivalHub")}</label>
                <CustomSelect
                    value={formData.arrivalHubId || ""}
                    disabled={isReadOnly}
                    onValueChange={(val) => {
                        onFormChange("arrivalHubId", val);
                        onClearFieldError("arrivalHubId");
                    }}
                    options={arrivalHubOptions}
                    placeholder={t("details.sameAsDeparture")}
                    className={cn(fieldErrors.arrivalHubId && "form-input-error")}
                />
                {fieldErrors.arrivalHubId && (
                    <span className="form-error-msg">{fieldErrors.arrivalHubId}</span>
                )}
            </div>

            <div className="rounded-md border border-[var(--color-border-default)] bg-white overflow-hidden">
                <button
                    type="button"
                    aria-expanded={isProfileOpen}
                    onClick={() => setProfileExpanded((prev) => !prev)}
                    className="w-full min-h-11 lg:min-h-0 px-3 py-2.5 bg-[var(--color-surface-subtle)] hover:bg-[var(--color-surface-card)] flex items-center justify-between gap-2 text-left transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]"
                >
                    <div className="min-w-0 flex-1">
                        <span className="text-[11px] font-sans font-bold uppercase tracking-wider text-[var(--color-text-primary)] block">
                            {t("details.profileTitle")}
                        </span>
                        <span className="text-[11px] font-sans text-[var(--color-text-muted)] block truncate mt-0.5">
                            {profileSummary}
                        </span>
                    </div>
                    <ChevronDown
                        aria-hidden="true"
                        className={cn(
                            "w-4 h-4 text-[var(--color-text-muted)] shrink-0 transition-transform duration-150",
                            isProfileOpen && "rotate-180"
                        )}
                    />
                </button>

                {isProfileOpen && (
                    <div className="p-3 border-t border-[var(--color-border-subtle)] space-y-2.5 bg-white">
                        <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5 items-end">
                            <div className="form-group">
                                <label className="form-label" htmlFor="missionFlightType">
                                    {t("details.flightType")}
                                </label>
                                <CustomSelect
                                    id="missionFlightType"
                                    value={selectedFlightType}
                                    disabled={isReadOnly}
                                    onValueChange={(val) => {
                                        onFormChange(
                                            "flightType",
                                            val as MissionFormPayload["flightType"]
                                        );
                                        if (val === "emergency") {
                                            onFormChange("specialOperation", true);
                                            onFormChange("priority", 100);
                                        }
                                    }}
                                    options={missionFlightTypeOptions}
                                />
                            </div>

                            <div className="form-group">
                                <label className="form-label" htmlFor="missionOperationCategory">
                                    {t("details.operationCategory")}
                                </label>
                                <CustomSelect
                                    id="missionOperationCategory"
                                    value={selectedCategory}
                                    disabled={isReadOnly}
                                    onValueChange={(val) =>
                                        onFormChange(
                                            "operationCategory",
                                            val as MissionFormPayload["operationCategory"]
                                        )
                                    }
                                    options={missionCategoryOptions}
                                />
                            </div>

                            <div className="form-group">
                                <label className="form-label" htmlFor="missionVlosMode">
                                    {t("details.vlosMode")}
                                </label>
                                <CustomSelect
                                    id="missionVlosMode"
                                    value={selectedVlos}
                                    disabled={isReadOnly}
                                    onValueChange={(val) =>
                                        onFormChange(
                                            "vlosMode",
                                            val as MissionFormPayload["vlosMode"]
                                        )
                                    }
                                    options={missionVlosOptions}
                                />
                            </div>

                            <div className="form-group">
                                <label className="form-label" htmlFor="missionLostC2LinkProcedure">
                                    {t("details.lostC2LinkProcedure")}
                                </label>
                                <CustomSelect
                                    id="missionLostC2LinkProcedure"
                                    value={formData.lostC2LinkProcedure || "return_to_home"}
                                    disabled={isReadOnly}
                                    onValueChange={(val) =>
                                        onFormChange(
                                            "lostC2LinkProcedure",
                                            val as MissionFormPayload["lostC2LinkProcedure"]
                                        )
                                    }
                                    options={[
                                        {
                                            value: "return_to_home",
                                            label: t("details.c2ReturnToHome"),
                                        },
                                        {
                                            value: "hover_and_wait",
                                            label: t("details.c2HoverAndWait"),
                                        },
                                        {
                                            value: "land_immediately",
                                            label: t("details.c2LandImmediately"),
                                        },
                                        {
                                            value: "continue_mission",
                                            label: t("details.c2ContinueMission"),
                                        },
                                        {
                                            value: "divert_to_alternate",
                                            label: t("details.c2DivertToAlternate"),
                                        },
                                    ]}
                                />
                            </div>

                            <div className="form-group sm:col-span-2">
                                <FormInput
                                    id="missionPriority"
                                    label={t("details.priority")}
                                    type="number"
                                    min={0}
                                    max={100}
                                    value={effectivePriority}
                                    disabled={isReadOnly || Boolean(formData.specialOperation)}
                                    onChange={(e) => {
                                        const val = e.target.value;
                                        onFormChange("priority", val === "" ? 0 : Number(val));
                                    }}
                                    error={fieldErrors.priority}
                                />
                            </div>
                        </div>

                        <label
                            htmlFor="missionSpecialOperation"
                            className={cn(
                                "flex items-center gap-2 min-h-11 lg:min-h-0 py-1 text-xs font-sans text-[var(--color-text-primary)] select-none",
                                isReadOnly ? "cursor-not-allowed opacity-65" : "cursor-pointer"
                            )}
                        >
                            <input
                                id="missionSpecialOperation"
                                type="checkbox"
                                checked={Boolean(formData.specialOperation)}
                                disabled={isReadOnly}
                                onChange={(e) => {
                                    const checked = e.target.checked;
                                    onFormChange("specialOperation", checked);
                                    if (checked) {
                                        onFormChange("priority", 100);
                                    }
                                }}
                                className="h-4 w-4 rounded border-[var(--color-border-control)] accent-[var(--color-accent)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] focus-visible:ring-offset-1 disabled:cursor-not-allowed"
                            />
                            <span>{t("details.specialOperation")}</span>
                        </label>
                    </div>
                )}
            </div>

            {latestExecution && (
                <div className="rounded-md border border-[var(--color-border-default)] bg-[var(--color-surface-subtle)] overflow-hidden">
                    <div className="px-3 py-2.5 border-b border-[var(--color-border-default)] space-y-2">
                        <div className="flex items-center justify-between gap-2">
                            <span className="text-[11px] font-bold font-mono uppercase tracking-wider text-slate-800">
                                {t("details.executionHeader", {
                                    completed: latestExecution.completedLegs ?? 0,
                                    total:
                                        latestExecution.totalLegs ??
                                        latestExecution.legs?.length ??
                                        1,
                                })}
                            </span>
                            <StatusBadge
                                status={
                                    latestExecution.status ?? MISSION_EXECUTION_STATUS.IN_PROGRESS
                                }
                                dotShape="circle"
                            />
                        </div>

                        {(canPauseExec || canResumeExec || canAbortExec) && (
                            <div className="flex items-center gap-1.5">
                                {canPauseExec && (
                                    <ChamferButton
                                        size="xs"
                                        variant="outline"
                                        disabled={isControlPending}
                                        onClick={() => pauseMutation.mutate(latestExecution.id!)}
                                    >
                                        <Pause className="w-3 h-3" />
                                        <span>{t("details.pause")}</span>
                                    </ChamferButton>
                                )}
                                {canResumeExec && (
                                    <ChamferButton
                                        size="xs"
                                        variant="dark"
                                        disabled={isControlPending}
                                        onClick={() => resumeMutation.mutate(latestExecution.id!)}
                                    >
                                        <Play className="w-3 h-3" />
                                        <span>{t("details.resume")}</span>
                                    </ChamferButton>
                                )}
                                {canAbortExec && (
                                    <ChamferButton
                                        size="xs"
                                        variant="outline"
                                        disabled={isControlPending}
                                        onClick={() => setConfirmAbortOpen(true)}
                                    >
                                        <Square className="w-3 h-3 text-slate-600" />
                                        <span>{t("details.abort")}</span>
                                    </ChamferButton>
                                )}
                            </div>
                        )}
                    </div>

                    {latestExecution.legs && latestExecution.legs.length > 0 && (
                        <div className="divide-y divide-[var(--color-border-default)] bg-[var(--color-surface-panel)]">
                            {latestExecution.legs.map((leg) => {
                                const matchedFlight = leg.flightId
                                    ? flightMap.get(leg.flightId)
                                    : undefined;
                                const flightLabel =
                                    matchedFlight?.flightNumber ||
                                    (leg.flightId
                                        ? t("details.assignedFlight")
                                        : t("details.pendingFlight"));

                                return (
                                    <button
                                        key={leg.id}
                                        type="button"
                                        disabled={!leg.flightId}
                                        onClick={() =>
                                            leg.flightId &&
                                            router.push(`/dashboard/flights/${leg.flightId}`)
                                        }
                                        className="w-full px-3 py-2 hover:bg-slate-50 flex items-center justify-between gap-2 text-left transition-colors cursor-pointer disabled:cursor-default"
                                    >
                                        <div className="font-mono text-xs flex items-center gap-2 min-w-0">
                                            <span className="text-[11px] text-[var(--color-text-muted)] font-semibold tabular-nums shrink-0">
                                                L{(leg.legIndex ?? 0) + 1}
                                            </span>
                                            <span className="text-slate-900 font-semibold truncate">
                                                {flightLabel}
                                            </span>
                                        </div>
                                        <div className="flex items-center gap-1.5 shrink-0">
                                            <StatusBadge
                                                status={
                                                    matchedFlight?.status ??
                                                    leg.status ??
                                                    MISSION_EXECUTION_STATUS.PENDING
                                                }
                                            />
                                            {leg.flightId && (
                                                <ChevronRight className="w-3.5 h-3.5 text-[var(--color-text-muted)]" />
                                            )}
                                        </div>
                                    </button>
                                );
                            })}
                        </div>
                    )}
                </div>
            )}

            <ConfirmDialog
                isOpen={confirmAbortOpen}
                onClose={() => setConfirmAbortOpen(false)}
                onConfirm={() => {
                    if (latestExecution?.id) {
                        abortMutation.mutate(latestExecution.id);
                    }
                }}
                title={t("details.abortDialogTitle")}
                description={t("details.abortDialogDesc")}
                confirmText={t("details.abortDialogConfirm")}
                loading={abortMutation.isPending}
            />
        </div>
    );
}
