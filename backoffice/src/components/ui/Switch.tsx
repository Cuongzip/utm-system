"use client";

import * as React from "react";
import * as SwitchPrimitives from "@radix-ui/react-switch";
import { cn } from "@/lib";

interface SwitchProps extends React.ComponentPropsWithoutRef<typeof SwitchPrimitives.Root> {
    label?: React.ReactNode;
    trackClassName?: string;
}

const CHAMFER_TRACK_OUTER_CLIP =
    "polygon(4px 0, calc(100% - 4px) 0, 100% 4px, 100% calc(100% - 4px), calc(100% - 4px) 100%, 4px 100%, 0 calc(100% - 4px), 0 4px)";

const CHAMFER_TRACK_INNER_CLIP =
    "polygon(3.5px 0, calc(100% - 3.5px) 0, 100% 3.5px, 100% calc(100% - 3.5px), calc(100% - 3.5px) 100%, 3.5px 100%, 0 calc(100% - 3.5px), 0 3.5px)";

const CHAMFER_THUMB_CLIP =
    "polygon(3px 0, calc(100% - 3px) 0, 100% 3px, 100% calc(100% - 3px), calc(100% - 3px) 100%, 3px 100%, 0 calc(100% - 3px), 0 3px)";

export const Switch = React.forwardRef<React.ElementRef<typeof SwitchPrimitives.Root>, SwitchProps>(
    ({ className, trackClassName, label, id, disabled, ...props }, ref) => {
        const generatedId = React.useId();
        const switchId = id || generatedId;

        const accessibleLabel =
            props["aria-label"] ?? (typeof label === "string" ? label : undefined);

        const switchElement = (
            <SwitchPrimitives.Root
                id={switchId}
                ref={ref}
                disabled={disabled}
                aria-label={accessibleLabel}
                className={cn(
                    "group peer inline-flex h-[20px] w-[38px] shrink-0 cursor-pointer p-[1px] transition-colors",
                    "bg-[#334155] hover:bg-slate-500",
                    "focus-visible:outline-none focus-visible:bg-slate-300",
                    "disabled:cursor-not-allowed disabled:opacity-50",
                    className
                )}
                style={{ clipPath: CHAMFER_TRACK_OUTER_CLIP }}
                {...props}
            >
                <span
                    className={cn(
                        "flex h-full w-full items-center p-[2px] transition-colors",
                        "bg-[#1e293b] group-data-[state=checked]:bg-slate-900 group-data-[state=unchecked]:bg-slate-800/90",
                        trackClassName
                    )}
                    style={{ clipPath: CHAMFER_TRACK_INNER_CLIP }}
                >
                    <SwitchPrimitives.Thumb
                        className={cn(
                            "pointer-events-none block h-[14px] w-[14px] shadow-xs transition-all duration-200 ease-in-out",
                            "data-[state=checked]:translate-x-[18px] data-[state=checked]:bg-white",
                            "data-[state=unchecked]:translate-x-0 data-[state=unchecked]:bg-slate-400"
                        )}
                        style={{ clipPath: CHAMFER_THUMB_CLIP }}
                    />
                </span>
            </SwitchPrimitives.Root>
        );

        if (!label) {
            return switchElement;
        }

        return (
            <label
                htmlFor={switchId}
                className={cn(
                    "inline-flex items-center gap-2 cursor-pointer select-none",
                    disabled && "cursor-not-allowed opacity-50"
                )}
            >
                <span className="font-mono text-[11px] font-bold tracking-wider text-[var(--color-text-primary)] uppercase select-none">
                    {label}
                </span>
                {switchElement}
            </label>
        );
    }
);

Switch.displayName = "Switch";
