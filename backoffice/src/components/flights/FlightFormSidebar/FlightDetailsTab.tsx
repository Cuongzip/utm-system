import { useEffect, useMemo, useRef, useState } from "react";
import { useTranslations } from "next-intl";
import { CollapsibleFormSection, type SelectOption } from "@/components/ui";
import {
    useCurrentUser,
    useFlightConformance,
    useFlightFeasibility,
    useFlightsAll,
    usePermissions,
} from "@/hooks";
import { FlightFeasibilityCard } from "../FlightFeasibilityCard";
import { FlightSoraCard } from "../FlightSoraCard";
import { estimateRouteFeasibility } from "../flightUtils";
import type { Drone, Flight, FlightFormPayload, Hub } from "@/types";
import { FlightIdentitySection } from "./FlightIdentitySection";
import { RouteAltitudeSection } from "./RouteAltitudeSection";
import { ContingencyConfigSection } from "./ContingencyConfigSection";
import { SoraComplianceSection } from "./SoraComplianceSection";
import { FlightAuthorizationSummary, FlightConformanceCard } from "./FlightConformanceSummary";

interface FlightDetailsTabProps {
    flightId?: string;
    flight?: Flight | null;
    formData: FlightFormPayload;
    onFormChange: <K extends keyof FlightFormPayload>(
        field: K,
        value: FlightFormPayload[K]
    ) => void;
    mode: "create" | "edit";
    drones: Drone[];
    hubs: Hub[];
    droneOptions: SelectOption[];
    hubOptions: SelectOption[];
    totalDistanceM: number;
    hasUnsavedFeasibilityChanges?: boolean;
    payloadWeightKg?: number;
    expectedInitialBatteryPct?: number;
    isReadOnly: boolean;
    fieldErrors: Record<string, string>;
    onClearFieldError: (field: string) => void;
}

export function FlightDetailsTab({
    flightId,
    flight,
    formData,
    onFormChange,
    mode,
    drones = [],
    hubs = [],
    droneOptions,
    hubOptions,
    totalDistanceM,
    hasUnsavedFeasibilityChanges = false,
    payloadWeightKg,
    expectedInitialBatteryPct,
    isReadOnly = false,
    fieldErrors = {},
    onClearFieldError,
}: FlightDetailsTabProps) {
    const t = useTranslations("flights");
    const { data: currentUser } = useCurrentUser();
    const { isPilot } = usePermissions();
    const { data: allFlights = [] } = useFlightsAll();
    const selectedDrone = useMemo(
        () => drones.find((d) => d.id === formData.droneId) || null,
        [drones, formData.droneId]
    );
    const hasAutoFilledPilotRef = useRef(false);
    const myPilotId = currentUser?.username || "";

    useEffect(() => {
        if (hasAutoFilledPilotRef.current) return;
        if (isPilot && mode === "create" && myPilotId) {
            hasAutoFilledPilotRef.current = true;
            if (!formData.pilotId?.trim()) {
                onFormChange("pilotId", myPilotId);
                onClearFieldError("pilotId");
            }
        }
    }, [isPilot, mode, myPilotId, formData.pilotId, onFormChange, onClearFieldError]);

    const pilotSuggestions = useMemo(() => {
        const ids = new Set<string>();
        for (const item of allFlights) {
            const pid = item.pilotId?.trim();
            if (pid && pid !== myPilotId) ids.add(pid);
        }
        const sortedOthers = Array.from(ids).sort((a, b) => a.localeCompare(b));
        return myPilotId ? [myPilotId, ...sortedOthers] : sortedOthers;
    }, [allFlights, myPilotId]);

    const { data: conformance } = useFlightConformance(
        flightId,
        mode === "edit" && Boolean(flightId)
    );
    const { data: liveFeasibility } = useFlightFeasibility(
        flightId,
        mode === "edit" && Boolean(flightId) && totalDistanceM > 0
    );

    const useLiveFeasibility =
        mode === "edit" && Boolean(liveFeasibility) && !hasUnsavedFeasibilityChanges;
    const previewWindSpeedMs = useLiveFeasibility ? liveFeasibility?.windUsed?.speedMs : undefined;
    const localEstimate = useMemo(
        () =>
            estimateRouteFeasibility(totalDistanceM, selectedDrone, {
                payloadKg: payloadWeightKg,
                expectedInitialBatteryPct,
                windSpeedMs: previewWindSpeedMs,
            }),
        [
            totalDistanceM,
            selectedDrone,
            payloadWeightKg,
            expectedInitialBatteryPct,
            previewWindSpeedMs,
        ]
    );

    const [profileExpanded, setProfileExpanded] = useState(false);
    const hasAnnexOrSoraErrors = Boolean(
        fieldErrors.flightType ||
        fieldErrors.operationCategory ||
        fieldErrors.vlosMode ||
        fieldErrors.lostC2LinkProcedure ||
        fieldErrors.identificationTechnology ||
        fieldErrors.enduranceMinutes ||
        fieldErrors.operatorRegistrationNumber ||
        fieldErrors.aircraftSerialNumber ||
        fieldErrors.priority ||
        fieldErrors.populationDensityClass ||
        fieldErrors.groundMitigationScore ||
        fieldErrors.airspaceEncounterCategory ||
        fieldErrors.arcStrategicMitigation
    );

    return (
        <div className="min-h-full flex flex-col gap-5">
            <FlightIdentitySection
                mode={mode}
                formData={formData}
                onFormChange={onFormChange}
                selectedDrone={selectedDrone}
                hubs={hubs}
                droneOptions={droneOptions}
                hubOptions={hubOptions}
                isReadOnly={isReadOnly}
                fieldErrors={fieldErrors}
                onClearFieldError={onClearFieldError}
            />

            <RouteAltitudeSection
                formData={formData}
                onFormChange={onFormChange}
                pilotSuggestions={pilotSuggestions}
                isReadOnly={isReadOnly}
                fieldErrors={fieldErrors}
                onClearFieldError={onClearFieldError}
            />

            <CollapsibleFormSection
                title={t("details.annexSectionTitle")}
                open={profileExpanded || hasAnnexOrSoraErrors}
                onToggle={() => setProfileExpanded((prev) => !prev)}
            >
                <ContingencyConfigSection
                    formData={formData}
                    onFormChange={onFormChange}
                    isReadOnly={isReadOnly}
                    fieldErrors={fieldErrors}
                />
                <SoraComplianceSection
                    formData={formData}
                    onFormChange={onFormChange}
                    isReadOnly={isReadOnly}
                    fieldErrors={fieldErrors}
                />
            </CollapsibleFormSection>

            <div className="form-group pb-1">
                <label className="form-label" htmlFor="flightNotes">
                    {t("details.notesLabel")}
                </label>
                <textarea
                    id="flightNotes"
                    rows={3}
                    placeholder={t("details.notesPlaceholder")}
                    value={formData.notes || ""}
                    disabled={isReadOnly}
                    onChange={(e) => onFormChange("notes", e.target.value)}
                    className="form-input utm-scroll resize-none"
                />
            </div>

            <div className="empty:hidden -mx-5 px-5 pt-5 border-t border-[var(--color-border-subtle)] divide-y divide-[var(--color-border-subtle)] [&>*+*]:pt-4 [&>*:not(:last-child)]:pb-4">
                {mode === "edit" && flight && <FlightAuthorizationSummary flight={flight} />}

                {mode === "edit" && (
                    <FlightSoraCard flightId={flightId} flight={flight} isReadOnly={isReadOnly} />
                )}

                <FlightFeasibilityCard
                    flightId={flightId}
                    distanceM={totalDistanceM}
                    drone={selectedDrone}
                    localEstimate={localEstimate}
                    liveResult={useLiveFeasibility ? liveFeasibility : undefined}
                    windSpeedMs={previewWindSpeedMs}
                    useLiveResult={useLiveFeasibility}
                    overrideReason={formData.feasibilityOverride}
                />

                <FlightConformanceCard
                    conformance={conformance}
                    fallbackLateralLimit={formData.corridorRadiusM ?? 15}
                    fallbackVerticalLimit={formData.altitudeBufferM ?? 10}
                />
            </div>
        </div>
    );
}
