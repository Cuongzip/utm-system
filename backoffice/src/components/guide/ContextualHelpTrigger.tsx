"use client";

import { useTranslations } from "next-intl";
import { CircleHelp } from "lucide-react";
import { Tooltip } from "@/components/ui/Tooltip";
import { cn } from "@/lib";
import { useContextualHelpOptional } from "@/providers/ContextualHelpProvider";

interface ContextualHelpTriggerProps {
    tone?: "light" | "dark";
    className?: string;
}

export function ContextualHelpTrigger({ tone = "light", className }: ContextualHelpTriggerProps) {
    const help = useContextualHelpOptional();
    const t = useTranslations("contextualHelp");

    if (!help) {
        return null;
    }

    const { isOpen, toggleHelp } = help;
    const label = t("openHelp");

    if (tone === "dark") {
        return (
            <Tooltip content={label} side="bottom">
                <button
                    type="button"
                    onClick={toggleHelp}
                    aria-label={label}
                    aria-expanded={isOpen}
                    aria-haspopup="dialog"
                    className={cn(
                        "relative inline-flex items-center justify-center chamfer-border-xs font-sans transition-colors shrink-0 min-h-11 min-w-11 lg:min-h-0 lg:min-w-0 lg:w-7 lg:h-7 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-slate-300",
                        isOpen
                            ? "[--chamfer-border:#cbd5e1] [--chamfer-bg:#e2e8f0] text-slate-950"
                            : "[--chamfer-border:#64748b] [--chamfer-bg:#0b1220] hover:[--chamfer-bg:var(--color-accent-hover)] text-slate-100 hover:text-white",
                        className
                    )}
                >
                    <CircleHelp className="w-4 h-4 shrink-0" aria-hidden="true" />
                </button>
            </Tooltip>
        );
    }

    return (
        <Tooltip content={label} side="bottom">
            <button
                type="button"
                onClick={toggleHelp}
                aria-label={label}
                aria-expanded={isOpen}
                aria-haspopup="dialog"
                className={cn(
                    "group relative p-[1px] chamfer-xs transition-colors shrink-0 focus-visible:outline-none",
                    isOpen
                        ? "bg-[var(--color-accent)]"
                        : "bg-[var(--color-border-control)] hover:bg-[var(--color-border-dark)]",
                    className
                )}
            >
                <span
                    className={cn(
                        "inline-flex items-center justify-center chamfer-xs transition-colors min-h-11 min-w-11 lg:min-h-0 lg:min-w-0 lg:w-8 lg:h-8 group-focus-visible:ring-2 group-focus-visible:ring-inset group-focus-visible:ring-[var(--color-accent)]",
                        isOpen
                            ? "bg-[var(--color-accent-tint)] text-[var(--color-accent-hover)]"
                            : "bg-white text-[var(--color-text-secondary)] group-hover:bg-[var(--color-surface-card)] group-hover:text-[var(--color-text-primary)]"
                    )}
                >
                    <CircleHelp className="w-4 h-4 shrink-0" aria-hidden="true" />
                </span>
            </button>
        </Tooltip>
    );
}
