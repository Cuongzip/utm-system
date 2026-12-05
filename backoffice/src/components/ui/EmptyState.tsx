"use client";

import React from "react";
import { cn } from "@/lib";
import { ChamferButton } from "./ChamferButton";

interface EmptyStateAction {
    label: string;
    onClick: () => void;
    icon?: React.ComponentType<{ className?: string }>;
    variant?: "outline" | "chamfer";
}

interface EmptyStateProps {
    icon?: React.ComponentType<{ className?: string }>;
    title: string;
    description?: string;
    action?: EmptyStateAction | React.ReactNode;
    className?: string;
    compact?: boolean;
    as?: "h2" | "h3";
    children?: React.ReactNode;
}

function isActionDescriptor(action: EmptyStateProps["action"]): action is EmptyStateAction {
    return (
        typeof action === "object" &&
        action !== null &&
        !React.isValidElement(action) &&
        "label" in action &&
        "onClick" in action
    );
}

export function EmptyState({
    icon: Icon,
    title,
    description,
    action,
    className,
    compact = false,
    as = "h3",
    children,
}: EmptyStateProps) {
    const HeadingTag = as;
    return (
        <div
            className={cn(
                "flex flex-col items-center justify-center text-center w-full select-none",
                compact ? "py-4 px-2" : "py-10 px-4",
                className
            )}
        >
            {Icon && (
                <div
                    aria-hidden="true"
                    className={cn(
                        "chamfer-border-xs [--chamfer-border:var(--color-border-default)] [--chamfer-bg:var(--color-surface-card)] flex items-center justify-center text-[var(--color-text-secondary)]",
                        compact ? "w-8 h-8 mb-2" : "w-11 h-11 mb-3"
                    )}
                >
                    <Icon className={compact ? "w-4 h-4" : "w-5 h-5"} />
                </div>
            )}
            <HeadingTag
                className={cn(
                    "font-semibold font-sans text-[var(--color-text-primary)]",
                    compact ? "text-xs" : "text-sm"
                )}
            >
                {title}
            </HeadingTag>
            {description && (
                <p
                    className={cn(
                        "text-[var(--color-text-muted)] font-sans mt-1 max-w-sm leading-relaxed",
                        compact ? "text-xs" : "text-xs"
                    )}
                >
                    {description}
                </p>
            )}
            {action &&
                (isActionDescriptor(action) ? (
                    action.variant === "chamfer" ? (
                        <ChamferButton
                            size="sm"
                            variant="dark"
                            onClick={action.onClick}
                            className="mt-3.5 inline-flex items-center gap-1.5 text-xs"
                        >
                            {action.icon && (
                                <action.icon
                                    className="w-3.5 h-3.5 text-white"
                                    aria-hidden="true"
                                />
                            )}
                            <span>{action.label}</span>
                        </ChamferButton>
                    ) : (
                        <ChamferButton
                            size="sm"
                            variant="outline"
                            clip="xs"
                            onClick={action.onClick}
                            className="mt-3.5 inline-flex items-center gap-1.5 text-xs"
                        >
                            {action.icon && (
                                <action.icon
                                    className="w-3.5 h-3.5 text-[var(--color-text-secondary)]"
                                    aria-hidden="true"
                                />
                            )}
                            <span>{action.label}</span>
                        </ChamferButton>
                    )
                ) : (
                    <div className="mt-3.5">{action}</div>
                ))}
            {children}
        </div>
    );
}
