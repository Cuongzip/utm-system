import { useTranslations } from "next-intl";
import { X } from "lucide-react";
import { CustomSelect, type SelectOption } from "@/components/ui";

interface IncidentsFilterBarProps {
    statusFilter: string;
    severityFilter: string;
    typeFilter: string;
    statusOptions: SelectOption[];
    severityOptions: SelectOption[];
    typeOptions: SelectOption[];
    hasActiveFilters: boolean;
    totalItems: number;
    onStatusChange: (value: string) => void;
    onSeverityChange: (value: string) => void;
    onTypeChange: (value: string) => void;
    onReset: () => void;
}

export function IncidentsFilterBar({
    statusFilter,
    severityFilter,
    typeFilter,
    statusOptions,
    severityOptions,
    typeOptions,
    hasActiveFilters,
    totalItems,
    onStatusChange,
    onSeverityChange,
    onTypeChange,
    onReset,
}: IncidentsFilterBarProps) {
    const t = useTranslations("emergency");
    const tCommon = useTranslations("common");

    return (
        <div className="flex flex-wrap items-center gap-2.5 w-full">
            <div className="w-full sm:w-44">
                <CustomSelect
                    id="filter-incident-status"
                    ariaLabel={t("incidentsPage.filterStatusAria")}
                    value={statusFilter}
                    onValueChange={onStatusChange}
                    options={statusOptions}
                    placeholder={tCommon("status")}
                    className="h-[34px] text-xs font-medium border-[var(--color-border-strong)] bg-[var(--color-surface-panel)] rounded-md"
                />
            </div>

            <div className="w-full sm:w-40">
                <CustomSelect
                    id="filter-incident-severity"
                    ariaLabel={t("incidentsPage.filterSeverityAria")}
                    value={severityFilter}
                    onValueChange={onSeverityChange}
                    options={severityOptions}
                    placeholder={t("incidentsPage.severityPlaceholder")}
                    className="h-[34px] text-xs font-medium border-[var(--color-border-strong)] bg-[var(--color-surface-panel)] rounded-md"
                />
            </div>

            <div className="w-full sm:w-52">
                <CustomSelect
                    id="filter-incident-type"
                    ariaLabel={t("incidentsPage.filterTypeAria")}
                    value={typeFilter}
                    onValueChange={onTypeChange}
                    options={typeOptions}
                    placeholder={t("incidentsPage.typePlaceholder")}
                    className="h-[34px] text-xs font-medium border-[var(--color-border-strong)] bg-[var(--color-surface-panel)] rounded-md"
                />
            </div>

            {hasActiveFilters && (
                <button
                    type="button"
                    onClick={onReset}
                    className="inline-flex items-center gap-1 h-[34px] px-2.5 text-xs font-medium text-[var(--color-text-secondary)] hover:text-[var(--color-text-primary)] chamfer-border-xs [--chamfer-bg:var(--color-surface-panel)] hover:[--chamfer-bg:var(--color-surface-card)] hover:[--chamfer-border:var(--color-border-dark)] transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]"
                >
                    <X className="w-3.5 h-3.5" aria-hidden="true" />
                    <span>{tCommon("clear")}</span>
                </button>
            )}

            <div className="sm:ml-auto text-xs font-mono text-slate-500 tabular-nums">
                {totalItems === 1
                    ? t("incidentsPage.countSingle")
                    : t("incidentsPage.countPlural", { count: totalItems })}
            </div>
        </div>
    );
}
