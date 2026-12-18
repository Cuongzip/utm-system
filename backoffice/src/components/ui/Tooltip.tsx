"use client";

import React from "react";
import * as TooltipPrimitive from "@radix-ui/react-tooltip";
import { cn } from "@/lib";

interface TooltipProps {
    content: React.ReactNode;
    children: React.ReactNode;
    side?: "top" | "bottom" | "left" | "right";
}

export function TooltipProvider({ children }: { children: React.ReactNode }) {
    return (
        <TooltipPrimitive.Provider delayDuration={200} skipDelayDuration={300}>
            {children}
        </TooltipPrimitive.Provider>
    );
}

export function Tooltip({ content, children, side = "top" }: TooltipProps) {
    if (!content) return <>{children}</>;

    return (
        <TooltipPrimitive.Root>
            <TooltipPrimitive.Trigger asChild>{children}</TooltipPrimitive.Trigger>
            <TooltipPrimitive.Portal>
                <TooltipPrimitive.Content
                    side={side}
                    align="center"
                    sideOffset={6}
                    className={cn(
                        "z-[var(--z-tooltip)] overflow-hidden rounded bg-slate-900 px-2.5 py-1 text-[11px] font-medium text-slate-100 shadow-md",
                        "data-[state=delayed-open]:data-[side=top]:animate-in data-[state=delayed-open]:data-[side=top]:fade-in-0 data-[state=delayed-open]:data-[side=top]:zoom-in-95",
                        "data-[state=delayed-open]:data-[side=bottom]:animate-in data-[state=delayed-open]:data-[side=bottom]:fade-in-0 data-[state=delayed-open]:data-[side=bottom]:zoom-in-95"
                    )}
                >
                    {content}
                    <TooltipPrimitive.Arrow className="fill-slate-900" width={8} height={4} />
                </TooltipPrimitive.Content>
            </TooltipPrimitive.Portal>
        </TooltipPrimitive.Root>
    );
}
