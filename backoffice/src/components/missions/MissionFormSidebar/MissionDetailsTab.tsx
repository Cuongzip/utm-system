import { useTranslations } from "next-intl";
import { AutoGenInput, CustomSelect, FormInput, type SelectOption } from "@/components/ui";
import { useMissionExecutions } from "@/hooks";
import { cn } from "@/lib";
import type { MissionFormPayload } from "@/types";
import { MissionProfileSection } from "./MissionProfileSection";
import { MissionExecutionCard } from "./MissionExecutionCard";

interface MissionDetailsTabProps {
    missionId?: string;
    formData: MissionFormPayload;
    onFormChange: <K extends keyof MissionFormPayload>(
        field: K,
        value: MissionFormPayload[K]
    ) => void;
    droneId: string;
    onDroneIdChange: (val: string) => void;
    droneOptions: SelectOption[];
    hubOptions: SelectOption[];
    arrivalHubOptions: SelectOption[];
    isEdit: boolean;
    isReadOnly: boolean;
    fieldErrors: Record<string, string>;
    onClearFieldError: (field: string) => void;
}

export function MissionDetailsTab({
    missionId,
    formData,
    onFormChange,
    droneId,
    onDroneIdChange,
    droneOptions,
    hubOptions,
    arrivalHubOptions,
    isEdit = false,
    isReadOnly = false,
    fieldErrors = {},
    onClearFieldError,
}: MissionDetailsTabProps) {
    const t = useTranslations("missions");
    const { data: executions = [] } = useMissionExecutions(missionId, isEdit && Boolean(missionId));
    const latestExecution = executions[0] ?? null;
    const effectiveDroneValue = droneId || latestExecution?.primaryDroneId || "";

    return (
        <div className="space-y-5">
            <AutoGenInput
                id="missionCode"
                label={t("details.code")}
                showAutoGen={!isEdit}
                disabled={isEdit || isReadOnly}
                required
                manualPlaceholder={t("details.codePlaceholder")}
                value={formData.code ?? ""}
                onChange={(e) => {
                    onFormChange("code", e.target.value);
                    onClearFieldError("code");
                }}
                error={fieldErrors.code}
            />

            <FormInput
                id="missionName"
                label={t("details.name")}
                required
                placeholder={t("details.namePlaceholder")}
                value={formData.name || ""}
                disabled={isReadOnly}
                onChange={(e) => {
                    onFormChange("name", e.target.value);
                    onClearFieldError("name");
                }}
                error={fieldErrors.name}
            />

            <div className="form-group">
                <label className="form-label" htmlFor="missionDesc">
                    {t("details.description")}
                </label>
                <textarea
                    id="missionDesc"
                    rows={3}
                    placeholder={t("details.descriptionPlaceholder")}
                    value={formData.description || ""}
                    disabled={isReadOnly}
                    onChange={(e) => onFormChange("description", e.target.value)}
                    className="form-input utm-scroll resize-none"
                />
            </div>

            <div className="form-group">
                <label className="form-label">{t("details.defaultDrone")}</label>
                <CustomSelect
                    value={effectiveDroneValue}
                    disabled={isReadOnly}
                    onValueChange={onDroneIdChange}
                    options={droneOptions}
                    placeholder={t("details.defaultDronePlaceholder")}
                />
            </div>

            <div className="form-group">
                <label className="form-label">
                    {t("details.departureHub")}{" "}
                    <span className="text-[var(--color-status-alert-text)]">*</span>
                </label>
                <CustomSelect
                    value={formData.departureHubId || ""}
                    disabled={isReadOnly}
                    onValueChange={(val) => {
                        onFormChange("departureHubId", val);
                        onClearFieldError("departureHubId");
                    }}
                    options={hubOptions}
                    placeholder={t("details.selectDepartureHub")}
                    className={cn(fieldErrors.departureHubId && "form-input-error")}
                />
                {fieldErrors.departureHubId && (
                    <span className="form-error-msg">{fieldErrors.departureHubId}</span>
                )}
            </div>

            <div className="form-group">
                <label className="form-label">{t("details.arrivalHub")}</label>
                <CustomSelect
                    value={formData.arrivalHubId || ""}
                    disabled={isReadOnly}
                    onValueChange={(val) => {
                        onFormChange("arrivalHubId", val);
                        onClearFieldError("arrivalHubId");
                    }}
                    options={arrivalHubOptions}
                    placeholder={t("details.sameAsDeparture")}
                    className={cn(fieldErrors.arrivalHubId && "form-input-error")}
                />
                {fieldErrors.arrivalHubId && (
                    <span className="form-error-msg">{fieldErrors.arrivalHubId}</span>
                )}
            </div>

            <MissionProfileSection
                formData={formData}
                onFormChange={onFormChange}
                isReadOnly={isReadOnly}
                fieldErrors={fieldErrors}
            />

            <MissionExecutionCard missionId={missionId} latestExecution={latestExecution} />
        </div>
    );
}
