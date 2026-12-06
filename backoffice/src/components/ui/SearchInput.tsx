"use client";

import React from "react";
import { useTranslations } from "next-intl";
import { Search, X } from "lucide-react";
import { cn } from "@/lib";

interface SearchInputProps extends Omit<React.InputHTMLAttributes<HTMLInputElement>, "onChange"> {
    value: string;
    onChange: (value: string) => void;
    className?: string;
}

export function SearchInput({
    value,
    onChange,
    placeholder,
    className,
    "aria-label": ariaLabel,
    ...props
}: SearchInputProps) {
    const t = useTranslations("common");
    const resolvedPlaceholder = placeholder ?? t("search");

    return (
        <div className="relative flex items-center w-full sm:w-auto">
            <Search
                className="absolute left-3 w-3.5 h-3.5 text-[var(--color-text-muted)] pointer-events-none"
                aria-hidden="true"
            />
            <input
                type="search"
                placeholder={resolvedPlaceholder}
                aria-label={ariaLabel || resolvedPlaceholder}
                value={value}
                onChange={(e) => onChange(e.target.value)}
                className={cn(
                    "w-full min-h-11 lg:min-h-0 lg:h-[34px] pl-9 py-1.5 lg:py-0 text-xs rounded-md border border-[var(--color-border-control)] bg-[var(--color-surface-panel)] text-[var(--color-text-primary)] transition-colors focus-visible:outline-none focus-visible:border-[var(--color-accent)] focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] placeholder:text-[var(--color-text-muted)] [&::-webkit-search-cancel-button]:hidden",
                    value ? "pr-9" : "pr-3",
                    className
                )}
                {...props}
            />
            {value && (
                <button
                    type="button"
                    onClick={() => onChange("")}
                    aria-label={t("clearSearch")}
                    className="absolute right-1.5 min-h-9 min-w-9 lg:min-h-0 lg:min-w-0 lg:p-0.5 rounded inline-flex items-center justify-center text-[var(--color-text-muted)] hover:text-[var(--color-text-primary)] hover:bg-[var(--color-surface-card)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] transition-colors"
                >
                    <X className="w-3.5 h-3.5" aria-hidden="true" />
                </button>
            )}
        </div>
    );
}
