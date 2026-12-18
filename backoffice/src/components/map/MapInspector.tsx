import React, { useEffect } from "react";
import { useTranslations } from "next-intl";
import { X } from "lucide-react";
import { Tooltip } from "@/components/ui";
import { cn } from "@/lib";

interface MapInspectorMetaItem {
    label: string;
    value: React.ReactNode;
    subValue?: React.ReactNode;
}

interface MapInspectorProps {
    code?: string;
    title?: React.ReactNode;
    badge?: React.ReactNode;
    metaItems?: MapInspectorMetaItem[];
    actions?: React.ReactNode;
    onClose: () => void;
}

export function MapInspector({
    code,
    title,
    badge,
    metaItems = [],
    actions,
    onClose,
}: MapInspectorProps) {
    const t = useTranslations("map");

    useEffect(() => {
        const onKeyDown = (e: KeyboardEvent) => {
            if (e.key !== "Escape") return;
            if (
                document.querySelector(
                    '[role="dialog"][data-state="open"], [role="alertdialog"][data-state="open"]'
                )
            ) {
                return;
            }
            onClose();
        };
        document.addEventListener("keydown", onKeyDown);
        return () => document.removeEventListener("keydown", onKeyDown);
    }, [onClose]);

    const gridClass =
        metaItems.length === 3
            ? "grid-cols-[minmax(0,1.45fr)_minmax(0,1fr)_minmax(0,1fr)]"
            : metaItems.length === 2
              ? "grid-cols-2"
              : metaItems.length >= 4
                ? "grid-cols-2 sm:grid-cols-4"
                : "grid-cols-1";

    return (
        <div
            role="region"
            aria-label={typeof title === "string" ? title : code || t("closeInspector")}
            className="absolute bottom-3 left-3 right-3 z-[var(--z-map-hud-active)] chamfer-sm p-[1px] bg-slate-500/80 shadow-xl"
        >
            <div className="chamfer-sm bg-[#1E293B]/96 text-slate-100 flex flex-col">
                {(code || title || badge || actions) && (
                    <div className="px-3.5 py-2.5 flex items-start justify-between gap-3">
                        <div className="flex flex-col gap-1 min-w-0 flex-1">
                            {(code || badge) && (
                                <div className="flex items-center gap-2 flex-wrap">
                                    {code && (
                                        <span className="px-1.5 py-0.5 chamfer-xs bg-[#334155] font-mono text-[11px] font-semibold text-white tracking-wide leading-none">
                                            {code}
                                        </span>
                                    )}
                                    {badge}
                                </div>
                            )}
                            {title && (
                                <span className="text-[13px] font-semibold text-slate-100 leading-snug truncate">
                                    {title}
                                </span>
                            )}
                        </div>

                        <div className="flex items-center gap-1.5 shrink-0">
                            {actions}
                            <Tooltip content={t("closeInspector")} side="left">
                                <button
                                    type="button"
                                    onClick={onClose}
                                    className="min-h-11 min-w-11 lg:min-h-0 lg:min-w-0 lg:w-7 lg:h-7 chamfer-xs flex items-center justify-center text-slate-300 hover:text-white hover:bg-[#334155] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-slate-300 transition-colors shrink-0"
                                    aria-label={t("closeInspector")}
                                >
                                    <X className="w-4 h-4" aria-hidden="true" />
                                </button>
                            </Tooltip>
                        </div>
                    </div>
                )}

                {metaItems.length > 0 && (
                    <div className="border-t border-slate-700/80 px-3.5 py-2.5">
                        <div className={cn("grid divide-x divide-slate-700/80", gridClass)}>
                            {metaItems.map((item, idx) => (
                                <div
                                    key={idx}
                                    className="px-3 first:pl-0 last:pr-0 flex flex-col gap-0.5 min-w-0"
                                >
                                    <span className="text-[10px] font-sans uppercase tracking-wider text-slate-300 leading-tight truncate">
                                        {item.label}
                                    </span>
                                    <span className="text-xs font-mono font-semibold text-white tabular-nums truncate">
                                        {item.value}
                                    </span>
                                    {item.subValue && (
                                        <span className="text-[11px] font-mono text-slate-300 tabular-nums truncate">
                                            {item.subValue}
                                        </span>
                                    )}
                                </div>
                            ))}
                        </div>
                    </div>
                )}
            </div>
        </div>
    );
}
