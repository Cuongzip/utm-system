"use client";

import React from "react";
import { useTranslations } from "next-intl";
import { AlertCircle, RotateCw } from "lucide-react";
import { cn } from "@/lib";
import { ChamferCard } from "./ChamferCard";
import { ChamferButton } from "./ChamferButton";

interface ErrorStateProps {
    title?: string;
    description?: string;
    onRetry?: () => void;
    retrying?: boolean;
    compact?: boolean;
    wrapped?: boolean;
    as?: "h2" | "h3";
    className?: string;
}

export function ErrorState({
    title,
    description,
    onRetry,
    retrying = false,
    compact = false,
    wrapped = true,
    as = "h3",
    className,
}: ErrorStateProps) {
    const t = useTranslations("common");
    const resolvedTitle = title ?? t("failedToLoad");
    const resolvedDesc = description ?? t("failedToLoadDesc");
    const HeadingTag = as;

    const content = (
        <div
            role="alert"
            className={cn(
                "flex flex-col items-center justify-center text-center w-full",
                compact ? "py-5 px-3" : "py-10 px-4",
                className
            )}
        >
            <div
                aria-hidden="true"
                className={cn(
                    "chamfer-border-xs [--chamfer-border:var(--color-status-alert-border)] [--chamfer-bg:var(--color-status-alert-bg)] flex items-center justify-center text-[var(--color-status-alert-text)]",
                    compact ? "w-8 h-8 mb-2" : "w-11 h-11 mb-3"
                )}
            >
                <AlertCircle className={compact ? "w-4 h-4" : "w-5 h-5"} />
            </div>
            <HeadingTag
                className={cn(
                    "font-semibold font-sans text-[var(--color-text-primary)]",
                    compact ? "text-xs" : "text-sm"
                )}
            >
                {resolvedTitle}
            </HeadingTag>
            {resolvedDesc && (
                <p
                    className={cn(
                        "text-[var(--color-text-muted)] mt-1 max-w-md leading-relaxed",
                        compact ? "text-xs" : "text-xs"
                    )}
                >
                    {resolvedDesc}
                </p>
            )}
            {onRetry && (
                <ChamferButton
                    variant="outline"
                    size="sm"
                    clip="xs"
                    onClick={onRetry}
                    disabled={retrying}
                    className="mt-3.5"
                >
                    <RotateCw
                        className={cn("w-3.5 h-3.5 text-slate-600", retrying && "animate-spin")}
                        aria-hidden="true"
                    />
                    <span>{retrying ? t("retrying") : t("retry")}</span>
                </ChamferButton>
            )}
        </div>
    );

    if (!wrapped) return content;

    return <ChamferCard size="lg">{content}</ChamferCard>;
}
