import { useTranslations } from "next-intl";
import { CustomSelect, FormInput } from "@/components/ui";
import {
    AIRSPACE_ENCOUNTER_CATEGORY,
    POPULATION_DENSITY_CLASS,
    type FlightFormPayload,
} from "@/types";

interface SoraComplianceSectionProps {
    formData: FlightFormPayload;
    onFormChange: <K extends keyof FlightFormPayload>(
        field: K,
        value: FlightFormPayload[K]
    ) => void;
    isReadOnly: boolean;
    fieldErrors: Record<string, string>;
}

const AEC_OPTIONS = [
    { value: AIRSPACE_ENCOUNTER_CATEGORY.AEC_1, code: "AEC-1", arc: "ARC-d" },
    { value: AIRSPACE_ENCOUNTER_CATEGORY.AEC_2, code: "AEC-2", arc: "ARC-d" },
    { value: AIRSPACE_ENCOUNTER_CATEGORY.AEC_3, code: "AEC-3", arc: "ARC-d" },
    { value: AIRSPACE_ENCOUNTER_CATEGORY.AEC_4, code: "AEC-4", arc: "ARC-c" },
    { value: AIRSPACE_ENCOUNTER_CATEGORY.AEC_5, code: "AEC-5", arc: "ARC-c" },
    { value: AIRSPACE_ENCOUNTER_CATEGORY.AEC_6, code: "AEC-6", arc: "ARC-c" },
    { value: AIRSPACE_ENCOUNTER_CATEGORY.AEC_7, code: "AEC-7", arc: "ARC-c VLL" },
    { value: AIRSPACE_ENCOUNTER_CATEGORY.AEC_8, code: "AEC-8", arc: "ARC-c VLL" },
    { value: AIRSPACE_ENCOUNTER_CATEGORY.AEC_9, code: "AEC-9", arc: "ARC-c VLL" },
    { value: AIRSPACE_ENCOUNTER_CATEGORY.AEC_10, code: "AEC-10", arc: "ARC-b" },
    { value: AIRSPACE_ENCOUNTER_CATEGORY.AEC_11, code: "AEC-11", arc: "ARC-b" },
    { value: AIRSPACE_ENCOUNTER_CATEGORY.AEC_12, code: "AEC-12", arc: "ARC-a" },
] as const;

export function SoraComplianceSection({
    formData,
    onFormChange,
    isReadOnly,
    fieldErrors,
}: SoraComplianceSectionProps) {
    const t = useTranslations("flights");

    return (
        <div className="pt-2 border-t border-[var(--color-border-subtle)] space-y-2">
            <div className="text-[11px] font-sans font-bold uppercase tracking-wider text-[var(--color-text-primary)]">
                {t("details.soraSectionTitle")}
            </div>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5 items-end">
                <div className="form-group sm:col-span-2">
                    <label className="form-label" htmlFor="populationDensityClass">
                        {t("details.populationDensityClass")}
                    </label>
                    <CustomSelect
                        id="populationDensityClass"
                        value={
                            formData.populationDensityClass ||
                            POPULATION_DENSITY_CLASS.SUBURBAN_UNDER_500
                        }
                        disabled={isReadOnly}
                        onValueChange={(val) =>
                            onFormChange(
                                "populationDensityClass",
                                val as FlightFormPayload["populationDensityClass"]
                            )
                        }
                        options={[
                            {
                                value: POPULATION_DENSITY_CLASS.CONTROLLED_GROUND_AREA,
                                label: t("details.popControlledGroundArea"),
                            },
                            {
                                value: POPULATION_DENSITY_CLASS.SPARSE_UNDER_5,
                                label: t("details.popSparseUnder5"),
                            },
                            {
                                value: POPULATION_DENSITY_CLASS.RURAL_UNDER_50,
                                label: t("details.popRuralUnder50"),
                            },
                            {
                                value: POPULATION_DENSITY_CLASS.SUBURBAN_UNDER_500,
                                label: t("details.popSuburbanUnder500"),
                            },
                            {
                                value: POPULATION_DENSITY_CLASS.URBAN_UNDER_5000,
                                label: t("details.popUrbanUnder5000"),
                            },
                            {
                                value: POPULATION_DENSITY_CLASS.DENSE_URBAN_UNDER_50000,
                                label: t("details.popDenseUrbanUnder50000"),
                            },
                            {
                                value: POPULATION_DENSITY_CLASS.GATHERING_OVER_50000,
                                label: t("details.popGatheringOver50000"),
                            },
                        ]}
                    />
                </div>

                <div className="form-group sm:col-span-2">
                    <label className="form-label" htmlFor="airspaceEncounterCategory">
                        {t("details.airspaceEncounterCategory")}
                    </label>
                    <CustomSelect
                        id="airspaceEncounterCategory"
                        value={
                            formData.airspaceEncounterCategory || AIRSPACE_ENCOUNTER_CATEGORY.AEC_10
                        }
                        disabled={isReadOnly}
                        onValueChange={(val) =>
                            onFormChange(
                                "airspaceEncounterCategory",
                                val as FlightFormPayload["airspaceEncounterCategory"]
                            )
                        }
                        options={AEC_OPTIONS.map((item) => ({
                            value: item.value,
                            label: t("details.aecLabel", { code: item.code, arc: item.arc }),
                        }))}
                    />
                </div>

                <div className="form-group">
                    <FormInput
                        id="groundMitigationScore"
                        label={t("details.groundMitigationScore")}
                        type="number"
                        min={0}
                        max={4}
                        value={formData.groundMitigationScore ?? 0}
                        disabled={isReadOnly}
                        onChange={(e) => {
                            const val = e.target.value;
                            onFormChange(
                                "groundMitigationScore",
                                val === "" ? 0 : Math.max(0, Math.min(4, Number(val)))
                            );
                        }}
                        error={fieldErrors.groundMitigationScore}
                    />
                </div>

                <div className="form-group">
                    <FormInput
                        id="arcStrategicMitigation"
                        label={t("details.arcStrategicMitigation")}
                        type="number"
                        min={0}
                        max={1}
                        value={formData.arcStrategicMitigation ?? 0}
                        disabled={isReadOnly}
                        onChange={(e) => {
                            const val = e.target.value;
                            onFormChange(
                                "arcStrategicMitigation",
                                val === "" ? 0 : Math.max(0, Math.min(1, Number(val)))
                            );
                        }}
                        error={fieldErrors.arcStrategicMitigation}
                    />
                </div>
            </div>
        </div>
    );
}
