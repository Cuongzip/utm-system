import { useTranslations } from "next-intl";
import { Undo2, Trash2 } from "lucide-react";
import { Tooltip } from "@/components/ui";

interface MapUndoClearProps {
    onUndo: () => void;
    onClear: () => void;
    disabled: boolean;
}

export function MapUndoClear({ onUndo, onClear, disabled }: MapUndoClearProps) {
    const t = useTranslations("map");
    return (
        <div className="inline-flex items-center h-8 gap-0.5 p-0.5 chamfer-border-xs [--chamfer-bg:var(--color-surface-card)] shrink-0">
            <Tooltip content={t("undoTitle")} side="bottom">
                <button
                    type="button"
                    onClick={onUndo}
                    disabled={disabled}
                    aria-label={t("undoTitle")}
                    className="min-h-11 min-w-11 lg:min-h-0 lg:min-w-0 lg:w-7 lg:h-full inline-flex items-center justify-center chamfer-xs text-[var(--color-text-secondary)] hover:bg-[var(--color-surface-panel)] hover:text-[var(--color-text-primary)] disabled:text-[var(--color-text-muted)] disabled:opacity-55 disabled:hover:bg-transparent disabled:cursor-not-allowed cursor-pointer transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]"
                >
                    <Undo2 className="w-3.5 h-3.5" aria-hidden="true" />
                </button>
            </Tooltip>
            <Tooltip content={t("clearTitle")} side="bottom">
                <button
                    type="button"
                    onClick={onClear}
                    disabled={disabled}
                    aria-label={t("clearTitle")}
                    className="min-h-11 min-w-11 lg:min-h-0 lg:min-w-0 lg:w-7 lg:h-full inline-flex items-center justify-center chamfer-xs text-[var(--color-status-alert-text)] hover:bg-[var(--color-status-alert-bg)] disabled:text-[var(--color-text-muted)] disabled:opacity-55 disabled:hover:bg-transparent disabled:cursor-not-allowed cursor-pointer transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]"
                >
                    <Trash2 className="w-3.5 h-3.5" aria-hidden="true" />
                </button>
            </Tooltip>
        </div>
    );
}
