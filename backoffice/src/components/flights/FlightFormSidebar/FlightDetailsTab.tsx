"use client";

import { useEffect, useMemo, useRef, useState } from "react";
import { useTranslations } from "next-intl";
import { Check, ChevronDown } from "lucide-react";
import {
    CustomSelect,
    FormInput,
    AutoGenInput,
    StatusBadge,
    type SelectOption,
} from "@/components/ui";
import {
    useCurrentUser,
    useFlightConformance,
    useFlightFeasibility,
    useFlightsAll,
    usePermissions,
} from "@/hooks";
import { cn } from "@/lib";
import { FlightFeasibilityCard } from "../FlightFeasibilityCard";
import { FlightSoraCard } from "../FlightSoraCard";
import { estimateRouteFeasibility } from "../flightUtils";
import {
    AIRSPACE_ENCOUNTER_CATEGORY,
    CONFORMANCE_STATUS,
    FLIGHT_TYPE,
    IDENTIFICATION_TECHNOLOGY,
    LOST_C2_LINK_PROCEDURE,
    OPERATION_CATEGORY,
    POPULATION_DENSITY_CLASS,
    VLOS_MODE,
    type Drone,
    type Flight,
    type FlightFormPayload,
    type Hub,
} from "@/types";
import { formatDateTime } from "@/utils";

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
        for (const flight of allFlights) {
            const pid = flight.pilotId?.trim();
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

    const showLiveConformance = Boolean(
        conformance?.status && conformance.status !== CONFORMANCE_STATUS.UNKNOWN
    );
    const lateralErr = conformance?.crossTrackErrorM;
    const lateralLimit = conformance?.corridorRadiusM ?? formData.corridorRadiusM ?? 15;
    const verticalErr = conformance?.verticalErrorM;
    const verticalLimit = conformance?.altitudeBufferM ?? formData.altitudeBufferM ?? 10;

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
    const isProfileOpen = profileExpanded || hasAnnexOrSoraErrors;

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

    const selectedFlightTypeVal = formData.flightType || FLIGHT_TYPE.DELIVERY;
    const selectedCategoryVal = formData.operationCategory || OPERATION_CATEGORY.SPECIFIC;
    const selectedVlosVal = formData.vlosMode || VLOS_MODE.BVLOS;
    const effectivePriority = formData.specialOperation ? 100 : (formData.priority ?? 0);
    const profileSummary = [
        flightTypeOptions.find((o) => o.value === selectedFlightTypeVal)?.label ??
            selectedFlightTypeVal,
        operationCategoryOptions.find((o) => o.value === selectedCategoryVal)?.label ??
            selectedCategoryVal,
        selectedVlosVal.toUpperCase(),
        t("details.priorityShort", { value: effectivePriority }),
    ].join(" · ");

    return (
        <div className="space-y-4">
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
                                {t("details.useDroneHub", {
                                    hub: droneHubCode,
                                })}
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

            <div className="rounded-md border border-[var(--color-border-default)] bg-white overflow-hidden">
                <button
                    type="button"
                    aria-expanded={isProfileOpen}
                    onClick={() => setProfileExpanded((prev) => !prev)}
                    className="w-full min-h-11 lg:min-h-0 px-3 py-2.5 bg-[var(--color-surface-subtle)] hover:bg-[var(--color-surface-card)] flex items-center justify-between gap-2 text-left transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]"
                >
                    <div className="min-w-0 flex-1">
                        <span className="text-[11px] font-sans font-bold uppercase tracking-wider text-[var(--color-text-primary)] block">
                            {t("details.annexSectionTitle")}
                        </span>
                        <span className="text-[11px] font-sans text-[var(--color-text-muted)] block truncate mt-0.5">
                            {profileSummary}
                        </span>
                    </div>
                    <ChevronDown
                        aria-hidden="true"
                        className={cn(
                            "w-4 h-4 text-[var(--color-text-muted)] shrink-0 transition-transform duration-150",
                            isProfileOpen && "rotate-180"
                        )}
                    />
                </button>

                {isProfileOpen && (
                    <div className="p-3 border-t border-[var(--color-border-subtle)] space-y-3 bg-white">
                        <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5 items-end">
                            <div className="form-group">
                                <label className="form-label" htmlFor="flightType">
                                    {t("details.flightType")}
                                </label>
                                <CustomSelect
                                    id="flightType"
                                    value={selectedFlightTypeVal}
                                    disabled={isReadOnly}
                                    onValueChange={(val) => {
                                        onFormChange(
                                            "flightType",
                                            val as FlightFormPayload["flightType"]
                                        );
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
                                    value={selectedCategoryVal}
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
                                    value={selectedVlosVal}
                                    disabled={isReadOnly}
                                    onValueChange={(val) =>
                                        onFormChange(
                                            "vlosMode",
                                            val as FlightFormPayload["vlosMode"]
                                        )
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
                                    value={
                                        formData.lostC2LinkProcedure ||
                                        LOST_C2_LINK_PROCEDURE.RETURN_TO_HOME
                                    }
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
                                        {
                                            value: IDENTIFICATION_TECHNOLOGY.NONE,
                                            label: t("details.idNone"),
                                        },
                                    ]}
                                />
                            </div>

                            <div className="form-group">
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
                            </div>

                            <div className="form-group">
                                <FormInput
                                    id="enduranceMinutes"
                                    label={t("details.enduranceMinutes")}
                                    type="number"
                                    min={1}
                                    value={formData.enduranceMinutes ?? ""}
                                    disabled={isReadOnly}
                                    onChange={(e) => {
                                        const val = e.target.value;
                                        onFormChange(
                                            "enduranceMinutes",
                                            val === "" ? undefined : Number(val)
                                        );
                                    }}
                                    placeholder="45"
                                    error={fieldErrors.enduranceMinutes}
                                />
                            </div>

                            <div className="form-group">
                                <FormInput
                                    id="operatorRegistrationNumber"
                                    label={t("details.operatorRegistrationNumber")}
                                    value={formData.operatorRegistrationNumber || ""}
                                    disabled={isReadOnly}
                                    onChange={(e) =>
                                        onFormChange("operatorRegistrationNumber", e.target.value)
                                    }
                                    placeholder="VN-OP-001"
                                    error={fieldErrors.operatorRegistrationNumber}
                                />
                            </div>

                            <div className="form-group sm:col-span-2">
                                <FormInput
                                    id="aircraftSerialNumber"
                                    label={t("details.aircraftSerialNumber")}
                                    value={formData.aircraftSerialNumber || ""}
                                    disabled={isReadOnly}
                                    onChange={(e) =>
                                        onFormChange("aircraftSerialNumber", e.target.value)
                                    }
                                    placeholder="SN-UAS-001"
                                    error={fieldErrors.aircraftSerialNumber}
                                />
                            </div>
                        </div>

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
                                    if (checked) {
                                        onFormChange("priority", 100);
                                    }
                                }}
                                className="h-4 w-4 rounded border-[var(--color-border-control)] accent-[var(--color-accent)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] focus-visible:ring-offset-1 disabled:cursor-not-allowed"
                            />
                            <span>{t("details.specialOperation")}</span>
                        </label>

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
                                    <label
                                        className="form-label"
                                        htmlFor="airspaceEncounterCategory"
                                    >
                                        {t("details.airspaceEncounterCategory")}
                                    </label>
                                    <CustomSelect
                                        id="airspaceEncounterCategory"
                                        value={
                                            formData.airspaceEncounterCategory ||
                                            AIRSPACE_ENCOUNTER_CATEGORY.AEC_10
                                        }
                                        disabled={isReadOnly}
                                        onValueChange={(val) =>
                                            onFormChange(
                                                "airspaceEncounterCategory",
                                                val as FlightFormPayload["airspaceEncounterCategory"]
                                            )
                                        }
                                        options={[
                                            {
                                                value: AIRSPACE_ENCOUNTER_CATEGORY.AEC_1,
                                                label: t("details.aecLabel", {
                                                    code: "AEC-1",
                                                    arc: "ARC-d",
                                                }),
                                            },
                                            {
                                                value: AIRSPACE_ENCOUNTER_CATEGORY.AEC_2,
                                                label: t("details.aecLabel", {
                                                    code: "AEC-2",
                                                    arc: "ARC-d",
                                                }),
                                            },
                                            {
                                                value: AIRSPACE_ENCOUNTER_CATEGORY.AEC_3,
                                                label: t("details.aecLabel", {
                                                    code: "AEC-3",
                                                    arc: "ARC-d",
                                                }),
                                            },
                                            {
                                                value: AIRSPACE_ENCOUNTER_CATEGORY.AEC_4,
                                                label: t("details.aecLabel", {
                                                    code: "AEC-4",
                                                    arc: "ARC-c",
                                                }),
                                            },
                                            {
                                                value: AIRSPACE_ENCOUNTER_CATEGORY.AEC_5,
                                                label: t("details.aecLabel", {
                                                    code: "AEC-5",
                                                    arc: "ARC-c",
                                                }),
                                            },
                                            {
                                                value: AIRSPACE_ENCOUNTER_CATEGORY.AEC_6,
                                                label: t("details.aecLabel", {
                                                    code: "AEC-6",
                                                    arc: "ARC-c",
                                                }),
                                            },
                                            {
                                                value: AIRSPACE_ENCOUNTER_CATEGORY.AEC_7,
                                                label: t("details.aecLabel", {
                                                    code: "AEC-7",
                                                    arc: "ARC-c VLL",
                                                }),
                                            },
                                            {
                                                value: AIRSPACE_ENCOUNTER_CATEGORY.AEC_8,
                                                label: t("details.aecLabel", {
                                                    code: "AEC-8",
                                                    arc: "ARC-c VLL",
                                                }),
                                            },
                                            {
                                                value: AIRSPACE_ENCOUNTER_CATEGORY.AEC_9,
                                                label: t("details.aecLabel", {
                                                    code: "AEC-9",
                                                    arc: "ARC-c VLL",
                                                }),
                                            },
                                            {
                                                value: AIRSPACE_ENCOUNTER_CATEGORY.AEC_10,
                                                label: t("details.aecLabel", {
                                                    code: "AEC-10",
                                                    arc: "ARC-b",
                                                }),
                                            },
                                            {
                                                value: AIRSPACE_ENCOUNTER_CATEGORY.AEC_11,
                                                label: t("details.aecLabel", {
                                                    code: "AEC-11",
                                                    arc: "ARC-b",
                                                }),
                                            },
                                            {
                                                value: AIRSPACE_ENCOUNTER_CATEGORY.AEC_12,
                                                label: t("details.aecLabel", {
                                                    code: "AEC-12",
                                                    arc: "ARC-a",
                                                }),
                                            },
                                        ]}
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
                                                val === ""
                                                    ? 0
                                                    : Math.max(0, Math.min(4, Number(val)))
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
                                                val === ""
                                                    ? 0
                                                    : Math.max(0, Math.min(1, Number(val)))
                                            );
                                        }}
                                        error={fieldErrors.arcStrategicMitigation}
                                    />
                                </div>
                            </div>
                        </div>
                    </div>
                )}
            </div>

            {mode === "edit" && (flight?.authorizationUuid || flight?.activationDeadline) && (
                <div className="rounded-md border border-[var(--color-border-default)] bg-white px-3 py-2 text-[11px] font-sans text-slate-700 space-y-1">
                    {flight.authorizationUuid && (
                        <div className="flex items-center justify-between gap-2">
                            <span className="text-[var(--color-text-muted)]">
                                {t("details.authorizationUuidLabel")}
                            </span>
                            <span
                                className="font-mono text-slate-900 truncate"
                                title={flight.authorizationUuid}
                            >
                                {flight.authorizationUuid}
                            </span>
                        </div>
                    )}
                    {flight.activationDeadline && (
                        <div className="flex items-center justify-between gap-2">
                            <span className="text-[var(--color-text-muted)]">
                                {t("details.activationWindowLabel")}
                            </span>
                            <span className="font-mono text-slate-900 tabular-nums">
                                {formatDateTime(flight.activationDeadline)}
                            </span>
                        </div>
                    )}
                    {flight.activationConfirmedAt && (
                        <div className="flex items-center justify-between gap-2">
                            <span className="text-[var(--color-text-muted)]">
                                {t("details.activationConfirmedLabel")}
                            </span>
                            <span className="font-mono text-slate-900 tabular-nums">
                                {formatDateTime(flight.activationConfirmedAt)}
                            </span>
                        </div>
                    )}
                </div>
            )}

            <div className="form-group">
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
                    className="w-full rounded-md border border-[var(--color-border-default)] bg-[var(--color-surface-panel)] p-2.5 text-xs text-[var(--color-text-primary)] placeholder:text-[var(--color-text-muted)] focus:outline-hidden focus:border-[var(--color-border-dark)] font-sans utm-scroll resize-none disabled:opacity-70"
                />
            </div>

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

            {showLiveConformance && conformance && (
                <div className="px-3 py-2.5 border border-[var(--color-border-default)] rounded-md bg-white flex items-center justify-between gap-2 text-xs">
                    <div className="min-w-0">
                        <span className="text-[11px] font-sans font-bold uppercase tracking-wider text-[var(--color-text-primary)] block">
                            {t("details.corridor4d")}
                        </span>
                        {(lateralErr != null || verticalErr != null) && (
                            <span className="text-[11px] font-sans text-[var(--color-text-secondary)] mt-0.5 block tabular-nums truncate">
                                {t("details.corridorMetrics", {
                                    lat: (lateralErr ?? 0).toFixed(1),
                                    latLimit: lateralLimit,
                                    vert: (verticalErr ?? 0).toFixed(1),
                                    vertLimit: verticalLimit,
                                })}
                            </span>
                        )}
                        {conformance.conformanceRatePct != null && (
                            <span className="text-[11px] font-sans text-[var(--color-text-secondary)] mt-0.5 block tabular-nums truncate">
                                {t("details.conformanceSla", {
                                    rate: conformance.conformanceRatePct.toFixed(1),
                                    count: conformance.excursionCount ?? 0,
                                })}
                            </span>
                        )}
                    </div>
                    <span className="shrink-0">
                        <StatusBadge status={conformance.status!} />
                    </span>
                </div>
            )}
        </div>
    );
}
