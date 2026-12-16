import { useTranslations } from "next-intl";
import { Check } from "lucide-react";
import { AutoGenInput, CustomSelect, type SelectOption } from "@/components/ui";
import { cn } from "@/lib";
import type { Drone, FlightFormPayload, Hub } from "@/types";

interface FlightIdentitySectionProps {
    mode: "create" | "edit";
    formData: FlightFormPayload;
    onFormChange: <K extends keyof FlightFormPayload>(
        field: K,
        value: FlightFormPayload[K]
    ) => void;
    selectedDrone: Drone | null;
    hubs: Hub[];
    droneOptions: SelectOption[];
    hubOptions: SelectOption[];
    isReadOnly: boolean;
    fieldErrors: Record<string, string>;
    onClearFieldError: (field: string) => void;
}

export function FlightIdentitySection({
    mode,
    formData,
    onFormChange,
    selectedDrone,
    hubs,
    droneOptions,
    hubOptions,
    isReadOnly,
    fieldErrors,
    onClearFieldError,
}: FlightIdentitySectionProps) {
    const t = useTranslations("flights");
    const droneCurrentHub = selectedDrone?.currentHubId
        ? hubs.find((h) => h.id === selectedDrone.currentHubId) || null
        : null;
    const selectedDepartureHub = formData.departureHubId
        ? hubs.find((h) => h.id === formData.departureHubId) || null
        : null;
    const droneHubCode =
        droneCurrentHub?.code || droneCurrentHub?.name || selectedDrone?.currentHubId || "";
    const departureHubCode =
        selectedDepartureHub?.code || selectedDepartureHub?.name || formData.departureHubId || "";
    const showDroneHubQuickFill = Boolean(
        !isReadOnly && selectedDrone?.currentHubId && droneCurrentHub
    );
    const isAtDroneHub = Boolean(
        selectedDrone?.currentHubId && formData.departureHubId === selectedDrone.currentHubId
    );
    const showHubMismatchWarning = Boolean(
        showDroneHubQuickFill && formData.departureHubId && !isAtDroneHub
    );

    return (
        <>
            <AutoGenInput
                id="flightNumber"
                label={t("details.flightNumber")}
                showAutoGen={mode !== "edit"}
                disabled={mode === "edit" || isReadOnly}
                required={mode !== "edit"}
                manualPlaceholder={t("details.flightNumberPlaceholder")}
                value={formData.flightNumber ?? ""}
                onChange={(e) => {
                    onFormChange("flightNumber", e.target.value);
                    onClearFieldError("flightNumber");
                }}
                error={fieldErrors.flightNumber}
            />

            <div className="form-group">
                <label className="form-label" htmlFor="droneId">
                    {t("details.assignedDrone")} <span className="text-red-600">*</span>
                </label>
                <CustomSelect
                    value={formData.droneId}
                    disabled={isReadOnly}
                    onValueChange={(val) => onFormChange("droneId", val)}
                    options={droneOptions}
                    placeholder={t("details.selectDronePlaceholder")}
                    className={cn(fieldErrors.droneId && "form-input-error")}
                />
                {fieldErrors.droneId && (
                    <span className="text-xs text-red-600 mt-1 block font-sans">
                        {fieldErrors.droneId}
                    </span>
                )}
            </div>

            <div className="form-group">
                <div className="flex items-center justify-between gap-2">
                    <label className="form-label" htmlFor="departureHubId">
                        {t("details.departureHub")} <span className="text-red-600">*</span>
                    </label>
                    {showDroneHubQuickFill &&
                        selectedDrone?.currentHubId &&
                        (isAtDroneHub ? (
                            <span className="inline-flex items-center gap-1 text-[11px] font-sans font-medium text-[var(--color-text-muted)] whitespace-nowrap shrink-0 cursor-default">
                                <Check
                                    className="w-3 h-3 text-emerald-600 shrink-0"
                                    aria-hidden="true"
                                />
                                <span className="font-mono">{droneHubCode}</span>
                            </span>
                        ) : (
                            <button
                                type="button"
                                title={
                                    showHubMismatchWarning
                                        ? t("details.hubMismatchWarning", {
                                              droneHub: droneHubCode,
                                              departureHub: departureHubCode,
                                          })
                                        : undefined
                                }
                                onClick={() => {
                                    onFormChange("departureHubId", selectedDrone.currentHubId!);
                                    onClearFieldError("departureHubId");
                                }}
                                className="text-[11px] font-sans font-medium text-[var(--color-text-secondary)] hover:text-[var(--color-text-primary)] hover:underline underline-offset-2 transition-colors cursor-pointer whitespace-nowrap shrink-0 rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]"
                            >
                                {t("details.useDroneHub", { hub: droneHubCode })}
                            </button>
                        ))}
                </div>
                <CustomSelect
                    value={formData.departureHubId}
                    disabled={isReadOnly}
                    onValueChange={(val) => onFormChange("departureHubId", val)}
                    options={hubOptions}
                    placeholder={t("details.selectDeparturePlaceholder")}
                    className={cn(fieldErrors.departureHubId && "form-input-error")}
                />
                {fieldErrors.departureHubId && (
                    <span className="text-xs text-red-600 mt-1 block font-sans">
                        {fieldErrors.departureHubId}
                    </span>
                )}
            </div>

            <div className="form-group">
                <label className="form-label" htmlFor="arrivalHubId">
                    {t("details.arrivalHub")} <span className="text-red-600">*</span>
                </label>
                <CustomSelect
                    value={formData.arrivalHubId}
                    disabled={isReadOnly}
                    onValueChange={(val) => onFormChange("arrivalHubId", val)}
                    options={hubOptions}
                    placeholder={t("details.selectArrivalPlaceholder")}
                    className={cn(fieldErrors.arrivalHubId && "form-input-error")}
                />
                {fieldErrors.arrivalHubId && (
                    <span className="text-xs text-red-600 mt-1 block font-sans">
                        {fieldErrors.arrivalHubId}
                    </span>
                )}
            </div>
        </>
    );
}
