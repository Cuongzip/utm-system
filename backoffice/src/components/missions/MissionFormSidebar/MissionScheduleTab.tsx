"use client";

import { useTranslations } from "next-intl";
import { Clock, Play } from "lucide-react";
import { DateTimePicker } from "@/components/ui/DateTimePicker";
import { cn } from "@/lib";
import {
    type MissionFormPayload,
    MISSION_SCHEDULE_TYPE,
    DEFAULT_MISSION_SCHEDULE_TYPE,
} from "@/types";

interface MissionScheduleTabProps {
    formData: MissionFormPayload;
    onFormChange: <K extends keyof MissionFormPayload>(
        field: K,
        value: MissionFormPayload[K]
    ) => void;
    isReadOnly: boolean;
    fieldErrors: Record<string, string>;
    onClearFieldError: (field: string) => void;
}

export function MissionScheduleTab({
    formData,
    onFormChange,
    isReadOnly = false,
    fieldErrors = {},
    onClearFieldError,
}: MissionScheduleTabProps) {
    const t = useTranslations("missions");
    const scheduleType = formData.scheduleType || DEFAULT_MISSION_SCHEDULE_TYPE;

    return (
        <div className="space-y-4">
            <label className="form-label block">{t("schedule.typeLabel")}</label>

            <div
                onClick={() =>
                    !isReadOnly && onFormChange("scheduleType", MISSION_SCHEDULE_TYPE.IMMEDIATE)
                }
                className={cn(
                    "p-4 rounded-md border transition-all flex items-start gap-3.5",
                    isReadOnly ? "cursor-default opacity-80" : "cursor-pointer",
                    scheduleType === MISSION_SCHEDULE_TYPE.IMMEDIATE
                        ? "border-[var(--color-border-dark)] bg-[var(--color-surface-card)] shadow-xs"
                        : "border-[var(--color-border-default)] bg-[var(--color-surface-panel)] hover:border-[var(--color-border-strong)]"
                )}
            >
                <div
                    className={cn(
                        "w-8 h-8 rounded flex items-center justify-center shrink-0 border transition-colors",
                        scheduleType === MISSION_SCHEDULE_TYPE.IMMEDIATE
                            ? "bg-[var(--color-border-dark)] text-white border-[var(--color-border-dark)]"
                            : "bg-slate-100 text-slate-500 border-slate-200"
                    )}
                >
                    <Play className="w-4 h-4" />
                </div>
                <div className="flex-1">
                    <span className="font-semibold text-xs text-[var(--color-text-primary)] block">
                        {t("schedule.immediateTitle")}
                    </span>
                    <span className="text-xs text-[var(--color-text-secondary)] leading-relaxed block mt-0.5">
                        {t("schedule.immediateDesc")}
                    </span>
                </div>
            </div>

            <div
                onClick={() =>
                    !isReadOnly && onFormChange("scheduleType", MISSION_SCHEDULE_TYPE.SCHEDULED)
                }
                className={cn(
                    "p-4 rounded-md border transition-all flex flex-col gap-3",
                    isReadOnly ? "cursor-default opacity-80" : "cursor-pointer",
                    scheduleType === MISSION_SCHEDULE_TYPE.SCHEDULED
                        ? "border-[var(--color-border-dark)] bg-[var(--color-surface-card)] shadow-xs"
                        : "border-[var(--color-border-default)] bg-[var(--color-surface-panel)] hover:border-[var(--color-border-strong)]"
                )}
            >
                <div className="flex items-start gap-3.5">
                    <div
                        className={cn(
                            "w-8 h-8 rounded flex items-center justify-center shrink-0 border transition-colors",
                            scheduleType === MISSION_SCHEDULE_TYPE.SCHEDULED
                                ? "bg-[var(--color-border-dark)] text-white border-[var(--color-border-dark)]"
                                : "bg-slate-100 text-slate-500 border-slate-200"
                        )}
                    >
                        <Clock className="w-4 h-4" />
                    </div>
                    <div className="flex-1">
                        <span className="font-semibold text-xs text-[var(--color-text-primary)] block">
                            {t("schedule.scheduledTitle")}
                        </span>
                        <span className="text-xs text-[var(--color-text-secondary)] leading-relaxed block mt-0.5">
                            {t("schedule.scheduledDesc")}
                        </span>
                    </div>
                </div>

                {scheduleType === MISSION_SCHEDULE_TYPE.SCHEDULED && (
                    <div
                        className="pt-2 border-t border-[var(--color-border-default)]"
                        onClick={(e) => e.stopPropagation()}
                    >
                        <label className="form-label block text-[11px] font-mono text-[var(--color-text-muted)] mb-1">
                            {t("schedule.departureDateTime")}
                        </label>
                        <DateTimePicker
                            value={formData.scheduledAt || ""}
                            disabled={isReadOnly}
                            onChange={(val) => {
                                onFormChange("scheduledAt", val);
                                onClearFieldError("scheduledAt");
                            }}
                            error={Boolean(fieldErrors.scheduledAt)}
                            placeholder={t("schedule.selectDepartureDateTime")}
                        />
                        {fieldErrors.scheduledAt && (
                            <span className="form-error-msg">{fieldErrors.scheduledAt}</span>
                        )}
                    </div>
                )}
            </div>
        </div>
    );
}
