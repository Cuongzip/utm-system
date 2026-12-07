"use client";

import { useId, type ReactNode } from "react";
import { ChevronDown } from "lucide-react";
import { cn } from "@/lib";

export interface CollapsibleFormSectionProps {
    title: string;
    badge?: ReactNode;
    open: boolean;
    onToggle: () => void;
    children: ReactNode;
    className?: string;
    contentClassName?: string;
}

export function CollapsibleFormSection({
    title,
    badge,
    open,
    onToggle,
    children,
    className,
    contentClassName,
}: CollapsibleFormSectionProps) {
    const contentId = useId();

    return (
        <section className={cn("pt-2.5 border-t border-[var(--color-border-default)]", className)}>
            <button
                type="button"
                aria-expanded={open}
                aria-controls={contentId}
                onClick={onToggle}
                className="w-full min-h-11 lg:min-h-0 py-1.5 flex items-center justify-between gap-2 text-left rounded cursor-pointer transition-colors text-[var(--color-text-secondary)] hover:text-[var(--color-text-primary)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]"
            >
                <span className="text-xs font-sans font-bold uppercase tracking-wider truncate min-w-0">
                    {title}
                </span>
                <div className="flex items-center gap-2 shrink-0">
                    {badge}
                    <ChevronDown
                        className={cn(
                            "w-4 h-4 shrink-0 text-[var(--color-text-muted)] transition-transform duration-150 motion-reduce:transition-none",
                            open && "rotate-180"
                        )}
                        aria-hidden="true"
                    />
                </div>
            </button>
            {open && (
                <div id={contentId} className={cn("mt-3 space-y-3", contentClassName)}>
                    {children}
                </div>
            )}
        </section>
    );
}
