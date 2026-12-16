import { useMemo } from "react";
import { useTranslations } from "next-intl";
import { CustomSelect, type SelectOption } from "@/components/ui";
import { cn } from "@/lib";
import {
    AIRSPACE_REASONS,
    AIRSPACE_RESTRICTION,
    AIRSPACE_RESTRICTIONS,
    getDefaultEd269ForZoneType,
    type AirspaceReason,
    type AirspaceRestriction,
    type AirspaceZoneFormPayload,
} from "@/types";

interface AirspaceEd269SectionProps {
    readOnly: boolean;
    formData: AirspaceZoneFormPayload;
    onFormChange: <K extends keyof AirspaceZoneFormPayload>(
        field: K,
        value: AirspaceZoneFormPayload[K]
    ) => void;
    fieldErrors: Record<string, string>;
    onClearFieldError: (field: string) => void;
}

export function AirspaceEd269Section({
    readOnly,
    formData,
    onFormChange,
    fieldErrors,
    onClearFieldError,
}: AirspaceEd269SectionProps) {
    const t = useTranslations("airspace");

    const restrictionOptions: SelectOption[] = useMemo(
        () =>
            AIRSPACE_RESTRICTIONS.map((item) => ({
                value: item,
                label: t(`restrictions.${item}`),
            })),
        [t]
    );
    const reasonOptions: SelectOption[] = useMemo(
        () => AIRSPACE_REASONS.map((item) => ({ value: item, label: t(`reasons.${item}`) })),
        [t]
    );

    return (
        <div className="pt-2 border-t border-[var(--color-border-default)] space-y-3">
            <span className="block text-[11px] font-sans font-bold uppercase tracking-wider text-[var(--color-text-muted)]">
                {t("editor.ed269Section")}
            </span>

            <div className="form-group">
                <label className="form-label" htmlFor="airspaceRestriction">
                    {t("editor.restrictionLabel")}
                </label>
                <CustomSelect
                    id="airspaceRestriction"
                    disabled={readOnly}
                    value={
                        formData.restriction ??
                        getDefaultEd269ForZoneType(formData.zoneType).restriction
                    }
                    onValueChange={(val: string) => {
                        onFormChange("restriction", val as AirspaceRestriction);
                        onClearFieldError("restriction");
                    }}
                    options={restrictionOptions}
                />
            </div>

            <div className="form-group">
                <label className="form-label" htmlFor="airspaceReason">
                    {t("editor.reasonLabel")}
                </label>
                <CustomSelect
                    id="airspaceReason"
                    disabled={readOnly}
                    value={formData.reason ?? getDefaultEd269ForZoneType(formData.zoneType).reason}
                    onValueChange={(val: string) => {
                        onFormChange("reason", val as AirspaceReason);
                        onClearFieldError("reason");
                    }}
                    options={reasonOptions}
                />
            </div>

            {formData.restriction === AIRSPACE_RESTRICTION.CONDITIONAL && (
                <div className="form-group">
                    <label className="form-label" htmlFor="conditionExpression">
                        {t("editor.conditionExprLabel")}
                    </label>
                    <textarea
                        id="conditionExpression"
                        rows={2}
                        disabled={readOnly}
                        value={formData.conditionExpression ?? ""}
                        onChange={(e) => {
                            onFormChange("conditionExpression", e.target.value);
                            onClearFieldError("conditionExpression");
                        }}
                        placeholder={t("editor.conditionExprPlaceholder")}
                        className={cn(
                            "form-input font-mono text-xs utm-scroll resize-none",
                            fieldErrors.conditionExpression && "form-input-error"
                        )}
                    />
                    {fieldErrors.conditionExpression && (
                        <span className="form-error-msg">{fieldErrors.conditionExpression}</span>
                    )}
                </div>
            )}
        </div>
    );
}
