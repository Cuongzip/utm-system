import { useState } from "react";
import { useTranslations } from "next-intl";
import {
    CollapsibleFormSection,
    CustomSelect,
    FormInput,
    type SelectOption,
} from "@/components/ui";
import { cn } from "@/lib";
import type { MissionFormPayload } from "@/types";

interface MissionProfileSectionProps {
    formData: MissionFormPayload;
    onFormChange: <K extends keyof MissionFormPayload>(
        field: K,
        value: MissionFormPayload[K]
    ) => void;
    isReadOnly: boolean;
    fieldErrors: Record<string, string>;
}

export function MissionProfileSection({
    formData,
    onFormChange,
    isReadOnly,
    fieldErrors,
}: MissionProfileSectionProps) {
    const t = useTranslations("missions");
    const [profileExpanded, setProfileExpanded] = useState(false);

    const hasProfileErrors = Boolean(
        fieldErrors.flightType ||
        fieldErrors.operationCategory ||
        fieldErrors.vlosMode ||
        fieldErrors.lostC2LinkProcedure ||
        fieldErrors.priority
    );

    const missionFlightTypeOptions: SelectOption[] = [
        { value: "delivery", label: t("details.flightTypeDelivery") },
        { value: "inspection", label: t("details.flightTypeInspection") },
        { value: "surveillance", label: t("details.flightTypeSurveillance") },
        { value: "survey", label: t("details.flightTypeSurvey") },
        { value: "emergency", label: t("details.flightTypeEmergency") },
        { value: "training", label: t("details.flightTypeTraining") },
        { value: "test", label: t("details.flightTypeTest") },
        { value: "repositioning", label: t("details.flightTypeRepositioning") },
    ];
    const missionCategoryOptions: SelectOption[] = [
        { value: "open", label: t("details.categoryOpen") },
        { value: "specific", label: t("details.categorySpecific") },
        { value: "certified", label: t("details.categoryCertified") },
    ];
    const missionVlosOptions: SelectOption[] = [
        { value: "vlos", label: t("details.vlosVlos") },
        { value: "evlos", label: t("details.vlosEvlos") },
        { value: "bvlos", label: t("details.vlosBvlos") },
    ];

    const effectivePriority = formData.specialOperation ? 100 : (formData.priority ?? 0);

    return (
        <CollapsibleFormSection
            title={t("details.profileTitle")}
            open={profileExpanded || hasProfileErrors}
            onToggle={() => setProfileExpanded((prev) => !prev)}
        >
            <div className="form-group">
                <label className="form-label" htmlFor="missionFlightType">
                    {t("details.flightType")}
                </label>
                <CustomSelect
                    id="missionFlightType"
                    value={formData.flightType || "delivery"}
                    disabled={isReadOnly}
                    onValueChange={(val) => {
                        onFormChange("flightType", val as MissionFormPayload["flightType"]);
                        if (val === "emergency") {
                            onFormChange("specialOperation", true);
                            onFormChange("priority", 100);
                        }
                    }}
                    options={missionFlightTypeOptions}
                />
            </div>

            <div className="form-group">
                <label className="form-label" htmlFor="missionOperationCategory">
                    {t("details.operationCategory")}
                </label>
                <CustomSelect
                    id="missionOperationCategory"
                    value={formData.operationCategory || "specific"}
                    disabled={isReadOnly}
                    onValueChange={(val) =>
                        onFormChange(
                            "operationCategory",
                            val as MissionFormPayload["operationCategory"]
                        )
                    }
                    options={missionCategoryOptions}
                />
            </div>

            <div className="form-group">
                <label className="form-label" htmlFor="missionVlosMode">
                    {t("details.vlosMode")}
                </label>
                <CustomSelect
                    id="missionVlosMode"
                    value={formData.vlosMode || "bvlos"}
                    disabled={isReadOnly}
                    onValueChange={(val) =>
                        onFormChange("vlosMode", val as MissionFormPayload["vlosMode"])
                    }
                    options={missionVlosOptions}
                />
            </div>

            <div className="form-group">
                <label className="form-label" htmlFor="missionLostC2LinkProcedure">
                    {t("details.lostC2LinkProcedure")}
                </label>
                <CustomSelect
                    id="missionLostC2LinkProcedure"
                    value={formData.lostC2LinkProcedure || "return_to_home"}
                    disabled={isReadOnly}
                    onValueChange={(val) =>
                        onFormChange(
                            "lostC2LinkProcedure",
                            val as MissionFormPayload["lostC2LinkProcedure"]
                        )
                    }
                    options={[
                        { value: "return_to_home", label: t("details.c2ReturnToHome") },
                        { value: "hover_and_wait", label: t("details.c2HoverAndWait") },
                        { value: "land_immediately", label: t("details.c2LandImmediately") },
                        { value: "continue_mission", label: t("details.c2ContinueMission") },
                        { value: "divert_to_alternate", label: t("details.c2DivertToAlternate") },
                    ]}
                />
            </div>

            <FormInput
                id="missionPriority"
                label={t("details.priority")}
                type="number"
                min={0}
                max={100}
                value={effectivePriority}
                disabled={isReadOnly || Boolean(formData.specialOperation)}
                onChange={(e) => {
                    const val = e.target.value;
                    onFormChange("priority", val === "" ? 0 : Number(val));
                }}
                error={fieldErrors.priority}
            />

            <label
                htmlFor="missionSpecialOperation"
                className={cn(
                    "flex items-center gap-2 min-h-11 lg:min-h-0 py-1 text-xs font-sans text-[var(--color-text-primary)] select-none",
                    isReadOnly ? "cursor-not-allowed opacity-65" : "cursor-pointer"
                )}
            >
                <input
                    id="missionSpecialOperation"
                    type="checkbox"
                    checked={Boolean(formData.specialOperation)}
                    disabled={isReadOnly}
                    onChange={(e) => {
                        const checked = e.target.checked;
                        onFormChange("specialOperation", checked);
                        if (checked) onFormChange("priority", 100);
                    }}
                    className="h-4 w-4 rounded border-[var(--color-border-control)] accent-[var(--color-accent)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] focus-visible:ring-offset-1 disabled:cursor-not-allowed"
                />
                <span>{t("details.specialOperation")}</span>
            </label>
        </CollapsibleFormSection>
    );
}
