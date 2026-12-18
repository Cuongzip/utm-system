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
                            : "[--chamfer-border:#334155] [--chamfer-bg:rgba(30,41,59,0.85)] hover:[--chamfer-bg:#334155] text-slate-200 hover:text-white",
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
                    "inline-flex items-center justify-center chamfer-xs transition-colors shrink-0 min-h-11 min-w-11 lg:min-h-0 lg:min-w-0 lg:w-8 lg:h-8 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]",
                    isOpen
                        ? "bg-[var(--color-accent-tint)] text-[var(--color-accent-hover)]"
                        : "bg-transparent text-[var(--color-text-secondary)] hover:bg-slate-200/75 active:bg-slate-300/80 hover:text-[var(--color-text-primary)]",
                    className
                )}
            >
                <CircleHelp className="w-[18px] h-[18px] shrink-0" aria-hidden="true" />
            </button>
        </Tooltip>
    );
}
