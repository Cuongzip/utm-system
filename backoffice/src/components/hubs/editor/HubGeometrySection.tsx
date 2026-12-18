import { useMemo, useState } from "react";
import { useLocale, useTranslations } from "next-intl";
import {
    Controller,
    useWatch,
    type Control,
    type FieldErrors,
    type UseFormRegister,
    type UseFormSetValue,
} from "react-hook-form";
import {
    ChamferButton,
    CollapsibleFormSection,
    CustomSelect,
    FormInput,
    StatusBadge,
} from "@/components/ui";
import { formatStatusFallback, translateStatusLabel, type AppLocale } from "@/i18n";
import { VERTIPORT_CLASSES, type HubFormPayload } from "@/types";
import {
    buildCompliantHubGeometryPatch,
    evaluateHubGeometryLive,
    fmtGeometryNum,
} from "./evaluateHubGeometry";

interface HubGeometrySectionProps {
    register: UseFormRegister<HubFormPayload>;
    control: Control<HubFormPayload>;
    setValue: UseFormSetValue<HubFormPayload>;
    errors: FieldErrors<HubFormPayload>;
    touchedFields?: Partial<Record<keyof HubFormPayload, boolean>>;
    isSubmitted?: boolean;
    initialNonCompliant?: boolean;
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

function hasFiniteValue(v: unknown): boolean {
    return typeof v === "number" && Number.isFinite(v);
}

export function HubGeometrySection({
    register,
    control,
    setValue,
    errors,
    touchedFields,
    isSubmitted = false,
    initialNonCompliant = false,
}: HubGeometrySectionProps) {
    const t = useTranslations("hubs.editor");
    const locale = useLocale() as AppLocale;
    const [expanded, setExpanded] = useState(initialNonCompliant);
    const watched = useWatch({ control });

    const liveEval = useMemo(
        () =>
            evaluateHubGeometryLive(watched, {
                minValue: (min) => t("hintMinValue", { min }),
                requiredWithDRd: t("hintRequiredWithDRd"),
                minFatoTlofGap: (min) => t("hintMinFatoTlofGap", { min }),
                mustExceed: (min) => t("hintMustExceed", { min }),
                maxSlope: (max) => t("hintMaxSlope", { max }),
                minBearingSep: (min) => t("hintMinBearingSep", { min }),
                windConeRequired: t("hintWindConeRequired"),
                emiHazardActive: t("hintEmiHazardActive"),
            }),
        [watched, t]
    );

    const hasGeometryErrors = GEOMETRY_FIELDS.some((field) => Boolean(errors[field]));
    const isOpen = expanded || hasGeometryErrors;

    const resolveFieldError = (
        field: keyof HubFormPayload,
        currentVal: unknown
    ): string | undefined => {
        const schemaMsg = errors[field]?.message;
        if (typeof schemaMsg === "string" && schemaMsg) return schemaMsg;
        const liveMsg = liveEval.fieldViolations[field];
        if (!liveMsg) return undefined;
        if (
            hasFiniteValue(currentVal) ||
            Boolean(touchedFields?.[field]) ||
            isSubmitted ||
            initialNonCompliant
        ) {
            return liveMsg;
        }
        return undefined;
    };

    const { thresholds } = liveEval;
    const numBase = {
        type: "number" as const,
        step: "any",
        inputMode: "decimal" as const,
        className: "font-mono tabular-nums",
    };
    const minHint = (val: number | undefined) =>
        val !== undefined ? t("hintMinValue", { min: fmtGeometryNum(val) }) : undefined;
    const handleFillMinimums = () => {
        if (!thresholds.hasEnvelopeAnchor) return;
        const opts = { shouldDirty: true, shouldTouch: true, shouldValidate: true };
        const patch = buildCompliantHubGeometryPatch(watched, thresholds);
        for (const [key, value] of Object.entries(patch)) {
            setValue(
                key as keyof HubFormPayload,
                value as HubFormPayload[keyof HubFormPayload],
                opts
            );
        }
    };

    const classOptions = [
        { label: "--", value: NO_CLASS_SENTINEL },
        ...VERTIPORT_CLASSES.map((cls) => ({
            value: cls,
            label: translateStatusLabel(cls, locale) ?? formatStatusFallback(cls),
        })),
    ];

    const statusBadge =
        liveEval.compliant === false ? (
            <StatusBadge
                status="geometry_non_compliant"
                label={
                    liveEval.violationCount > 0
                        ? t("geometryFailBadge", { count: liveEval.violationCount })
                        : t("geometryFailShort")
                }
            />
        ) : liveEval.compliant === true ? (
            <StatusBadge status="geometry_compliant" label={t("geometryPassShort")} />
        ) : null;

    return (
        <CollapsibleFormSection
            title={t("geometrySection")}
            open={isOpen}
            onToggle={() => setExpanded((prev) => !prev)}
            badge={statusBadge}
            contentClassName="flex flex-col gap-2.5"
        >
            <div className="form-group">
                <div className="flex items-center justify-between gap-2">
                    <label className="form-label" htmlFor="vertiportClass">
                        {t("vertiportClass")}
                    </label>
                    {thresholds.hasEnvelopeAnchor && (
                        <ChamferButton
                            type="button"
                            variant="outline"
                            size="xs"
                            clip="xs"
                            onClick={handleFillMinimums}
                        >
                            {t("fillMinimums")}
                        </ChamferButton>
                    )}
                </div>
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
                    min={0.5}
                    placeholder="14.5"
                    error={errors.controllingDimensionDM?.message}
                    {...numBase}
                    {...register("controllingDimensionDM", { valueAsNumber: true })}
                />
                <FormInput
                    id="propulsionDimensionRdM"
                    label={t("propulsionDimRd")}
                    min={0.2}
                    placeholder="3.2"
                    error={errors.propulsionDimensionRdM?.message}
                    {...numBase}
                    {...register("propulsionDimensionRdM", { valueAsNumber: true })}
                />
            </div>

            <div className="form-row-2">
                <FormInput
                    id="tlofDiameterM"
                    label={t("tlofDiameterM")}
                    min={1}
                    placeholder={
                        thresholds.minTlofM !== undefined
                            ? fmtGeometryNum(thresholds.minTlofM)
                            : "15.0"
                    }
                    error={resolveFieldError("tlofDiameterM", watched.tlofDiameterM)}
                    hint={minHint(thresholds.minTlofM)}
                    {...numBase}
                    {...register("tlofDiameterM", { valueAsNumber: true })}
                />
                <FormInput
                    id="fatoDiameterM"
                    label={t("fatoDiameterM")}
                    min={1}
                    placeholder={
                        thresholds.minFatoM !== undefined
                            ? fmtGeometryNum(thresholds.minFatoM)
                            : "29.0"
                    }
                    error={resolveFieldError("fatoDiameterM", watched.fatoDiameterM)}
                    hint={minHint(thresholds.minFatoM)}
                    {...numBase}
                    {...register("fatoDiameterM", { valueAsNumber: true })}
                />
            </div>

            <div className="form-row-2">
                <FormInput
                    id="safetyAreaWidthM"
                    label={t("safetyAreaWidthM")}
                    min={0.1}
                    placeholder={
                        thresholds.minSaM !== undefined ? fmtGeometryNum(thresholds.minSaM) : "3.6"
                    }
                    error={resolveFieldError("safetyAreaWidthM", watched.safetyAreaWidthM)}
                    hint={minHint(thresholds.minSaM)}
                    {...numBase}
                    {...register("safetyAreaWidthM", { valueAsNumber: true })}
                />
                <FormInput
                    id="dcaRadiusM"
                    label={t("dcaRadiusM")}
                    min={1}
                    placeholder={
                        thresholds.minDcaM !== undefined
                            ? fmtGeometryNum(thresholds.minDcaM + 1)
                            : "22.0"
                    }
                    error={resolveFieldError("dcaRadiusM", watched.dcaRadiusM)}
                    hint={
                        thresholds.minDcaM !== undefined
                            ? t("hintMustExceed", { min: fmtGeometryNum(thresholds.minDcaM) })
                            : undefined
                    }
                    {...numBase}
                    {...register("dcaRadiusM", { valueAsNumber: true })}
                />
            </div>

            <div className="form-row-2">
                <FormInput
                    id="approachBearingDeg"
                    label={t("approachBearingDeg")}
                    min={0}
                    max={359.9}
                    placeholder="90"
                    error={resolveFieldError("approachBearingDeg", watched.approachBearingDeg)}
                    hint={t("hintMinBearingSep", { min: "90" })}
                    {...numBase}
                    {...register("approachBearingDeg", { valueAsNumber: true })}
                />
                <FormInput
                    id="departureBearingDeg"
                    label={t("departureBearingDeg")}
                    min={0}
                    max={359.9}
                    placeholder="270"
                    error={errors.departureBearingDeg?.message}
                    {...numBase}
                    {...register("departureBearingDeg", { valueAsNumber: true })}
                />
            </div>

            <FormInput
                id="surfaceSlopePct"
                label={t("surfaceSlopePct")}
                min={0}
                max={10}
                placeholder="1.5"
                error={resolveFieldError("surfaceSlopePct", watched.surfaceSlopePct)}
                hint={t("hintMaxSlope", { max: "2" })}
                {...numBase}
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
                        {thresholds.hasEnvelopeAnchor && watched.windConeInstalled === false && (
                            <span className="form-error-msg">{t("hintWindConeRequired")}</span>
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
                        {thresholds.hasEnvelopeAnchor && watched.emiHazardPresent === true && (
                            <span className="form-error-msg">{t("hintEmiHazardActive")}</span>
                        )}
                    </span>
                </label>
            </div>
        </CollapsibleFormSection>
    );
}
