"use client";

import { useLocale, useTranslations } from "next-intl";
import { Controller, type Control, type FieldErrors, type UseFormRegister } from "react-hook-form";
import { AlertTriangle, CheckCircle2 } from "lucide-react";
import { CustomSelect, FormInput, TacticalCallout } from "@/components/ui";
import { formatStatusFallback, translateStatusLabel, type AppLocale } from "@/i18n";
import { VERTIPORT_CLASSES, type HubFormPayload } from "@/types";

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
                <TacticalCallout
                    tone="critical"
                    icon={AlertTriangle}
                    title={t("geometryFailHeading")}
                >
                    {geometryViolations && geometryViolations.length > 0 && (
                        <ul className="list-disc pl-4 space-y-0.5 text-xs font-sans text-[var(--color-text-secondary)]">
                            {geometryViolations.map((violation, idx) => (
                                <li key={`${idx}-${violation}`}>{violation}</li>
                            ))}
                        </ul>
                    )}
                </TacticalCallout>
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
                    error={errors.tlofDiameterM?.message}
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
                    error={errors.fatoDiameterM?.message}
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
                    error={errors.safetyAreaWidthM?.message}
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
                    error={errors.dcaRadiusM?.message}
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
                    error={errors.approachBearingDeg?.message}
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
                error={errors.surfaceSlopePct?.message}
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
                    className="min-h-11 lg:min-h-0 flex items-center gap-2 text-xs font-sans text-[var(--color-text-secondary)] cursor-pointer select-none"
                >
                    <input
                        id="windConeInstalled"
                        type="checkbox"
                        className="w-4 h-4 rounded border-slate-300 accent-[var(--color-accent)] cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]"
                        {...register("windConeInstalled")}
                    />
                    <span>{t("windConeInstalled")}</span>
                </label>
                <label
                    htmlFor="emiHazardPresent"
                    className="min-h-11 lg:min-h-0 flex items-center gap-2 text-xs font-sans text-[var(--color-text-secondary)] cursor-pointer select-none"
                >
                    <input
                        id="emiHazardPresent"
                        type="checkbox"
                        className="w-4 h-4 rounded border-slate-300 accent-[var(--color-accent)] cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]"
                        {...register("emiHazardPresent")}
                    />
                    <span>{t("emiHazardPresent")}</span>
                </label>
            </div>
        </section>
    );
}
