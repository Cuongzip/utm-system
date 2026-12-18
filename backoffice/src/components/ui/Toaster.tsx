"use client";

import { Toaster as SonnerToaster } from "sonner";
import { X } from "lucide-react";
import { cn } from "@/lib";
import { getStatusDotClass } from "./StatusBadge";

function ToastStatusDot({ status }: { status: string }) {
    return (
        <span
            className={cn("w-1.5 h-1.5 rounded-full shrink-0", getStatusDotClass(status))}
            aria-hidden="true"
        />
    );
}

export function Toaster() {
    return (
        <SonnerToaster
            position="top-right"
            duration={4000}
            expand
            gap={10}
            visibleToasts={3}
            closeButton
            richColors={false}
            offset={16}
            icons={{
                success: <ToastStatusDot status="online" />,
                error: <ToastStatusDot status="alert" />,
                info: <ToastStatusDot status="info" />,
                warning: <ToastStatusDot status="warning" />,
                close: <X className="w-3.5 h-3.5" aria-hidden="true" />,
            }}
            toastOptions={{
                classNames: {
                    toast: "utm-chamfer-toast p-3 pr-11 text-xs font-sans flex items-center gap-2.5 w-[356px] max-w-[calc(100vw-2rem)] text-[var(--color-text-primary)]",
                    title: "text-xs font-sans font-semibold text-[var(--color-text-primary)] leading-snug",
                    description: "text-[11px] font-sans text-[var(--color-text-muted)] mt-0.5",
                    closeButton: "utm-toast-close",
                },
            }}
        />
    );
}
