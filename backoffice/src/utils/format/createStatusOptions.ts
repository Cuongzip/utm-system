import type { SelectOption } from "@/components/ui";
import {
    formatStatusFallback,
    getCurrentLocale,
    MESSAGES,
    translateStatusLabel,
    type AppLocale,
} from "@/i18n";

export function createStatusOptions<T extends string>(
    statuses: readonly T[],
    labels?: Partial<Record<T, string>>,
    allLabel?: string,
    localeOverride?: AppLocale
): SelectOption[] {
    const locale = localeOverride ?? getCurrentLocale();
    const resolvedAllLabel = allLabel ?? MESSAGES[locale].common.allStatuses;

    return [
        { value: "all", label: resolvedAllLabel },
        ...statuses.map((status) => ({
            value: status,
            label:
                labels?.[status] ??
                translateStatusLabel(status, locale) ??
                formatStatusFallback(status),
        })),
    ];
}
