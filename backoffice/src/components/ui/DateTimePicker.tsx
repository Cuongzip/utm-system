"use client";

import React, { useState, useMemo } from "react";
import { useLocale, useTranslations } from "next-intl";
import { format, isValid } from "date-fns";
import { CalendarClock, Clock, X, Check } from "lucide-react";
import { Popover, PopoverContent, PopoverTrigger } from "./Popover";
import { Calendar } from "./Calendar";
import { cn } from "@/lib";
import { getDateFnsLocale, type AppLocale } from "@/i18n";

interface DateTimePickerProps {
    value: string;
    onChange: (value: string) => void;
    placeholder?: string;
    disabled?: boolean;
    error?: boolean;
}

export function DateTimePicker({
    value,
    onChange,
    placeholder,
    disabled = false,
    error = false,
}: DateTimePickerProps) {
    const t = useTranslations("common");
    const locale = useLocale() as AppLocale;
    const resolvedPlaceholder = placeholder ?? t("selectDateTime");
    const [open, setOpen] = useState(false);

    const parsedDate = useMemo(() => {
        if (!value) return null;
        const d = new Date(value);
        return isValid(d) ? d : null;
    }, [value]);

    const [draftTime, setDraftTime] = useState<{ hours: string; minutes: string }>({
        hours: "09",
        minutes: "00",
    });

    const selectedDate = parsedDate ?? undefined;
    const hours = parsedDate ? String(parsedDate.getHours()).padStart(2, "0") : draftTime.hours;
    const minutes = parsedDate
        ? String(parsedDate.getMinutes()).padStart(2, "0")
        : draftTime.minutes;

    const handleApply = (newDate?: Date, newH?: string, newM?: string) => {
        const d = newDate || selectedDate || new Date();
        const h = parseInt(newH !== undefined ? newH : hours, 10) || 0;
        const m = parseInt(newM !== undefined ? newM : minutes, 10) || 0;

        const updated = new Date(d);
        updated.setHours(h);
        updated.setMinutes(m);
        updated.setSeconds(0);
        updated.setMilliseconds(0);

        const year = updated.getFullYear();
        const month = String(updated.getMonth() + 1).padStart(2, "0");
        const day = String(updated.getDate()).padStart(2, "0");
        const hh = String(updated.getHours()).padStart(2, "0");
        const mm = String(updated.getMinutes()).padStart(2, "0");

        const formatted = `${year}-${month}-${day}T${hh}:${mm}`;
        onChange?.(formatted);
    };

    const handleDaySelect = (day: Date | undefined) => {
        if (day) {
            handleApply(day, hours, minutes);
        } else {
            onChange?.("");
        }
    };

    const handleHourChange = (newH: string) => {
        setDraftTime((prev) => ({ ...prev, hours: newH }));
        if (selectedDate) {
            handleApply(selectedDate, newH, minutes);
        }
    };

    const handleMinuteChange = (newM: string) => {
        setDraftTime((prev) => ({ ...prev, minutes: newM }));
        if (selectedDate) {
            handleApply(selectedDate, hours, newM);
        }
    };

    const handleSetNow = () => {
        const now = new Date();
        const h = String(now.getHours()).padStart(2, "0");
        const m = String(now.getMinutes()).padStart(2, "0");
        setDraftTime({ hours: h, minutes: m });
        handleApply(now, h, m);
    };

    const handleClear = (e: React.SyntheticEvent) => {
        e.stopPropagation();
        onChange?.("");
    };

    const displayText = parsedDate
        ? format(parsedDate, "MMM dd, yyyy · HH:mm", { locale: getDateFnsLocale(locale) })
        : "";

    return (
        <Popover open={open} onOpenChange={setOpen}>
            <PopoverTrigger asChild>
                <button
                    type="button"
                    disabled={disabled}
                    className={cn(
                        "flex min-h-11 lg:min-h-0 lg:h-[38px] w-full items-center justify-between rounded-[6px] border border-[var(--color-border-control)] bg-white px-3 py-2 text-[13px] text-[var(--color-text-primary)] transition-colors hover:border-[var(--color-border-dark)] focus-visible:border-[var(--color-accent)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] disabled:cursor-not-allowed disabled:opacity-50 text-left font-mono",
                        error &&
                            "border-[var(--color-status-alert-text)] bg-[var(--color-status-alert-bg)] text-[var(--color-status-alert-text)] focus-visible:border-[var(--color-status-alert-text)] focus-visible:ring-[var(--color-status-alert-text)]",
                        !displayText && "text-[var(--color-text-muted)] font-sans"
                    )}
                >
                    <div className="flex items-center overflow-hidden truncate">
                        <span className="truncate">{displayText || resolvedPlaceholder}</span>
                    </div>

                    <div className="flex items-center gap-1.5 shrink-0 ml-2">
                        {displayText && !disabled && (
                            <span
                                role="button"
                                tabIndex={0}
                                aria-label={t("clearDate")}
                                onClick={handleClear}
                                onKeyDown={(e) => {
                                    if (e.key === "Enter" || e.key === " ") {
                                        e.preventDefault();
                                        handleClear(e);
                                    }
                                }}
                                className="p-0.5 rounded hover:bg-slate-100 text-[var(--color-text-muted)] hover:text-[var(--color-text-primary)] cursor-pointer transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]"
                                title={t("clearDate")}
                            >
                                <X className="h-3.5 w-3.5" aria-hidden="true" />
                            </span>
                        )}
                        <CalendarClock
                            className="h-4 w-4 text-[var(--color-text-muted)]"
                            aria-hidden="true"
                        />
                    </div>
                </button>
            </PopoverTrigger>

            <PopoverContent
                className="p-3 w-auto bg-white border border-slate-200 shadow-xl rounded-lg z-[9999]"
                align="start"
            >
                <div className="space-y-3">
                    <Calendar mode="single" selected={selectedDate} onSelect={handleDaySelect} />

                    <div className="pt-2.5 border-t border-slate-100 flex items-center justify-between gap-3 text-xs">
                        <div className="flex items-center gap-1.5 font-mono">
                            <Clock
                                className="w-3.5 h-3.5 text-[var(--color-text-muted)] shrink-0"
                                aria-hidden="true"
                            />
                            <select
                                aria-label="Hours"
                                value={hours}
                                onChange={(e) => handleHourChange(e.target.value)}
                                className="h-8 px-1.5 border border-[var(--color-border-control)] rounded text-xs bg-white text-[var(--color-text-primary)] font-mono focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]"
                            >
                                {Array.from({ length: 24 }).map((_, i) => {
                                    const hStr = String(i).padStart(2, "0");
                                    return (
                                        <option key={hStr} value={hStr}>
                                            {hStr}
                                        </option>
                                    );
                                })}
                            </select>
                            <span className="text-[var(--color-text-muted)] font-bold">:</span>
                            <select
                                aria-label="Minutes"
                                value={minutes}
                                onChange={(e) => handleMinuteChange(e.target.value)}
                                className="h-8 px-1.5 border border-[var(--color-border-control)] rounded text-xs bg-white text-[var(--color-text-primary)] font-mono focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]"
                            >
                                {Array.from({ length: 12 }).map((_, i) => {
                                    const mStr = String(i * 5).padStart(2, "0");
                                    return (
                                        <option key={mStr} value={mStr}>
                                            {mStr}
                                        </option>
                                    );
                                })}
                            </select>
                        </div>

                        <div className="flex items-center gap-1.5">
                            <button
                                type="button"
                                onClick={handleSetNow}
                                className="px-2.5 py-1.5 text-[11px] font-semibold text-[var(--color-text-secondary)] hover:text-[var(--color-text-primary)] bg-[var(--color-surface-card)] hover:bg-slate-200 rounded transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]"
                            >
                                {t("now")}
                            </button>
                            <button
                                type="button"
                                onClick={() => setOpen(false)}
                                className="px-2.5 py-1.5 text-[11px] font-semibold text-white bg-[var(--color-accent)] hover:bg-[var(--color-accent-hover)] rounded transition-colors flex items-center gap-1 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] focus-visible:ring-offset-1"
                            >
                                <Check className="w-3 h-3" aria-hidden="true" />
                                {t("done")}
                            </button>
                        </div>
                    </div>
                </div>
            </PopoverContent>
        </Popover>
    );
}
