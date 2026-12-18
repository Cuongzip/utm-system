import { useTranslations } from "next-intl";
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
    const isImmediate = scheduleType === MISSION_SCHEDULE_TYPE.IMMEDIATE;
    const isScheduled = scheduleType === MISSION_SCHEDULE_TYPE.SCHEDULED;

    return (
        <div className="space-y-4">
            <div className="form-group">
                <span id="mission-schedule-mode-label" className="form-label block">
                    {t("schedule.typeLabel")}
                </span>

                <div
                    role="radiogroup"
                    aria-labelledby="mission-schedule-mode-label"
                    className="rounded-md border border-[var(--color-border-default)] divide-y divide-[var(--color-border-subtle)] bg-[var(--color-surface-panel)] overflow-hidden"
                >
                    <button
                        type="button"
                        role="radio"
                        aria-checked={isImmediate}
                        disabled={isReadOnly}
                        onClick={() =>
                            onFormChange("scheduleType", MISSION_SCHEDULE_TYPE.IMMEDIATE)
                        }
                        className={cn(
                            "w-full px-3.5 py-3 text-left flex items-start gap-3 transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]",
                            isReadOnly ? "cursor-not-allowed opacity-75" : "cursor-pointer",
                            isImmediate
                                ? "bg-[var(--color-surface-card)]/70"
                                : "hover:bg-[var(--color-surface-base)]/60"
                        )}
                    >
                        <span
                            aria-hidden="true"
                            className={cn(
                                "mt-0.5 w-4 h-4 rounded-full border flex items-center justify-center shrink-0 transition-colors",
                                isImmediate
                                    ? "border-[var(--color-accent)] bg-[var(--color-accent)]"
                                    : "border-[var(--color-border-control)] bg-white"
                            )}
                        >
                            {isImmediate && <span className="w-1.5 h-1.5 rounded-full bg-white" />}
                        </span>
                        <span className="min-w-0 flex-1">
                            <span className="font-semibold text-xs text-[var(--color-text-primary)] block">
                                {t("schedule.immediateTitle")}
                            </span>
                            <span className="text-xs text-[var(--color-text-muted)] leading-relaxed block mt-0.5">
                                {t("schedule.immediateDesc")}
                            </span>
                        </span>
                    </button>

                    <button
                        type="button"
                        role="radio"
                        aria-checked={isScheduled}
                        disabled={isReadOnly}
                        onClick={() =>
                            onFormChange("scheduleType", MISSION_SCHEDULE_TYPE.SCHEDULED)
                        }
                        className={cn(
                            "w-full px-3.5 py-3 text-left flex items-start gap-3 transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]",
                            isReadOnly ? "cursor-not-allowed opacity-75" : "cursor-pointer",
                            isScheduled
                                ? "bg-[var(--color-surface-card)]/70"
                                : "hover:bg-[var(--color-surface-base)]/60"
                        )}
                    >
                        <span
                            aria-hidden="true"
                            className={cn(
                                "mt-0.5 w-4 h-4 rounded-full border flex items-center justify-center shrink-0 transition-colors",
                                isScheduled
                                    ? "border-[var(--color-accent)] bg-[var(--color-accent)]"
                                    : "border-[var(--color-border-control)] bg-white"
                            )}
                        >
                            {isScheduled && <span className="w-1.5 h-1.5 rounded-full bg-white" />}
                        </span>
                        <span className="min-w-0 flex-1">
                            <span className="font-semibold text-xs text-[var(--color-text-primary)] block">
                                {t("schedule.scheduledTitle")}
                            </span>
                            <span className="text-xs text-[var(--color-text-muted)] leading-relaxed block mt-0.5">
                                {t("schedule.scheduledDesc")}
                            </span>
                        </span>
                    </button>
                </div>
            </div>

            {isScheduled && (
                <div className="-mx-5 px-5 pt-4 border-t border-[var(--color-border-subtle)] form-group">
                    <label className="form-label" htmlFor="mission-scheduled-at">
                        {t("schedule.departureDateTime")}{" "}
                        <span className="text-[var(--color-status-alert-text)]">*</span>
                    </label>
                    <DateTimePicker
                        id="mission-scheduled-at"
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
    );
}
