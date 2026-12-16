import { useTranslations } from "next-intl";
import { CustomSelect, FormInput, type SelectOption } from "@/components/ui";
import { cn } from "@/lib";
import {
    FLIGHT_TYPE,
    IDENTIFICATION_TECHNOLOGY,
    LOST_C2_LINK_PROCEDURE,
    OPERATION_CATEGORY,
    VLOS_MODE,
    type FlightFormPayload,
} from "@/types";

interface ContingencyConfigSectionProps {
    formData: FlightFormPayload;
    onFormChange: <K extends keyof FlightFormPayload>(
        field: K,
        value: FlightFormPayload[K]
    ) => void;
    isReadOnly: boolean;
    fieldErrors: Record<string, string>;
}

export function ContingencyConfigSection({
    formData,
    onFormChange,
    isReadOnly,
    fieldErrors,
}: ContingencyConfigSectionProps) {
    const t = useTranslations("flights");

    const flightTypeOptions: SelectOption[] = [
        { value: FLIGHT_TYPE.DELIVERY, label: t("details.flightTypeDelivery") },
        { value: FLIGHT_TYPE.INSPECTION, label: t("details.flightTypeInspection") },
        { value: FLIGHT_TYPE.SURVEILLANCE, label: t("details.flightTypeSurveillance") },
        { value: FLIGHT_TYPE.SURVEY, label: t("details.flightTypeSurvey") },
        { value: FLIGHT_TYPE.EMERGENCY, label: t("details.flightTypeEmergency") },
        { value: FLIGHT_TYPE.TRAINING, label: t("details.flightTypeTraining") },
        { value: FLIGHT_TYPE.TEST, label: t("details.flightTypeTest") },
        { value: FLIGHT_TYPE.REPOSITIONING, label: t("details.flightTypeRepositioning") },
    ];
    const operationCategoryOptions: SelectOption[] = [
        { value: OPERATION_CATEGORY.OPEN, label: t("details.categoryOpen") },
        { value: OPERATION_CATEGORY.SPECIFIC, label: t("details.categorySpecific") },
        { value: OPERATION_CATEGORY.CERTIFIED, label: t("details.categoryCertified") },
    ];
    const vlosModeOptions: SelectOption[] = [
        { value: VLOS_MODE.VLOS, label: t("details.vlosVlos") },
        { value: VLOS_MODE.EVLOS, label: t("details.vlosEvlos") },
        { value: VLOS_MODE.BVLOS, label: t("details.vlosBvlos") },
    ];
    const effectivePriority = formData.specialOperation ? 100 : (formData.priority ?? 0);

    return (
        <>
            <div className="form-group">
                <label className="form-label" htmlFor="flightType">
                    {t("details.flightType")}
                </label>
                <CustomSelect
                    id="flightType"
                    value={formData.flightType || FLIGHT_TYPE.DELIVERY}
                    disabled={isReadOnly}
                    onValueChange={(val) => {
                        onFormChange("flightType", val as FlightFormPayload["flightType"]);
                        if (val === FLIGHT_TYPE.EMERGENCY) {
                            onFormChange("specialOperation", true);
                            onFormChange("priority", 100);
                        }
                    }}
                    options={flightTypeOptions}
                />
            </div>

            <div className="form-group">
                <label className="form-label" htmlFor="operationCategory">
                    {t("details.operationCategory")}
                </label>
                <CustomSelect
                    id="operationCategory"
                    value={formData.operationCategory || OPERATION_CATEGORY.SPECIFIC}
                    disabled={isReadOnly}
                    onValueChange={(val) =>
                        onFormChange(
                            "operationCategory",
                            val as FlightFormPayload["operationCategory"]
                        )
                    }
                    options={operationCategoryOptions}
                />
            </div>

            <div className="form-group">
                <label className="form-label" htmlFor="vlosMode">
                    {t("details.vlosMode")}
                </label>
                <CustomSelect
                    id="vlosMode"
                    value={formData.vlosMode || VLOS_MODE.BVLOS}
                    disabled={isReadOnly}
                    onValueChange={(val) =>
                        onFormChange("vlosMode", val as FlightFormPayload["vlosMode"])
                    }
                    options={vlosModeOptions}
                />
            </div>

            <div className="form-group">
                <label className="form-label" htmlFor="lostC2LinkProcedure">
                    {t("details.lostC2LinkProcedure")}
                </label>
                <CustomSelect
                    id="lostC2LinkProcedure"
                    value={formData.lostC2LinkProcedure || LOST_C2_LINK_PROCEDURE.RETURN_TO_HOME}
                    disabled={isReadOnly}
                    onValueChange={(val) =>
                        onFormChange(
                            "lostC2LinkProcedure",
                            val as FlightFormPayload["lostC2LinkProcedure"]
                        )
                    }
                    options={[
                        {
                            value: LOST_C2_LINK_PROCEDURE.RETURN_TO_HOME,
                            label: t("details.c2ReturnToHome"),
                        },
                        {
                            value: LOST_C2_LINK_PROCEDURE.HOVER_AND_WAIT,
                            label: t("details.c2HoverAndWait"),
                        },
                        {
                            value: LOST_C2_LINK_PROCEDURE.LAND_IMMEDIATELY,
                            label: t("details.c2LandImmediately"),
                        },
                        {
                            value: LOST_C2_LINK_PROCEDURE.CONTINUE_MISSION,
                            label: t("details.c2ContinueMission"),
                        },
                        {
                            value: LOST_C2_LINK_PROCEDURE.DIVERT_TO_ALTERNATE,
                            label: t("details.c2DivertToAlternate"),
                        },
                    ]}
                />
            </div>

            <div className="form-group">
                <label className="form-label" htmlFor="identificationTechnology">
                    {t("details.identificationTechnology")}
                </label>
                <CustomSelect
                    id="identificationTechnology"
                    value={
                        formData.identificationTechnology ||
                        IDENTIFICATION_TECHNOLOGY.NETWORK_REMOTE_ID
                    }
                    disabled={isReadOnly}
                    onValueChange={(val) =>
                        onFormChange(
                            "identificationTechnology",
                            val as FlightFormPayload["identificationTechnology"]
                        )
                    }
                    options={[
                        {
                            value: IDENTIFICATION_TECHNOLOGY.NETWORK_REMOTE_ID,
                            label: t("details.idNetworkRemoteId"),
                        },
                        {
                            value: IDENTIFICATION_TECHNOLOGY.DIRECT_REMOTE_ID,
                            label: t("details.idDirectRemoteId"),
                        },
                        {
                            value: IDENTIFICATION_TECHNOLOGY.DUAL_REMOTE_ID,
                            label: t("details.idDualRemoteId"),
                        },
                        { value: IDENTIFICATION_TECHNOLOGY.NONE, label: t("details.idNone") },
                    ]}
                />
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 items-end">
                <FormInput
                    id="priority"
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

                <FormInput
                    id="enduranceMinutes"
                    label={t("details.enduranceMinutes")}
                    type="number"
                    min={1}
                    value={formData.enduranceMinutes ?? ""}
                    disabled={isReadOnly}
                    onChange={(e) => {
                        const val = e.target.value;
                        onFormChange("enduranceMinutes", val === "" ? undefined : Number(val));
                    }}
                    placeholder="45"
                    error={fieldErrors.enduranceMinutes}
                />
            </div>

            <FormInput
                id="operatorRegistrationNumber"
                label={t("details.operatorRegistrationNumber")}
                value={formData.operatorRegistrationNumber || ""}
                disabled={isReadOnly}
                onChange={(e) => onFormChange("operatorRegistrationNumber", e.target.value)}
                placeholder="VN-OP-001"
                error={fieldErrors.operatorRegistrationNumber}
            />

            <FormInput
                id="aircraftSerialNumber"
                label={t("details.aircraftSerialNumber")}
                value={formData.aircraftSerialNumber || ""}
                disabled={isReadOnly}
                onChange={(e) => onFormChange("aircraftSerialNumber", e.target.value)}
                placeholder="SN-UAS-001"
                error={fieldErrors.aircraftSerialNumber}
            />

            <label
                htmlFor="flightSpecialOperation"
                className={cn(
                    "flex items-center gap-2 min-h-11 lg:min-h-0 py-1 text-xs font-sans text-[var(--color-text-primary)] select-none",
                    isReadOnly ? "cursor-not-allowed opacity-65" : "cursor-pointer"
                )}
            >
                <input
                    id="flightSpecialOperation"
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
        </>
    );
}
