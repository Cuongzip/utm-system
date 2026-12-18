"use client";

import React, { useId, useMemo, useRef, useState } from "react";
import { useTranslations } from "next-intl";
import * as PopoverPrimitive from "@radix-ui/react-popover";
import { Check, ChevronDown, Search, X } from "lucide-react";
import { cn } from "@/lib";

export interface SelectOption {
    value: string;
    label: string;
    description?: string;
}

interface CustomSelectProps {
    id?: string;
    value: string;
    onValueChange: (value: string) => void;
    options: SelectOption[];
    placeholder?: string;
    disabled?: boolean;
    className?: string;
    error?: boolean;
    ariaLabel?: string;
    searchable?: boolean;
    searchPlaceholder?: string;
    tone?: "light" | "dark";
}

export function CustomSelect({
    id,
    value,
    onValueChange,
    options,
    placeholder,
    disabled = false,
    className,
    error = false,
    ariaLabel,
    searchable,
    searchPlaceholder,
    tone = "light",
}: CustomSelectProps) {
    const t = useTranslations("common");
    const isDark = tone === "dark";
    const resolvedPlaceholder = placeholder ?? t("selectOption");
    const resolvedSearchPlaceholder = searchPlaceholder ?? t("typeToFilter");
    const listboxId = useId();
    const [open, setOpen] = useState(false);
    const [query, setQuery] = useState("");
    const [highlightedIndex, setHighlightedIndex] = useState(0);
    const [portalContainer, setPortalContainer] = useState<HTMLElement | null>(null);
    const triggerRef = useRef<HTMLButtonElement>(null);
    const listRef = useRef<HTMLDivElement>(null);
    const inputRef = useRef<HTMLInputElement>(null);

    const isSearchable = searchable ?? options.length > 5;

    const selectedOption = useMemo(
        () => options.find((opt) => opt.value === value) ?? null,
        [options, value]
    );

    const filteredOptions = useMemo(() => {
        const trimmed = query.trim().toLowerCase();
        if (!trimmed) return options;
        return options.filter(
            (opt) =>
                opt.label.toLowerCase().includes(trimmed) ||
                (opt.description && opt.description.toLowerCase().includes(trimmed)) ||
                opt.value.toLowerCase().includes(trimmed)
        );
    }, [options, query]);

    const safeHighlightIndex =
        filteredOptions.length === 0
            ? -1
            : Math.min(Math.max(0, highlightedIndex), filteredOptions.length - 1);

    const handleOpenChange = (nextOpen: boolean) => {
        if (disabled) return;
        if (nextOpen) {
            setPortalContainer(
                (triggerRef.current?.closest('[role="dialog"]') as HTMLElement | null) ?? null
            );
            setQuery("");
            const selectedIdx = options.findIndex((o) => o.value === value);
            setHighlightedIndex(selectedIdx >= 0 ? selectedIdx : 0);
        }
        setOpen(nextOpen);
    };

    const handleSelect = (val: string) => {
        onValueChange(val);
        setOpen(false);
        setQuery("");
    };

    const scrollItemIntoView = (idx: number) => {
        const container = listRef.current;
        if (!container) return;
        const itemEl = container.querySelector<HTMLElement>(`[data-opt-index="${idx}"]`);
        itemEl?.scrollIntoView({ block: "nearest" });
    };

    const handleKeyDown = (e: React.KeyboardEvent) => {
        if (e.key === "ArrowDown") {
            e.preventDefault();
            if (filteredOptions.length === 0) return;
            const next = (safeHighlightIndex + 1) % filteredOptions.length;
            setHighlightedIndex(next);
            scrollItemIntoView(next);
        } else if (e.key === "ArrowUp") {
            e.preventDefault();
            if (filteredOptions.length === 0) return;
            const prev = (safeHighlightIndex - 1 + filteredOptions.length) % filteredOptions.length;
            setHighlightedIndex(prev);
            scrollItemIntoView(prev);
        } else if (e.key === "Enter") {
            e.preventDefault();
            if (safeHighlightIndex >= 0 && filteredOptions[safeHighlightIndex]) {
                handleSelect(filteredOptions[safeHighlightIndex].value);
            }
        } else if (e.key === "Escape") {
            e.preventDefault();
            setOpen(false);
        }
    };

    return (
        <PopoverPrimitive.Root open={open} onOpenChange={handleOpenChange}>
            <PopoverPrimitive.Trigger asChild>
                <button
                    ref={triggerRef}
                    id={id}
                    type="button"
                    role="combobox"
                    aria-expanded={open}
                    aria-controls={listboxId}
                    aria-label={ariaLabel}
                    disabled={disabled}
                    title={selectedOption?.label || undefined}
                    className={cn(
                        "flex min-h-11 lg:min-h-0 lg:h-[38px] w-full min-w-0 max-w-full overflow-hidden items-center justify-between gap-2 rounded-[6px] border px-3 py-2 text-[13px] transition-colors focus-visible:outline-none focus-visible:ring-2 disabled:cursor-not-allowed disabled:opacity-50",
                        isDark
                            ? "border-[#64748B] bg-slate-800 text-white hover:border-slate-400 focus-visible:border-slate-300 focus-visible:ring-slate-300"
                            : "border-[var(--color-border-control)] bg-white text-[var(--color-text-primary)] hover:border-[var(--color-border-dark)] focus-visible:border-[var(--color-accent)] focus-visible:ring-[var(--color-accent)]",
                        error &&
                            "border-[var(--color-status-alert-text)] bg-[var(--color-status-alert-bg)] text-[var(--color-status-alert-text)] focus-visible:border-[var(--color-status-alert-text)] focus-visible:ring-[var(--color-status-alert-text)]",
                        className
                    )}
                >
                    <span
                        className={cn(
                            "truncate min-w-0 flex-1 text-left",
                            !selectedOption &&
                                (isDark ? "text-slate-300" : "text-[var(--color-text-muted)]")
                        )}
                    >
                        {selectedOption ? selectedOption.label : resolvedPlaceholder}
                    </span>
                    <ChevronDown
                        className={cn(
                            "h-3.5 w-3.5 shrink-0 opacity-80 transition-transform duration-150",
                            isDark ? "text-slate-300" : "text-slate-500",
                            open && "rotate-180"
                        )}
                        aria-hidden="true"
                    />
                </button>
            </PopoverPrimitive.Trigger>

            <PopoverPrimitive.Portal container={portalContainer ?? undefined}>
                <PopoverPrimitive.Content
                    align="start"
                    sideOffset={4}
                    collisionPadding={12}
                    onOpenAutoFocus={(e) => {
                        if (isSearchable) {
                            e.preventDefault();
                            requestAnimationFrame(() => inputRef.current?.focus());
                        }
                    }}
                    onKeyDown={handleKeyDown}
                    onWheel={(e) => e.stopPropagation()}
                    onTouchMove={(e) => e.stopPropagation()}
                    className={cn(
                        "z-[var(--z-popover)] min-w-[var(--radix-popover-trigger-width)] w-max max-w-[max(var(--radix-popover-trigger-width),min(380px,calc(100vw-1.5rem)))] overflow-hidden rounded-[6px] border shadow-xl flex flex-col focus:outline-none",
                        isDark
                            ? "border-[#64748B]/80 bg-[#1E293B] text-slate-100"
                            : "border-slate-200 bg-white text-slate-800"
                    )}
                >
                    {isSearchable && (
                        <div
                            className={cn(
                                "px-2.5 py-2 border-b flex items-center gap-2 shrink-0",
                                isDark
                                    ? "border-slate-700/80 bg-[#1E293B]"
                                    : "border-[var(--color-border-subtle)] bg-[var(--color-surface-base)]/80"
                            )}
                        >
                            <Search
                                className={cn(
                                    "w-3.5 h-3.5 shrink-0",
                                    isDark ? "text-slate-300" : "text-[var(--color-text-muted)]"
                                )}
                                aria-hidden="true"
                            />
                            <input
                                ref={inputRef}
                                type="text"
                                value={query}
                                onChange={(e) => {
                                    setQuery(e.target.value);
                                    setHighlightedIndex(0);
                                }}
                                placeholder={resolvedSearchPlaceholder}
                                aria-label={resolvedSearchPlaceholder}
                                className={cn(
                                    "w-full rounded px-1 py-0.5 bg-transparent text-xs focus-visible:outline-none focus-visible:ring-2",
                                    isDark
                                        ? "text-white placeholder:text-slate-300 focus-visible:ring-slate-300"
                                        : "text-[var(--color-text-primary)] placeholder:text-[var(--color-text-muted)] focus-visible:ring-[var(--color-accent)]"
                                )}
                            />
                            {query && (
                                <button
                                    type="button"
                                    onClick={() => {
                                        setQuery("");
                                        setHighlightedIndex(0);
                                        inputRef.current?.focus();
                                    }}
                                    aria-label={t("clearSearch")}
                                    className={cn(
                                        "rounded p-0.5 focus-visible:outline-none focus-visible:ring-2 shrink-0",
                                        isDark
                                            ? "text-slate-300 hover:text-white focus-visible:ring-slate-300"
                                            : "text-[var(--color-text-muted)] hover:text-[var(--color-text-primary)] focus-visible:ring-[var(--color-accent)]"
                                    )}
                                >
                                    <X className="w-3.5 h-3.5" aria-hidden="true" />
                                </button>
                            )}
                        </div>
                    )}

                    <div
                        id={listboxId}
                        ref={listRef}
                        role="listbox"
                        className={cn(
                            "max-h-60 overflow-y-auto overscroll-contain p-1",
                            isDark ? "utm-scroll-dark" : "utm-scroll"
                        )}
                    >
                        {filteredOptions.length === 0 ? (
                            <div
                                className={cn(
                                    "px-3 py-4 text-center text-xs font-sans",
                                    isDark ? "text-slate-400" : "text-[var(--color-text-muted)]"
                                )}
                            >
                                {t("noMatchingOptions")}
                            </div>
                        ) : (
                            filteredOptions.map((opt, idx) => {
                                const isSelected = opt.value === value;
                                const isHighlighted = idx === safeHighlightIndex;
                                return (
                                    <button
                                        key={`${opt.value || "__empty__"}-${idx}`}
                                        type="button"
                                        role="option"
                                        aria-selected={isSelected}
                                        data-opt-index={idx}
                                        onMouseEnter={() => setHighlightedIndex(idx)}
                                        onClick={() => handleSelect(opt.value)}
                                        className={cn(
                                            "relative flex w-full select-none items-center rounded-[4px] min-h-11 lg:min-h-0 py-2.5 lg:py-2 pl-7 pr-3 text-left text-[13px] transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset",
                                            isDark
                                                ? "focus-visible:ring-slate-300"
                                                : "focus-visible:ring-[var(--color-accent)]",
                                            isDark
                                                ? isHighlighted
                                                    ? "bg-slate-800 text-white"
                                                    : "text-slate-200 hover:bg-slate-800/80 hover:text-white"
                                                : isHighlighted
                                                  ? "bg-[var(--color-accent-tint)] text-[var(--color-accent-hover)]"
                                                  : "text-[var(--color-text-primary)] hover:bg-[var(--color-surface-card)]",
                                            isSelected &&
                                                (isDark
                                                    ? "font-semibold text-white"
                                                    : "font-semibold text-[var(--color-accent-hover)]")
                                        )}
                                    >
                                        <span className="absolute left-2 flex h-3.5 w-3.5 items-center justify-center">
                                            {isSelected && (
                                                <Check
                                                    className={cn(
                                                        "h-3.5 w-3.5",
                                                        isDark
                                                            ? "text-white"
                                                            : "text-[var(--color-accent)]"
                                                    )}
                                                    aria-hidden="true"
                                                />
                                            )}
                                        </span>
                                        <div className="flex items-center justify-between gap-2 min-w-0 flex-1">
                                            <span className="truncate" title={opt.label}>
                                                {opt.label}
                                            </span>
                                            {opt.description && (
                                                <span
                                                    className={cn(
                                                        "text-[11px] shrink-0",
                                                        isDark
                                                            ? "text-slate-300"
                                                            : "text-[var(--color-text-muted)]"
                                                    )}
                                                >
                                                    {opt.description}
                                                </span>
                                            )}
                                        </div>
                                    </button>
                                );
                            })
                        )}
                    </div>
                </PopoverPrimitive.Content>
            </PopoverPrimitive.Portal>
        </PopoverPrimitive.Root>
    );
}
