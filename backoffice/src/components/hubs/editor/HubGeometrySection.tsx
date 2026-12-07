"use client";

import { useMemo, useState } from "react";
import { useLocale, useTranslations } from "next-intl";
import { Controller, type Control, type FieldErrors, type UseFormRegister } from "react-hook-form";
import { CollapsibleFormSection, CustomSelect, FormInput } from "@/components/ui";
import { formatStatusFallback, translateStatusLabel, type AppLocale } from "@/i18n";
import { VERTIPORT_CLASSES, type HubFormPayload } from "@/types";
import { parseHubGeometryViolations } from "./hubGeometryViolations";

interface HubGeometrySectionProps {
    register: UseFormRegister<HubFormPayload>;
    control: Control<HubFormPayload>;
    errors: FieldErrors<HubFormPayload>;
    geometryCompliant?: boolean | null;
    geometryViolations?: string[] | null;
}

const NO_CLASS_SENTINEL = "__none__";

const GEOMETRY_FIELDS: readonly (keyof HubFormPayload)[] = [
    "vertiportClass",
    "controllingDimensionDM",
    "propulsionDimensionRdM",
    "tlofDiameterM",
    "fatoDiameterM",
    "safetyAreaWidthM",
    "dcaRadiusM",
    "approachBearingDeg",
    "departureBearingDeg",
    "surfaceSlopePct",
    "turbulenceHazardNotes",
    "windConeInstalled",
    "emiHazardPresent",
];

export function HubGeometrySection({
    register,
    control,
    errors,
    geometryCompliant,
    geometryViolations,
}: HubGeometrySectionProps) {
    const t = useTranslations("hubs.editor");
    const locale = useLocale() as AppLocale;
    const [expanded, setExpanded] = useState(false);

    const hasGeometryErrors = GEOMETRY_FIELDS.some((field) => Boolean(errors[field]));
    const isOpen = expanded || hasGeometryErrors;

    const parsedViolations = useMemo(
        () => parseHubGeometryViolations(geometryViolations, locale),
        [geometryViolations, locale]
    );

    const fieldHints = useMemo(() => {
        const map: Partial<Record<keyof HubFormPayload, string>> = {};
        for (const item of parsedViolations) {
            if (item.field && item.fieldHint && !map[item.field]) {
                map[item.field] = item.fieldHint;
            }
        }
        return map;
    }, [parsedViolations]);

    const unmappedViolations = useMemo(
        () => parsedViolations.filter((item) => !item.field),
        [parsedViolations]
    );

    const classOptions = [
        { label: "--", value: NO_CLASS_SENTINEL },
        ...VERTIPORT_CLASSES.map((cls) => ({
            value: cls,
            label: translateStatusLabel(cls, locale) ?? formatStatusFallback(cls),
        })),
    ];

    const statusBadge =
        geometryCompliant === false ? (
            <span className="text-[11px] font-sans font-semibold text-[var(--color-status-alert-text)] tabular-nums">
                {parsedViolations.length > 0
                    ? t("geometryFailBadge", { count: parsedViolations.length })
                    : t("geometryFailShort")}
            </span>
        ) : geometryCompliant === true ? (
            <span className="text-[11px] font-sans font-semibold text-[#047857]">
                {t("geometryPassShort")}
            </span>
        ) : null;

    return (
        <CollapsibleFormSection
            title={t("geometrySection")}
            open={isOpen}
            onToggle={() => setExpanded((prev) => !prev)}
            badge={statusBadge}
            contentClassName="flex flex-col gap-2.5"
        >
            {geometryCompliant === false && unmappedViolations.length > 0 && (
                <ul className="border-l-2 border-[var(--color-status-alert-text)] pl-2.5 space-y-0.5 text-[11px] font-sans text-[var(--color-status-alert-text)]">
                    {unmappedViolations.map((item) => (
                        <li key={item.id}>
                            {item.label}: {item.metric}
                        </li>
                    ))}
                </ul>
            )}

            <div className="form-group">
                <label className="form-label" htmlFor="vertiportClass">
                    {t("vertiportClass")}
                </label>
                <Controller
                    name="vertiportClass"
                    control={control}
                    render={({ field }) => (
                        <CustomSelect
                            id="vertiportClass"
                            value={field.value ?? NO_CLASS_SENTINEL}
                            onValueChange={(val: string) =>
                                field.onChange(val === NO_CLASS_SENTINEL ? undefined : val)
                            }
                            options={classOptions}
                        />
                    )}
                />
            </div>

            <div className="form-row-2">
                <FormInput
                    id="controllingDimensionDM"
                    label={t("controllingDimD")}
                    type="number"
                    step="any"
                    min={0.5}
                    inputMode="decimal"
                    placeholder="14.5"
                    className="font-mono tabular-nums"
                    error={errors.controllingDimensionDM?.message}
                    {...register("controllingDimensionDM", { valueAsNumber: true })}
                />
                <FormInput
                    id="propulsionDimensionRdM"
                    label={t("propulsionDimRd")}
                    type="number"
                    step="any"
                    min={0.2}
                    inputMode="decimal"
                    placeholder="3.2"
                    className="font-mono tabular-nums"
                    error={errors.propulsionDimensionRdM?.message}
                    {...register("propulsionDimensionRdM", { valueAsNumber: true })}
                />
            </div>

            <div className="form-row-2">
                <FormInput
                    id="tlofDiameterM"
                    label={t("tlofDiameterM")}
                    type="number"
                    step="any"
                    min={1}
                    inputMode="decimal"
                    placeholder="15.0"
                    className="font-mono tabular-nums"
                    error={errors.tlofDiameterM?.message}
                    hint={fieldHints.tlofDiameterM}
                    {...register("tlofDiameterM", { valueAsNumber: true })}
                />
                <FormInput
                    id="fatoDiameterM"
                    label={t("fatoDiameterM")}
                    type="number"
                    step="any"
                    min={1}
                    inputMode="decimal"
                    placeholder="29.0"
                    className="font-mono tabular-nums"
                    error={errors.fatoDiameterM?.message}
                    hint={fieldHints.fatoDiameterM}
                    {...register("fatoDiameterM", { valueAsNumber: true })}
                />
            </div>

            <div className="form-row-2">
                <FormInput
                    id="safetyAreaWidthM"
                    label={t("safetyAreaWidthM")}
                    type="number"
                    step="any"
                    min={0.1}
                    inputMode="decimal"
                    placeholder="3.6"
                    className="font-mono tabular-nums"
                    error={errors.safetyAreaWidthM?.message}
                    hint={fieldHints.safetyAreaWidthM}
                    {...register("safetyAreaWidthM", { valueAsNumber: true })}
                />
                <FormInput
                    id="dcaRadiusM"
                    label={t("dcaRadiusM")}
                    type="number"
                    step="any"
                    min={1}
                    inputMode="decimal"
                    placeholder="22.0"
                    className="font-mono tabular-nums"
                    error={errors.dcaRadiusM?.message}
                    hint={fieldHints.dcaRadiusM}
                    {...register("dcaRadiusM", { valueAsNumber: true })}
                />
            </div>

            <div className="form-row-2">
                <FormInput
                    id="approachBearingDeg"
                    label={t("approachBearingDeg")}
                    type="number"
                    step="any"
                    min={0}
                    max={359.9}
                    inputMode="decimal"
                    placeholder="90"
                    className="font-mono tabular-nums"
                    error={errors.approachBearingDeg?.message}
                    hint={fieldHints.approachBearingDeg}
                    {...register("approachBearingDeg", { valueAsNumber: true })}
                />
                <FormInput
                    id="departureBearingDeg"
                    label={t("departureBearingDeg")}
                    type="number"
                    step="any"
                    min={0}
                    max={359.9}
                    inputMode="decimal"
                    placeholder="270"
                    className="font-mono tabular-nums"
                    error={errors.departureBearingDeg?.message}
                    {...register("departureBearingDeg", { valueAsNumber: true })}
                />
            </div>

            <FormInput
                id="surfaceSlopePct"
                label={t("surfaceSlopePct")}
                type="number"
                step="any"
                min={0}
                max={10}
                inputMode="decimal"
                placeholder="1.5"
                className="font-mono tabular-nums"
                error={errors.surfaceSlopePct?.message}
                hint={fieldHints.surfaceSlopePct}
                {...register("surfaceSlopePct", { valueAsNumber: true })}
            />

            <div className="form-group">
                <label className="form-label" htmlFor="turbulenceHazardNotes">
                    {t("turbulenceHazardNotes")}
                </label>
                <textarea
                    id="turbulenceHazardNotes"
                    rows={2}
                    placeholder={t("turbulencePlaceholder")}
                    className="form-input utm-scroll resize-none text-xs font-sans"
                    {...register("turbulenceHazardNotes")}
                />
            </div>

            <div className="flex flex-col gap-1.5 pt-0.5">
                <label
                    htmlFor="windConeInstalled"
                    className="min-h-11 lg:min-h-0 py-1 flex items-start gap-2.5 text-xs font-sans cursor-pointer select-none"
                >
                    <input
                        id="windConeInstalled"
                        type="checkbox"
                        className="mt-0.5 w-4 h-4 rounded border-slate-300 accent-[var(--color-accent)] cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] shrink-0"
                        {...register("windConeInstalled")}
                    />
                    <span className="min-w-0 flex-1">
                        <span className="block font-medium text-[var(--color-text-primary)] leading-snug">
                            {t("windConeInstalled")}
                        </span>
                        {fieldHints.windConeInstalled && (
                            <span className="form-error-msg">{fieldHints.windConeInstalled}</span>
                        )}
                    </span>
                </label>
                <label
                    htmlFor="emiHazardPresent"
                    className="min-h-11 lg:min-h-0 py-1 flex items-start gap-2.5 text-xs font-sans cursor-pointer select-none"
                >
                    <input
                        id="emiHazardPresent"
                        type="checkbox"
                        className="mt-0.5 w-4 h-4 rounded border-slate-300 accent-[var(--color-accent)] cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] shrink-0"
                        {...register("emiHazardPresent")}
                    />
                    <span className="min-w-0 flex-1">
                        <span className="block font-medium text-[var(--color-text-primary)] leading-snug">
                            {t("emiHazardPresent")}
                        </span>
                        {fieldHints.emiHazardPresent && (
                            <span className="form-error-msg">{fieldHints.emiHazardPresent}</span>
                        )}
                    </span>
                </label>
            </div>
        </CollapsibleFormSection>
    );
}
