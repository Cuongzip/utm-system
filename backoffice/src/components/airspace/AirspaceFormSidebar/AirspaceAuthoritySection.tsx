import { useMemo, useState } from "react";
import { useTranslations } from "next-intl";
import {
    CollapsibleFormSection,
    CustomSelect,
    FormInput,
    type SelectOption,
} from "@/components/ui";
import {
    AIRSPACE_AUTHORITY_PURPOSES,
    type AirspaceAuthorityPurpose,
    type AirspaceZoneAuthority,
    type AirspaceZoneFormPayload,
} from "@/types";

interface AirspaceAuthoritySectionProps {
    readOnly: boolean;
    formData: AirspaceZoneFormPayload;
    onFormChange: <K extends keyof AirspaceZoneFormPayload>(
        field: K,
        value: AirspaceZoneFormPayload[K]
    ) => void;
    fieldErrors: Record<string, string>;
    onClearFieldError: (field: string) => void;
}

export function AirspaceAuthoritySection({
    readOnly,
    formData,
    onFormChange,
    fieldErrors,
    onClearFieldError,
}: AirspaceAuthoritySectionProps) {
    const t = useTranslations("airspace");

    const hasAuthorityData = Boolean(
        formData.authority &&
        Object.values(formData.authority).some((v) => v !== undefined && String(v).trim() !== "")
    );
    const hasAuthorityErrors = Object.keys(fieldErrors).some((k) => k.startsWith("authority"));
    const [authorityExpanded, setAuthorityExpanded] = useState<boolean | null>(null);
    const showAuthority = hasAuthorityErrors || (authorityExpanded ?? hasAuthorityData);

    const updateAuthority = <K extends keyof AirspaceZoneAuthority>(
        field: K,
        value: AirspaceZoneAuthority[K]
    ) => {
        onFormChange("authority", { ...(formData.authority ?? {}), [field]: value });
        onClearFieldError(`authority.${String(field)}`);
    };

    const authorityPurposeOptions: SelectOption[] = useMemo(
        () => [
            { value: "", label: t("editor.authorityPurposeNone") },
            ...AIRSPACE_AUTHORITY_PURPOSES.map((item) => ({
                value: item,
                label: t(`authorityPurposes.${item}`),
            })),
        ],
        [t]
    );

    return (
        <CollapsibleFormSection
            title={t("editor.authoritySection")}
            open={showAuthority}
            onToggle={() => setAuthorityExpanded((prev) => !(prev ?? hasAuthorityData))}
        >
            <FormInput
                id="authorityName"
                label={t("editor.authorityNameLabel")}
                disabled={readOnly}
                placeholder={t("editor.authorityNamePlaceholder")}
                value={formData.authority?.name ?? ""}
                onChange={(e) => updateAuthority("name", e.target.value)}
                error={fieldErrors["authority.name"]}
            />

            <FormInput
                id="authorityService"
                label={t("editor.authorityServiceLabel")}
                disabled={readOnly}
                placeholder={t("editor.authorityServicePlaceholder")}
                value={formData.authority?.service ?? ""}
                onChange={(e) => updateAuthority("service", e.target.value)}
                error={fieldErrors["authority.service"]}
            />

            <div className="form-row-2">
                <div className="form-group">
                    <label className="form-label" htmlFor="authorityPurpose">
                        {t("editor.authorityPurposeLabel")}
                    </label>
                    <CustomSelect
                        id="authorityPurpose"
                        disabled={readOnly}
                        value={formData.authority?.purpose ?? ""}
                        onValueChange={(val: string) =>
                            updateAuthority(
                                "purpose",
                                (val || undefined) as AirspaceAuthorityPurpose | undefined
                            )
                        }
                        options={authorityPurposeOptions}
                    />
                </div>

                <FormInput
                    id="authorityIntervalBefore"
                    label={t("editor.authorityIntervalLabel")}
                    disabled={readOnly}
                    placeholder={t("editor.authorityIntervalPlaceholder")}
                    className="font-mono"
                    value={formData.authority?.intervalBefore ?? ""}
                    onChange={(e) => updateAuthority("intervalBefore", e.target.value)}
                    error={fieldErrors["authority.intervalBefore"]}
                />
            </div>

            <div className="form-row-2">
                <FormInput
                    id="authorityContactName"
                    label={t("editor.authorityContactLabel")}
                    disabled={readOnly}
                    value={formData.authority?.contactName ?? ""}
                    onChange={(e) => updateAuthority("contactName", e.target.value)}
                    error={fieldErrors["authority.contactName"]}
                />

                <FormInput
                    id="authorityPhone"
                    label={t("editor.authorityPhoneLabel")}
                    disabled={readOnly}
                    className="font-mono"
                    value={formData.authority?.phone ?? ""}
                    onChange={(e) => updateAuthority("phone", e.target.value)}
                    error={fieldErrors["authority.phone"]}
                />
            </div>

            <div className="form-row-2">
                <FormInput
                    id="authorityEmail"
                    label={t("editor.authorityEmailLabel")}
                    disabled={readOnly}
                    type="email"
                    value={formData.authority?.email ?? ""}
                    onChange={(e) => updateAuthority("email", e.target.value)}
                    error={fieldErrors["authority.email"]}
                />

                <FormInput
                    id="authoritySiteUrl"
                    label={t("editor.authoritySiteUrlLabel")}
                    disabled={readOnly}
                    type="url"
                    value={formData.authority?.siteUrl ?? ""}
                    onChange={(e) => updateAuthority("siteUrl", e.target.value)}
                    error={fieldErrors["authority.siteUrl"]}
                />
            </div>
        </CollapsibleFormSection>
    );
}
