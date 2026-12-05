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
}: CustomSelectProps) {
    const t = useTranslations("common");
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
                        "flex min-h-11 lg:min-h-0 lg:h-[38px] w-full min-w-0 max-w-full overflow-hidden items-center justify-between gap-2 rounded-[6px] border border-[var(--color-border-control)] bg-white px-3 py-2 text-[13px] text-[var(--color-text-primary)] transition-colors hover:border-[var(--color-border-dark)] focus-visible:border-[var(--color-accent)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] disabled:cursor-not-allowed disabled:opacity-50",
                        error &&
                            "border-[var(--color-status-alert-text)] bg-[var(--color-status-alert-bg)] text-[var(--color-status-alert-text)] focus-visible:border-[var(--color-status-alert-text)] focus-visible:ring-[var(--color-status-alert-text)]",
                        className
                    )}
                >
                    <span
                        className={cn(
                            "truncate min-w-0 flex-1 text-left",
                            !selectedOption && "text-[var(--color-text-muted)]"
                        )}
                    >
                        {selectedOption ? selectedOption.label : resolvedPlaceholder}
                    </span>
                    <ChevronDown
                        className={cn(
                            "h-3.5 w-3.5 shrink-0 text-slate-500 opacity-80 transition-transform duration-150",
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
                    className="z-[9999] min-w-[var(--radix-popover-trigger-width)] w-max max-w-[max(var(--radix-popover-trigger-width),min(380px,calc(100vw-1.5rem)))] overflow-hidden rounded-[6px] border border-slate-200 bg-white text-slate-800 shadow-xl flex flex-col focus:outline-none"
                >
                    {isSearchable && (
                        <div className="px-2.5 py-2 border-b border-[var(--color-border-subtle)] flex items-center gap-2 shrink-0 bg-[var(--color-surface-base)]/80">
                            <Search
                                className="w-3.5 h-3.5 text-[var(--color-text-muted)] shrink-0"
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
                                className="w-full rounded px-1 py-0.5 bg-transparent text-xs text-[var(--color-text-primary)] placeholder:text-[var(--color-text-muted)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]"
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
                                    className="text-[var(--color-text-muted)] hover:text-[var(--color-text-primary)] rounded p-0.5 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] shrink-0"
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
                        className="max-h-60 overflow-y-auto overscroll-contain utm-scroll p-1"
                    >
                        {filteredOptions.length === 0 ? (
                            <div className="px-3 py-4 text-center text-xs font-sans text-[var(--color-text-muted)]">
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
                                            "relative flex w-full select-none items-center rounded-[4px] min-h-11 lg:min-h-0 py-2.5 lg:py-2 pl-7 pr-3 text-left text-[13px] transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]",
                                            isHighlighted
                                                ? "bg-[var(--color-accent-tint)] text-[var(--color-accent-hover)]"
                                                : "text-[var(--color-text-primary)] hover:bg-[var(--color-surface-card)]",
                                            isSelected &&
                                                "font-semibold text-[var(--color-accent-hover)]"
                                        )}
                                    >
                                        <span className="absolute left-2 flex h-3.5 w-3.5 items-center justify-center">
                                            {isSelected && (
                                                <Check
                                                    className="h-3.5 w-3.5 text-[var(--color-accent)]"
                                                    aria-hidden="true"
                                                />
                                            )}
                                        </span>
                                        <div className="flex items-center justify-between gap-2 min-w-0 flex-1">
                                            <span className="truncate" title={opt.label}>
                                                {opt.label}
                                            </span>
                                            {opt.description && (
                                                <span className="text-[11px] text-[var(--color-text-muted)] shrink-0">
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
