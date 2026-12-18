import { useTranslations } from "next-intl";
import { DateTimePicker } from "@/components/ui/DateTimePicker";
import { getStatusDotClass } from "@/components/ui/StatusBadge";
import { cn } from "@/lib";
import { toLocalDateTimeInputValue, toValidDate } from "@/utils";

interface FlightScheduleTabProps {
    scheduledDeparture: string;
    onScheduledDepartureChange: (val: string) => void;
    scheduledArrival: string;
    onScheduledArrivalChange: (val: string) => void;
    durationMinutes: number | null;
    isReadOnly: boolean;
    fieldErrors: Record<string, string>;
}

const DURATION_PRESETS = [
    { minutes: 15, key: "preset15m" },
    { minutes: 30, key: "preset30m" },
    { minutes: 45, key: "preset45m" },
    { minutes: 60, key: "preset1h" },
] as const;

export function FlightScheduleTab({
    scheduledDeparture,
    onScheduledDepartureChange,
    scheduledArrival,
    onScheduledArrivalChange,
    durationMinutes,
    isReadOnly = false,
    fieldErrors = {},
}: FlightScheduleTabProps) {
    const t = useTranslations("flights.schedule");

    const applyDurationPreset = (offsetMinutes: number) => {
        if (isReadOnly) return;
        const baseDep = toValidDate(scheduledDeparture) ?? new Date();
        if (!scheduledDeparture) {
            baseDep.setSeconds(0, 0);
            onScheduledDepartureChange(toLocalDateTimeInputValue(baseDep));
        }
        const nextArrival = new Date(baseDep.getTime() + offsetMinutes * 60_000);
        nextArrival.setSeconds(0, 0);
        onScheduledArrivalChange(toLocalDateTimeInputValue(nextArrival));
    };

    return (
        <div className="space-y-4">
            <div className="form-group">
                <label className="form-label" htmlFor="flight-scheduled-departure">
                    {t("departureLabel")}{" "}
                    <span className="text-[var(--color-status-alert-text)]">*</span>
                </label>
                <DateTimePicker
                    id="flight-scheduled-departure"
                    value={scheduledDeparture}
                    onChange={onScheduledDepartureChange}
                    disabled={isReadOnly}
                    error={Boolean(fieldErrors.scheduledDeparture)}
                    placeholder={t("departurePlaceholder")}
                />
                {fieldErrors.scheduledDeparture && (
                    <span className="form-error-msg">{fieldErrors.scheduledDeparture}</span>
                )}
            </div>

            <div className="form-group">
                <div className="flex flex-wrap items-center justify-between gap-2">
                    <label className="form-label" htmlFor="flight-scheduled-arrival">
                        {t("arrivalLabel")}{" "}
                        <span className="text-[var(--color-status-alert-text)]">*</span>
                    </label>
                    {!isReadOnly && (
                        <div className="flex items-center gap-1">
                            {DURATION_PRESETS.map((preset) => {
                                const isActive = durationMinutes === preset.minutes;
                                return (
                                    <button
                                        key={preset.minutes}
                                        type="button"
                                        onClick={() => applyDurationPreset(preset.minutes)}
                                        className={cn(
                                            "min-h-8 lg:min-h-0 px-1.5 py-0.5 rounded border font-mono text-[11px] font-medium tabular-nums transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]",
                                            isActive
                                                ? "border-[var(--color-accent)] bg-[var(--color-accent)] text-white"
                                                : "border-[var(--color-border-default)] bg-[var(--color-surface-panel)] text-[var(--color-text-secondary)] hover:bg-[var(--color-surface-card)] hover:border-[var(--color-border-control)]"
                                        )}
                                    >
                                        {t(preset.key)}
                                    </button>
                                );
                            })}
                        </div>
                    )}
                </div>
                <DateTimePicker
                    id="flight-scheduled-arrival"
                    value={scheduledArrival}
                    onChange={onScheduledArrivalChange}
                    disabled={isReadOnly}
                    error={Boolean(fieldErrors.scheduledArrival)}
                    placeholder={t("arrivalPlaceholder")}
                />
                {fieldErrors.scheduledArrival && (
                    <span className="form-error-msg">{fieldErrors.scheduledArrival}</span>
                )}
            </div>

            {durationMinutes !== null ? (
                <div className="-mx-5 px-5 pt-3.5 border-t border-[var(--color-border-subtle)] flex items-baseline justify-between gap-4 text-xs font-sans">
                    <span className="text-[var(--color-text-muted)]">{t("estimatedDuration")}</span>
                    <span className="font-mono font-semibold text-[var(--color-text-primary)] tabular-nums">
                        {Math.floor(durationMinutes / 60) > 0
                            ? t("durationHm", {
                                  h: Math.floor(durationMinutes / 60),
                                  m: durationMinutes % 60,
                              })
                            : t("durationMins", { m: durationMinutes })}
                    </span>
                </div>
            ) : (
                scheduledDeparture &&
                scheduledArrival && (
                    <div
                        role="alert"
                        className="-mx-5 px-5 pt-3.5 border-t border-[var(--color-border-subtle)] text-xs text-[var(--color-status-alert-text)] flex items-center gap-2 font-sans"
                    >
                        <span
                            className={cn(
                                "w-1.5 h-1.5 rounded-full shrink-0",
                                getStatusDotClass("alert")
                            )}
                            aria-hidden="true"
                        />
                        <span>{t("invalidOrderWarning")}</span>
                    </div>
                )
            )}
        </div>
    );
}
