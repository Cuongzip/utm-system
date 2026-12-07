"use client";

import { useMemo, useState } from "react";
import { useLocale, useTranslations } from "next-intl";
import { Controller, type Control, type FieldErrors, type UseFormRegister } from "react-hook-form";
import { AlertTriangle, CheckCircle2, ChevronDown } from "lucide-react";
import { CustomSelect, FormInput, TacticalCallout } from "@/components/ui";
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

export function HubGeometrySection({
    register,
    control,
    errors,
    geometryCompliant,
    geometryViolations,
}: HubGeometrySectionProps) {
    const t = useTranslations("hubs.editor");
    const locale = useLocale() as AppLocale;
    const [showViolations, setShowViolations] = useState(false);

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

    const classOptions = [
        { label: "--", value: NO_CLASS_SENTINEL },
        ...VERTIPORT_CLASSES.map((cls) => ({
            value: cls,
            label: translateStatusLabel(cls, locale) ?? formatStatusFallback(cls),
        })),
    ];

    return (
        <section className="flex flex-col gap-2.5 pt-3 border-t border-slate-100">
            <h3 className="text-[11px] font-sans font-bold uppercase tracking-wider text-[var(--color-text-muted)]">
                {t("geometrySection")}
            </h3>

            {geometryCompliant === false && (
                <div className="rounded-md border border-slate-200 bg-white overflow-hidden">
                    <div className="flex items-center justify-between gap-2 px-3 py-2">
                        <div className="flex items-center gap-2 min-w-0">
                            <AlertTriangle
                                className="w-4 h-4 shrink-0 text-red-600"
                                aria-hidden="true"
                            />
                            <div className="min-w-0">
                                <p className="text-xs font-sans font-semibold text-slate-900 leading-tight truncate">
                                    {t("geometryFailHeading")}
                                </p>
                                {parsedViolations.length > 0 && (
                                    <p className="text-[11px] font-sans text-[var(--color-text-muted)] leading-tight mt-0.5">
                                        {t("geometryFailSummary", {
                                            count: parsedViolations.length,
                                        })}
                                    </p>
                                )}
                            </div>
                        </div>
                        {parsedViolations.length > 0 && (
                            <button
                                type="button"
                                onClick={() => setShowViolations((prev) => !prev)}
                                aria-expanded={showViolations}
                                className="inline-flex items-center gap-1 shrink-0 rounded px-2 py-1 text-[11px] font-sans font-medium text-slate-700 hover:bg-slate-100 transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]"
                            >
                                <span>
                                    {showViolations
                                        ? t("geometryHideDetails")
                                        : t("geometryShowDetails")}
                                </span>
                                <ChevronDown
                                    className={`w-3.5 h-3.5 transition-transform motion-reduce:transition-none ${
                                        showViolations ? "rotate-180" : ""
                                    }`}
                                    aria-hidden="true"
                                />
                            </button>
                        )}
                    </div>

                    {showViolations && parsedViolations.length > 0 && (
                        <div className="grid grid-cols-1 sm:grid-cols-2 gap-1.5 px-3 pb-2.5 pt-2 border-t border-slate-100 bg-slate-50/70">
                            {parsedViolations.map((item) => (
                                <div
                                    key={item.id}
                                    className="flex items-baseline justify-between gap-2 rounded border border-slate-200/80 bg-white px-2 py-1 text-[11px] font-sans"
                                >
                                    <span className="text-[var(--color-text-muted)] truncate">
                                        {item.label}
                                    </span>
                                    <span className="font-medium text-red-600 tabular-nums shrink-0">
                                        {item.metric}
                                    </span>
                                </div>
                            ))}
                        </div>
                    )}
                </div>
            )}

            {geometryCompliant === true && (
                <TacticalCallout
                    tone="success"
                    icon={CheckCircle2}
                    title={t("geometryPassSummary")}
                />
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
                    error={errors.tlofDiameterM?.message ?? fieldHints.tlofDiameterM}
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
                    error={errors.fatoDiameterM?.message ?? fieldHints.fatoDiameterM}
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
                    error={errors.safetyAreaWidthM?.message ?? fieldHints.safetyAreaWidthM}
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
                    error={errors.dcaRadiusM?.message ?? fieldHints.dcaRadiusM}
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
                    error={errors.approachBearingDeg?.message ?? fieldHints.approachBearingDeg}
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
                error={errors.surfaceSlopePct?.message ?? fieldHints.surfaceSlopePct}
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

            <div className="flex flex-col gap-1 pt-0.5">
                <label
                    htmlFor="windConeInstalled"
                    className="min-h-11 lg:min-h-0 flex items-center justify-between gap-2 text-xs font-sans text-[var(--color-text-secondary)] cursor-pointer select-none"
                >
                    <span className="flex items-center gap-2">
                        <input
                            id="windConeInstalled"
                            type="checkbox"
                            className="w-4 h-4 rounded border-slate-300 accent-[var(--color-accent)] cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]"
                            {...register("windConeInstalled")}
                        />
                        <span>{t("windConeInstalled")}</span>
                    </span>
                    {fieldHints.windConeInstalled && (
                        <span className="text-[11px] font-medium text-red-600 shrink-0">
                            {fieldHints.windConeInstalled}
                        </span>
                    )}
                </label>
                <label
                    htmlFor="emiHazardPresent"
                    className="min-h-11 lg:min-h-0 flex items-center justify-between gap-2 text-xs font-sans text-[var(--color-text-secondary)] cursor-pointer select-none"
                >
                    <span className="flex items-center gap-2">
                        <input
                            id="emiHazardPresent"
                            type="checkbox"
                            className="w-4 h-4 rounded border-slate-300 accent-[var(--color-accent)] cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]"
                            {...register("emiHazardPresent")}
                        />
                        <span>{t("emiHazardPresent")}</span>
                    </span>
                    {fieldHints.emiHazardPresent && (
                        <span className="text-[11px] font-medium text-red-600 shrink-0">
                            {fieldHints.emiHazardPresent}
                        </span>
                    )}
                </label>
            </div>
        </section>
    );
}
