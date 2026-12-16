import { useTranslations } from "next-intl";
import { FormInput } from "@/components/ui";
import type { FlightFormPayload } from "@/types";

interface RouteAltitudeSectionProps {
    formData: FlightFormPayload;
    onFormChange: <K extends keyof FlightFormPayload>(
        field: K,
        value: FlightFormPayload[K]
    ) => void;
    pilotSuggestions: string[];
    isReadOnly: boolean;
    fieldErrors: Record<string, string>;
    onClearFieldError: (field: string) => void;
}

export function RouteAltitudeSection({
    formData,
    onFormChange,
    pilotSuggestions,
    isReadOnly,
    fieldErrors,
    onClearFieldError,
}: RouteAltitudeSectionProps) {
    const t = useTranslations("flights");

    return (
        <>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 items-end">
                <div className="form-group">
                    <FormInput
                        id="pilotId"
                        label={t("details.pilotId")}
                        list="pilot-id-options"
                        value={formData.pilotId || ""}
                        disabled={isReadOnly}
                        onChange={(e) => {
                            onFormChange("pilotId", e.target.value);
                            onClearFieldError("pilotId");
                        }}
                        placeholder={t("details.pilotPlaceholder")}
                        error={fieldErrors.pilotId}
                    />
                    {pilotSuggestions.length > 0 && (
                        <datalist id="pilot-id-options">
                            {pilotSuggestions.map((pid) => (
                                <option key={pid} value={pid} />
                            ))}
                        </datalist>
                    )}
                </div>

                <div className="form-group">
                    <FormInput
                        id="cruisingAltitudeM"
                        label={t("details.cruisingAlt")}
                        type="number"
                        min={10}
                        max={1000}
                        value={formData.cruisingAltitudeM ?? 120}
                        disabled={isReadOnly}
                        onChange={(e) => {
                            const val = e.target.value;
                            onFormChange("cruisingAltitudeM", val === "" ? undefined : Number(val));
                        }}
                        placeholder="120"
                        error={fieldErrors.cruisingAltitudeM}
                    />
                </div>
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 items-end">
                <div className="form-group">
                    <FormInput
                        id="corridorRadiusM"
                        label={t("details.corridorRadius")}
                        type="number"
                        min={1}
                        max={500}
                        step="0.5"
                        value={formData.corridorRadiusM ?? 15}
                        disabled={isReadOnly}
                        onChange={(e) => {
                            const val = e.target.value;
                            onFormChange("corridorRadiusM", val === "" ? undefined : Number(val));
                            onClearFieldError("corridorRadiusM");
                        }}
                        placeholder="15"
                        error={fieldErrors.corridorRadiusM}
                    />
                </div>

                <div className="form-group">
                    <FormInput
                        id="altitudeBufferM"
                        label={t("details.altitudeBuffer")}
                        type="number"
                        min={1}
                        max={150}
                        step="0.5"
                        value={formData.altitudeBufferM ?? 10}
                        disabled={isReadOnly}
                        onChange={(e) => {
                            const val = e.target.value;
                            onFormChange("altitudeBufferM", val === "" ? undefined : Number(val));
                            onClearFieldError("altitudeBufferM");
                        }}
                        placeholder="10"
                        error={fieldErrors.altitudeBufferM}
                    />
                </div>
            </div>
        </>
    );
}
