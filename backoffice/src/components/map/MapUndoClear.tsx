"use client";

import { useTranslations } from "next-intl";
import { Undo2, Trash2 } from "lucide-react";

interface MapUndoClearProps {
    onUndo: () => void;
    onClear: () => void;
    disabled: boolean;
}

export function MapUndoClear({ onUndo, onClear, disabled }: MapUndoClearProps) {
    const t = useTranslations("map");
    return (
        <div className="flex items-center h-[34px] gap-1 p-1 chamfer-border-xs [--chamfer-bg:var(--color-surface-card)]">
            <button
                type="button"
                onClick={onUndo}
                disabled={disabled}
                className="inline-flex items-center gap-1 px-2 py-1 text-xs font-semibold chamfer-xs text-[var(--color-text-secondary)] hover:bg-[var(--color-surface-base)] disabled:text-[var(--color-text-muted)] disabled:opacity-65 disabled:hover:bg-transparent disabled:cursor-not-allowed cursor-pointer transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]"
                title={t("undoTitle")}
            >
                <Undo2 className="w-3.5 h-3.5" aria-hidden="true" />
                <span>{t("undo")}</span>
            </button>
            <button
                type="button"
                onClick={onClear}
                disabled={disabled}
                className="inline-flex items-center gap-1 px-2 py-1 text-xs font-semibold chamfer-xs text-red-700 hover:bg-red-50 disabled:text-[var(--color-text-muted)] disabled:opacity-65 disabled:hover:bg-transparent disabled:cursor-not-allowed cursor-pointer transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]"
                title={t("clearTitle")}
            >
                <Trash2 className="w-3.5 h-3.5" aria-hidden="true" />
                <span>{t("clear")}</span>
            </button>
        </div>
    );
}
