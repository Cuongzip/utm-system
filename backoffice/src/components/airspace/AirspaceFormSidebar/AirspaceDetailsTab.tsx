"use client";

import { useMemo, useState } from "react";
import { useTranslations } from "next-intl";
import {
    CollapsibleFormSection,
    CustomSelect,
    FormInput,
    AutoGenInput,
    type SelectOption,
} from "@/components/ui";
import { DateTimePicker } from "@/components/ui/DateTimePicker";
import { cn } from "@/lib";
import {
    AIRSPACE_AUTHORITY_PURPOSES,
    AIRSPACE_REASONS,
    AIRSPACE_RESTRICTION,
    AIRSPACE_RESTRICTIONS,
    AIRSPACE_ZONE_STATUSES,
    AIRSPACE_ZONE_STATUS_LABELS,
    AIRSPACE_ZONE_TYPES,
    AIRSPACE_ZONE_TYPE_LABELS,
    DEFAULT_VERTICAL_REFERENCE,
    HUB_STATUS,
    VERTICAL_REFERENCE_TYPES,
    getDefaultEd269ForZoneType,
    type AirspaceAuthorityPurpose,
    type AirspaceReason,
    type AirspaceRestriction,
    type AirspaceZoneAuthority,
    type AirspaceZoneFormPayload,
    type AirspaceZoneStatus,
    type AirspaceZoneType,
    type Hub,
    type VerticalReferenceType,
} from "@/types";

interface AirspaceDetailsTabProps {
    readOnly?: boolean;
    formData: AirspaceZoneFormPayload;
    onFormChange: <K extends keyof AirspaceZoneFormPayload>(
        field: K,
        value: AirspaceZoneFormPayload[K]
    ) => void;
    isEdit: boolean;
    hubs: Hub[];
    fieldErrors: Record<string, string>;
    onClearFieldError: (field: string) => void;
}

export function AirspaceDetailsTab({
    readOnly = false,
    formData,
    onFormChange,
    isEdit = false,
    hubs = [],
    fieldErrors = {},
    onClearFieldError,
}: AirspaceDetailsTabProps) {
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
        onFormChange("authority", {
            ...(formData.authority ?? {}),
            [field]: value,
        });
        onClearFieldError(`authority.${String(field)}`);
    };

    const zoneTypeOptions: SelectOption[] = useMemo(
        () =>
            AIRSPACE_ZONE_TYPES.map((type) => ({
                value: type,
                label: t.has(`zoneTypes.${type}`)
                    ? t(`zoneTypes.${type}`)
                    : AIRSPACE_ZONE_TYPE_LABELS[type] || type,
            })),
        [t]
    );

    const restrictionOptions: SelectOption[] = useMemo(
        () =>
            AIRSPACE_RESTRICTIONS.map((item) => ({
                value: item,
                label: t(`restrictions.${item}`),
            })),
        [t]
    );

    const reasonOptions: SelectOption[] = useMemo(
        () =>
            AIRSPACE_REASONS.map((item) => ({
                value: item,
                label: t(`reasons.${item}`),
            })),
        [t]
    );

    const verticalRefOptions: SelectOption[] = useMemo(
        () =>
            VERTICAL_REFERENCE_TYPES.map((item) => ({
                value: item,
                label: t(`verticalReferences.${item}`),
            })),
        [t]
    );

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

    const zoneStatusOptions: SelectOption[] = useMemo(
        () =>
            AIRSPACE_ZONE_STATUSES.map((status) => ({
                value: status,
                label: t.has(`zoneStatuses.${status}`)
                    ? t(`zoneStatuses.${status}`)
                    : AIRSPACE_ZONE_STATUS_LABELS[status] || status,
            })),
        [t]
    );

    const hubOptions: SelectOption[] = useMemo(() => {
        const sorted = [...hubs].sort((a, b) => {
            const aInact = (a.status || "").toLowerCase() === HUB_STATUS.INACTIVE ? 1 : 0;
            const bInact = (b.status || "").toLowerCase() === HUB_STATUS.INACTIVE ? 1 : 0;
            if (aInact !== bInact) return aInact - bInact;
            return (a.code || "").localeCompare(b.code || "");
        });
        return [
            { value: "", label: t("editor.noneGeneral") },
            ...sorted.map((h) => ({
                value: h.id,
                label: h.name ? `${h.name} (${h.code || "HUB"})` : h.id,
            })),
        ];
    }, [hubs, t]);

    return (
        <div className="space-y-4">
            <AutoGenInput
                id="airspaceCode"
                label={t("editor.codeLabel")}
                showAutoGen={!isEdit && !readOnly}
                disabled={isEdit || readOnly}
                required={!isEdit}
                manualPlaceholder={t("editor.codePlaceholder")}
                value={formData.code ?? ""}
                onChange={(e) => {
                    onFormChange("code", e.target.value);
                    onClearFieldError("code");
                }}
                error={fieldErrors.code}
            />

            <FormInput
                id="airspaceName"
                label={t("editor.nameLabel")}
                required
                disabled={readOnly}
                placeholder={t("editor.namePlaceholder")}
                value={formData.name}
                onChange={(e) => {
                    onFormChange("name", e.target.value);
                    onClearFieldError("name");
                }}
                error={fieldErrors.name}
            />

            <div className="form-group">
                <label className="form-label" htmlFor="airspaceZoneType">
                    {t("editor.typeLabel")} <span className="text-red-600">*</span>
                </label>
                <CustomSelect
                    id="airspaceZoneType"
                    disabled={readOnly}
                    value={formData.zoneType}
                    onValueChange={(val: string) => {
                        const nextType = val as AirspaceZoneType;
                        const defaults = getDefaultEd269ForZoneType(nextType);
                        onFormChange("zoneType", nextType);
                        onFormChange("restriction", defaults.restriction);
                        onFormChange("reason", defaults.reason);
                        onClearFieldError("zoneType");
                        onClearFieldError("restriction");
                        onClearFieldError("reason");
                    }}
                    options={zoneTypeOptions}
                />
            </div>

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
                        value={
                            formData.reason ?? getDefaultEd269ForZoneType(formData.zoneType).reason
                        }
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
                            <span className="form-error-msg">
                                {fieldErrors.conditionExpression}
                            </span>
                        )}
                    </div>
                )}
            </div>

            <div className="form-group">
                <label className="form-label" htmlFor="airspaceStatus">
                    {t("editor.statusLabel")}
                </label>
                <CustomSelect
                    id="airspaceStatus"
                    disabled={readOnly}
                    value={formData.status}
                    onValueChange={(val: string) => {
                        onFormChange("status", val as AirspaceZoneStatus);
                        onClearFieldError("status");
                    }}
                    options={zoneStatusOptions}
                />
            </div>

            <div className="form-group">
                <label className="form-label" htmlFor="airspaceHub">
                    {t("editor.hubLabel")}
                </label>
                <CustomSelect
                    id="airspaceHub"
                    disabled={readOnly}
                    value={formData.hubId ?? ""}
                    onValueChange={(val: string) => {
                        onFormChange("hubId", val);
                        onClearFieldError("hubId");
                    }}
                    options={hubOptions}
                />
            </div>

            <div className="form-row-2">
                <FormInput
                    id="altitudeFloor"
                    label={t("editor.floorLabel")}
                    type="number"
                    min={0}
                    max={4999}
                    disabled={readOnly}
                    className="font-mono"
                    value={formData.altitudeFloor ?? 0}
                    onChange={(e) => {
                        onFormChange("altitudeFloor", Number(e.target.value));
                        onClearFieldError("altitudeFloor");
                    }}
                    error={fieldErrors.altitudeFloor}
                />

                <FormInput
                    id="altitudeCeiling"
                    label={t("editor.ceilingLabel")}
                    required
                    type="number"
                    min={10}
                    max={5000}
                    disabled={readOnly}
                    className="font-mono"
                    value={formData.altitudeCeiling ?? 120}
                    onChange={(e) => {
                        onFormChange("altitudeCeiling", Number(e.target.value));
                        onClearFieldError("altitudeCeiling");
                    }}
                    error={fieldErrors.altitudeCeiling}
                />
            </div>

            <div className="form-group">
                <label className="form-label" htmlFor="verticalReference">
                    {t("editor.verticalRefLabel")}
                </label>
                <CustomSelect
                    id="verticalReference"
                    disabled={readOnly}
                    value={formData.verticalReference ?? DEFAULT_VERTICAL_REFERENCE}
                    onValueChange={(val: string) => {
                        onFormChange("verticalReference", val as VerticalReferenceType);
                        onClearFieldError("verticalReference");
                    }}
                    options={verticalRefOptions}
                />
            </div>

            <div className="form-group">
                <label className="form-label">{t("editor.startLabel")}</label>
                <DateTimePicker
                    disabled={readOnly}
                    value={formData.effectiveStart ?? ""}
                    onChange={(val) => {
                        onFormChange("effectiveStart", val);
                        onClearFieldError("effectiveStart");
                    }}
                    placeholder={t("editor.startPlaceholder")}
                    error={Boolean(fieldErrors.effectiveStart)}
                />
                {fieldErrors.effectiveStart && (
                    <span className="form-error-msg">{fieldErrors.effectiveStart}</span>
                )}
            </div>

            <div className="form-group">
                <label className="form-label">{t("editor.endLabel")}</label>
                <DateTimePicker
                    disabled={readOnly}
                    value={formData.effectiveEnd ?? ""}
                    onChange={(val) => {
                        onFormChange("effectiveEnd", val);
                        onClearFieldError("effectiveEnd");
                    }}
                    placeholder={t("editor.endPlaceholder")}
                    error={Boolean(fieldErrors.effectiveEnd)}
                />
                {fieldErrors.effectiveEnd && (
                    <span className="form-error-msg">{fieldErrors.effectiveEnd}</span>
                )}
            </div>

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

            <div className="form-group">
                <label className="form-label" htmlFor="zoneDesc">
                    {t("editor.descLabel")}
                </label>
                <textarea
                    id="zoneDesc"
                    rows={3}
                    disabled={readOnly}
                    value={formData.description ?? ""}
                    onChange={(e) => {
                        onFormChange("description", e.target.value);
                        onClearFieldError("description");
                    }}
                    placeholder={t("editor.descPlaceholder")}
                    className="form-input utm-scroll resize-none"
                />
            </div>
        </div>
    );
}
