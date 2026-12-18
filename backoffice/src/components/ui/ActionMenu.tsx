"use client";

import React from "react";
import * as DropdownMenuPrimitive from "@radix-ui/react-dropdown-menu";
import { MoreHorizontal } from "lucide-react";
import { useTranslations } from "next-intl";
import { cn } from "@/lib";

export interface ActionMenuItem {
    label: string;
    icon?: React.ReactNode;
    onClick: () => void;
    danger?: boolean;
    disabled?: boolean;
}

interface ActionMenuProps {
    items: ActionMenuItem[];
    ariaLabel?: string;
}

export function ActionMenu({ items, ariaLabel }: ActionMenuProps) {
    const t = useTranslations("common");
    const resolvedAriaLabel = ariaLabel ?? t("actions");
    return (
        <DropdownMenuPrimitive.Root>
            <DropdownMenuPrimitive.Trigger asChild>
                <button
                    type="button"
                    onClick={(e) => e.stopPropagation()}
                    className="min-h-11 min-w-11 lg:min-h-0 lg:min-w-0 lg:w-7 lg:h-7 rounded border border-[var(--color-border-control)] bg-white hover:bg-[var(--color-surface-card)] text-[var(--color-text-secondary)] hover:text-[var(--color-text-primary)] inline-flex items-center justify-center transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] focus-visible:ring-offset-1"
                    aria-label={resolvedAriaLabel}
                >
                    <MoreHorizontal className="w-4 h-4" aria-hidden="true" />
                </button>
            </DropdownMenuPrimitive.Trigger>

            <DropdownMenuPrimitive.Portal>
                <DropdownMenuPrimitive.Content
                    align="end"
                    sideOffset={4}
                    collisionPadding={8}
                    onClick={(e) => e.stopPropagation()}
                    className={cn(
                        "z-[var(--z-popover)] min-w-[9.5rem] overflow-hidden rounded-md border border-slate-200 bg-white p-1 text-slate-700 shadow-md",
                        "data-[state=open]:animate-in data-[state=closed]:animate-out data-[state=closed]:fade-out-0 data-[state=open]:fade-in-0 data-[state=closed]:zoom-out-95 data-[state=open]:zoom-in-95 data-[side=bottom]:slide-in-from-top-2 data-[side=top]:slide-in-from-bottom-2"
                    )}
                >
                    {items.map((item, index) => (
                        <DropdownMenuPrimitive.Item
                            key={index}
                            disabled={item.disabled}
                            onClick={(e) => {
                                e.stopPropagation();
                                if (!item.disabled) item.onClick();
                            }}
                            className={cn(
                                "relative flex cursor-pointer select-none items-center gap-2 rounded-sm px-2.5 min-h-11 lg:min-h-0 py-2.5 lg:py-1.5 text-xs font-medium outline-none transition-colors data-[disabled]:pointer-events-none data-[disabled]:opacity-45",
                                item.danger
                                    ? "text-[var(--color-status-alert-text)] focus:bg-[var(--color-status-alert-bg)] focus:text-[#991b1b] hover:bg-[var(--color-status-alert-bg)] hover:text-[#991b1b]"
                                    : "text-[var(--color-text-primary)] focus:bg-[var(--color-surface-card)] hover:bg-[var(--color-surface-card)]"
                            )}
                        >
                            {item.icon && (
                                <span className="w-3.5 h-3.5 flex items-center justify-center text-current">
                                    {item.icon}
                                </span>
                            )}
                            <span>{item.label}</span>
                        </DropdownMenuPrimitive.Item>
                    ))}
                </DropdownMenuPrimitive.Content>
            </DropdownMenuPrimitive.Portal>
        </DropdownMenuPrimitive.Root>
    );
}
