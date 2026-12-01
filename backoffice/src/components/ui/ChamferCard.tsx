"use client";

import type { MouseEventHandler, ReactNode, Ref } from "react";
import { cn } from "@/lib";

type ChamferSize = "sm" | "md" | "lg";

interface ChamferCardProps {
    ref?: Ref<HTMLDivElement>;
    size?: ChamferSize;
    flat?: boolean;
    className?: string;
    innerClassName?: string;
    onClick?: MouseEventHandler<HTMLDivElement>;
    children: ReactNode;
}

const SIZE_CLASSES: Record<ChamferSize, string> = {
    sm: "chamfer-sm",
    md: "chamfer-md",
    lg: "chamfer-lg",
};

export function ChamferCard({
    ref,
    size = "lg",
    flat = false,
    className,
    innerClassName,
    onClick,
    children,
}: ChamferCardProps) {
    return (
        <div
            ref={ref}
            onClick={onClick}
            className={cn(
                "relative flex flex-col min-h-0",
                !flat && "bg-[var(--color-border-strong)] p-[1.5px] drop-shadow-sm",
                !flat && SIZE_CLASSES[size],
                className
            )}
        >
            <div
                className={cn(
                    "bg-[var(--color-surface-panel)] flex-1 w-full flex flex-col min-h-0",
                    !flat && SIZE_CLASSES[size],
                    innerClassName
                )}
            >
                {children}
            </div>
        </div>
    );
}
