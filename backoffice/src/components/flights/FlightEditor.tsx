"use client";

import { useState, useCallback, useMemo } from "react";
import { useRouter } from "next/navigation";
import { useTranslations } from "next-intl";
import { SplitMapLayout, StatusBadge, ConfirmDialog } from "@/components/ui";
import { FlightMapEditor } from "./FlightMapEditor";
import { FlightFormSidebar } from "./FlightFormSidebar";
import { PreFlightBriefingModal } from "./PreFlightBriefingModal";
import { FeasibilityOverrideModal } from "./FeasibilityOverrideModal";
import { FlightEditorHeaderActions } from "./FlightEditorHeaderActions";
import {
    useFlightRoute,
    type FlightWaypoint,
    type FlightLineStringGeometry,
} from "./useFlightRoute";
import { useFlightLifecycleActions } from "./useFlightLifecycleActions";
import { buildFlightSavePayload } from "./flightUtils";
import { usePermissions } from "@/hooks";
import { clearFieldError } from "@/utils";
import {
    getInitialFlightFormPayload,
    EDITABLE_FLIGHT_STATUSES,
    ACTIVE_FLIGHT_STATUSES,
    DEFAULT_FLIGHT_STATUS,
    FLIGHT_STATUS,
    FLIGHT_AUTHORIZATION_STATUS,
    FEASIBILITY_VERDICT,
    HUB_STATUS,
    type Hub,
    type Drone,
    type Flight,
    type FlightStatus,
    type FlightAuthorizationStatus,
    type CreateFlightPayload,
    type UpdateFlightPayload,
    type FlightFormPayload,
} from "@/types";

interface FlightEditorProps {
    mode: "create" | "edit";
    initialData?: Flight | null;
    hubs: Hub[];
    drones: Drone[];
    onSave: (payload: CreateFlightPayload | UpdateFlightPayload) => Promise<void>;
    onCancel?: () => void;
    loading: boolean;
    onBackToReplay?: () => void;
}

export function FlightEditor({
    mode,
    initialData,
    hubs = [],
    drones = [],
    onSave,
    onCancel,
    loading = false,
    onBackToReplay,
}: FlightEditorProps) {
    const router = useRouter();
    const t = useTranslations("flights");
    const tWp = useTranslations("waypoints");
    const tCommon = useTranslations("common");
    const { canAuthorizeFlight } = usePermissions();

    const [submitting, setSubmitting] = useState(false);
    const [briefingOpen, setBriefingOpen] = useState(false);
    const [overrideModalOpen, setOverrideModalOpen] = useState(false);
    const [confirmAbortOpen, setConfirmAbortOpen] = useState(false);
    const [prevInitialData, setPrevInitialData] = useState(initialData);
    const [rawFormData, setRawFormData] = useState<FlightFormPayload>(() =>
        getInitialFlightFormPayload(initialData)
    );

    if (initialData && initialData !== prevInitialData) {
        setPrevInitialData(initialData);
        setRawFormData(getInitialFlightFormPayload(initialData));
    }

    const activeHubs = useMemo(
        () => hubs.filter((h) => (h.status || "").toLowerCase() !== HUB_STATUS.INACTIVE),
        [hubs]
    );

    const formData = useMemo<FlightFormPayload>(() => {
        if (mode !== "create") return rawFormData;
        const defaultHubPool = activeHubs.length > 0 ? activeHubs : hubs;
        return {
            ...rawFormData,
            droneId: rawFormData.droneId || (drones[0]?.id ?? ""),
            departureHubId: rawFormData.departureHubId || (defaultHubPool[0]?.id ?? ""),
            arrivalHubId:
                rawFormData.arrivalHubId || (defaultHubPool[1]?.id ?? defaultHubPool[0]?.id ?? ""),
        };
    }, [mode, rawFormData, drones, hubs, activeHubs]);

    const [activeSidebarTab, setActiveSidebarTab] = useState<"details" | "waypoints" | "schedule">(
        "details"
    );
    const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
    const handleClearFieldError = useCallback(
        (...fields: string[]) => clearFieldError(setFieldErrors, ...fields),
        []
    );

    const handleFormChange = useCallback(
        <K extends keyof FlightFormPayload>(field: K, value: FlightFormPayload[K]) => {
            setRawFormData((prev) => ({ ...prev, [field]: value }));
            handleClearFieldError(field);
        },
        [handleClearFieldError]
    );

    const isReadOnly = Boolean(
        mode === "edit" &&
        initialData &&
        !EDITABLE_FLIGHT_STATUSES.includes(initialData.status as FlightStatus)
    );

    const selectedDepHub = useMemo(
        () => hubs.find((h) => h.id === formData.departureHubId) || null,
        [hubs, formData.departureHubId]
    );

    const selectedArrHub = useMemo(
        () => hubs.find((h) => h.id === formData.arrivalHubId) || null,
        [hubs, formData.arrivalHubId]
    );

    const onClearRouteErrors = useCallback(() => {
        setFieldErrors((prev) => {
            const next = { ...prev };
            delete next.plannedRoute;
            delete next["plannedRoute.coordinates"];
            delete next.route;
            return next;
        });
    }, []);

    const {
        waypoints,
        selectedWaypointId,
        setSelectedWaypointId,
        selectedWaypoint,
        addWaypoint,
        updateWaypoint,
        moveWaypoint,
        deleteWaypoint,
        moveWaypointOrder,
        undoWaypoint,
        clearWaypoints,
        computedGeoJsonLineString,
        totalDistanceM,
        isRouteModified,
    } = useFlightRoute({
        initialWaypoints: initialData?.waypoints,
        initialRoute: initialData?.plannedRoute as FlightLineStringGeometry | string | null,
        departureHub: selectedDepHub,
        arrivalHub: selectedArrHub,
        cruisingAltitude: formData.cruisingAltitudeM ?? 120,
        isReadOnly,
        onClearErrors: onClearRouteErrors,
    });

    const hasUnsavedFeasibilityChanges = Boolean(
        mode === "edit" &&
        initialData &&
        ((formData.droneId || "") !== (initialData.droneId || "") ||
            (formData.departureHubId || "") !== (initialData.departureHubId || "") ||
            (formData.arrivalHubId || "") !== (initialData.arrivalHubId || "") ||
            (formData.cruisingAltitudeM ?? 120) !== (initialData.cruisingAltitudeM ?? 120) ||
            isRouteModified)
    );
    const initialPayloadKg = initialData?.payloadWeightKg ?? undefined;
    const initialExpectedBatteryPct =
        initialData?.status === FLIGHT_STATUS.PLANNED ||
        initialData?.status === FLIGHT_STATUS.SCHEDULED
            ? (initialData.expectedInitialBatteryPct ?? undefined)
            : undefined;

    const handleSave = async () => {
        setFieldErrors({});

        const built = buildFlightSavePayload({
            mode,
            formData,
            waypoints,
            computedGeoJsonLineString,
            departureHub: selectedDepHub,
            arrivalHub: selectedArrHub,
            labels: {
                departureWpName: (hub) => t("editor.departureWpName", { hub }),
                arrivalWpName: (hub) => t("editor.arrivalWpName", { hub }),
                defaultWaypointName: (seq) => tWp("defaultWaypointName", { seq }),
            },
        });

        if (!built.success) {
            setFieldErrors(built.errors);
            setActiveSidebarTab(built.targetTab);
            return;
        }

        setSubmitting(true);
        try {
            await onSave(built.payload);
        } finally {
            setSubmitting(false);
        }
    };

    const handleSelectWaypoint = useCallback(
        (wp: FlightWaypoint | null) => {
            setSelectedWaypointId(wp ? String(wp.id || wp.tempId) : null);
            if (wp) {
                setActiveSidebarTab("waypoints");
            }
        },
        [setSelectedWaypointId]
    );

    const flightStatus: FlightStatus = initialData?.status ?? DEFAULT_FLIGHT_STATUS;
    const authStatus: FlightAuthorizationStatus =
        initialData?.authorizationStatus ?? FLIGHT_AUTHORIZATION_STATUS.PENDING;
    const flightLabel = formData.flightNumber || initialData?.flightNumber || initialData?.id || "";

    const {
        authorizeFlightMutation,
        startFlightMutation,
        completeFlightMutation,
        abortFlightMutation,
        isLifecyclePending,
    } = useFlightLifecycleActions({
        onAborted: () => setConfirmAbortOpen(false),
        onOverrideRequired: () => setOverrideModalOpen(true),
    });

    const canAuthorizeNow = Boolean(
        mode === "edit" &&
        initialData?.id &&
        canAuthorizeFlight &&
        (flightStatus === FLIGHT_STATUS.PLANNED || flightStatus === FLIGHT_STATUS.SCHEDULED) &&
        authStatus === FLIGHT_AUTHORIZATION_STATUS.PENDING
    );
    const canStartNow = Boolean(
        mode === "edit" && initialData?.id && flightStatus === FLIGHT_STATUS.AUTHORIZED
    );
    const canCompleteOrAbortNow = Boolean(
        mode === "edit" && initialData?.id && ACTIVE_FLIGHT_STATUSES.includes(flightStatus)
    );

    const pageTitle =
        mode === "create"
            ? t("editor.newTitle")
            : isReadOnly
              ? t("editor.viewTitle", {
                    flight: formData.flightNumber || initialData?.flightNumber || "",
                })
              : t("editor.editTitle", {
                    flight: formData.flightNumber || initialData?.flightNumber || "",
                });

    return (
        <>
            <SplitMapLayout
                title={pageTitle}
                badges={
                    mode === "edit" ? (
                        <div className="flex items-center gap-2 flex-wrap">
                            <StatusBadge status={flightStatus} showDot />
                            {initialData?.operationalIntentState &&
                                initialData.operationalIntentState.toLowerCase() !==
                                    flightStatus.toLowerCase() && (
                                    <StatusBadge
                                        status={initialData.operationalIntentState}
                                        dotShape="circle"
                                    />
                                )}
                        </div>
                    ) : null
                }
                backAction={{
                    label: tCommon("back"),
                    onClick: () => (onCancel ? onCancel() : router.push("/dashboard/flights")),
                    disabled: submitting || isLifecyclePending,
                }}
                headerActions={
                    <FlightEditorHeaderActions
                        mode={mode}
                        flightId={initialData?.id}
                        flightStatus={flightStatus}
                        isReadOnly={isReadOnly}
                        submitting={submitting}
                        loading={loading}
                        isLifecyclePending={isLifecyclePending}
                        isAuthorizing={authorizeFlightMutation.isPending}
                        isStarting={startFlightMutation.isPending}
                        canAuthorizeNow={canAuthorizeNow}
                        authorizeDisabled={hasUnsavedFeasibilityChanges}
                        authorizeTitle={
                            hasUnsavedFeasibilityChanges
                                ? t("editor.saveBeforeAuthorize")
                                : undefined
                        }
                        canStartNow={canStartNow}
                        canCompleteOrAbortNow={canCompleteOrAbortNow}
                        onBackToReplay={onBackToReplay}
                        onOpenBriefing={() => setBriefingOpen(true)}
                        onAuthorize={() => {
                            if (
                                initialData?.feasibilityVerdict === FEASIBILITY_VERDICT.NO_GO &&
                                !initialData.feasibilityOverride?.trim()
                            ) {
                                setOverrideModalOpen(true);
                                return;
                            }
                            authorizeFlightMutation.mutate({
                                flight: initialData!,
                                label: flightLabel,
                            });
                        }}
                        onStart={() =>
                            startFlightMutation.mutate({
                                flight: initialData!,
                                label: flightLabel,
                            })
                        }
                        onComplete={() =>
                            completeFlightMutation.mutate({
                                flight: initialData!,
                                label: flightLabel,
                            })
                        }
                        onRequestAbort={() => setConfirmAbortOpen(true)}
                        onSave={handleSave}
                    />
                }
                mapContent={
                    <FlightMapEditor
                        departureHub={selectedDepHub}
                        arrivalHub={selectedArrHub}
                        waypoints={waypoints}
                        cruisingAltitude={formData.cruisingAltitudeM ?? 120}
                        onCruisingAltitudeChange={(alt) =>
                            handleFormChange("cruisingAltitudeM", alt)
                        }
                        selectedWaypointId={selectedWaypointId}
                        onAddWaypoint={addWaypoint}
                        onMoveWaypoint={moveWaypoint}
                        onSelectWaypoint={handleSelectWaypoint}
                        onUndoWaypoint={undoWaypoint}
                        onClearWaypoints={clearWaypoints}
                        isReadOnly={isReadOnly}
                        className="h-full"
                    />
                }
                sidebarContent={
                    <FlightFormSidebar
                        flightId={mode === "edit" ? initialData?.id : undefined}
                        flight={initialData}
                        formData={formData}
                        onFormChange={handleFormChange}
                        mode={mode}
                        drones={drones}
                        hubs={hubs}
                        departureHub={selectedDepHub}
                        arrivalHub={selectedArrHub}
                        waypoints={waypoints}
                        selectedWaypoint={selectedWaypoint}
                        onSelectWaypoint={handleSelectWaypoint}
                        onUpdateWaypoint={updateWaypoint}
                        onDeleteWaypoint={deleteWaypoint}
                        onMoveWaypointOrder={moveWaypointOrder}
                        totalDistanceM={totalDistanceM}
                        hasUnsavedFeasibilityChanges={hasUnsavedFeasibilityChanges}
                        payloadWeightKg={initialPayloadKg}
                        expectedInitialBatteryPct={initialExpectedBatteryPct}
                        activeTab={activeSidebarTab}
                        onTabChange={setActiveSidebarTab}
                        fieldErrors={fieldErrors}
                        onClearFieldError={handleClearFieldError}
                        isReadOnly={isReadOnly}
                    />
                }
            />

            <PreFlightBriefingModal
                isOpen={briefingOpen}
                flightId={initialData?.id}
                flightNumber={formData.flightNumber || initialData?.flightNumber}
                flight={initialData}
                onClose={() => setBriefingOpen(false)}
            />

            <FeasibilityOverrideModal
                isOpen={overrideModalOpen}
                flightId={initialData?.id}
                flightLabel={flightLabel}
                verdict={initialData?.feasibilityVerdict}
                onClose={() => setOverrideModalOpen(false)}
            />

            <ConfirmDialog
                isOpen={confirmAbortOpen}
                onClose={() => setConfirmAbortOpen(false)}
                onConfirm={() =>
                    abortFlightMutation.mutate({ flight: initialData!, label: flightLabel })
                }
                title={t("editor.abortActiveTitle")}
                description={t("editor.abortActiveDesc", { flight: flightLabel })}
                confirmText={t("abortDialog.confirm")}
                loading={abortFlightMutation.isPending}
            />
        </>
    );
}
