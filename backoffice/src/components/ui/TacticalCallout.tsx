import React from "react";
import { cn } from "@/lib";
import { getStatusDotClass } from "./StatusBadge";

type TacticalCalloutTone = "info" | "warning" | "critical" | "success";

interface TacticalCalloutProps {
    tone?: TacticalCalloutTone;
    variant?: "card" | "inline";
    showDot?: boolean;
    icon?: React.ComponentType<{ className?: string }>;
    title?: React.ReactNode;
    description?: React.ReactNode;
    rightSlot?: React.ReactNode;
    children?: React.ReactNode;
    className?: string;
}

const TONE_STATUS_KEY: Record<TacticalCalloutTone, string> = {
    info: "info",
    warning: "warning",
    critical: "critical",
    success: "online",
};

export function TacticalCallout({
    tone = "info",
    variant = "card",
    showDot = true,
    title,
    description,
    rightSlot,
    children,
    className,
}: TacticalCalloutProps) {
    const isSingleLine = !description && !children;
    const dotClass = getStatusDotClass(TONE_STATUS_KEY[tone]);

    return (
        <div
            className={cn(
                "w-full shrink-0 flex flex-col gap-2 font-sans",
                variant === "card" &&
                    "rounded-[6px] border border-[var(--color-border-default)] bg-[var(--color-surface-panel)] px-3.5 py-2.5",
                className
            )}
        >
            {(title || description || rightSlot) && (
                <div
                    className={cn(
                        "flex flex-wrap justify-between gap-2.5",
                        isSingleLine ? "items-center" : "items-start"
                    )}
                >
                    <div
                        className={cn(
                            "flex gap-2 min-w-0 flex-1",
                            isSingleLine ? "items-center" : "items-start"
                        )}
                    >
                        {showDot && (
                            <span
                                className={cn(
                                    "w-1.5 h-1.5 rounded-full shrink-0",
                                    !isSingleLine && "mt-[6px]",
                                    dotClass
                                )}
                                aria-hidden="true"
                            />
                        )}
                        <div className="min-w-0 flex-1">
                            {title && (
                                <div className="text-xs font-semibold text-[var(--color-text-primary)] leading-snug">
                                    {title}
                                </div>
                            )}
                            {description && (
                                <div className="text-xs text-[var(--color-text-secondary)] mt-0.5 leading-relaxed">
                                    {description}
                                </div>
                            )}
                        </div>
                    </div>
                    {rightSlot && (
                        <div className="flex items-center gap-2 shrink-0">{rightSlot}</div>
                    )}
                </div>
            )}
            {children}
        </div>
    );
}
