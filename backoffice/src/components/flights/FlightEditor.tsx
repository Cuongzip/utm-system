import { useState } from "react";
import { useRouter } from "next/navigation";
import { useTranslations } from "next-intl";
import { SplitMapLayout, StatusBadge, ConfirmDialog } from "@/components/ui";
import { FlightMapEditor } from "./FlightMapEditor";
import { FlightFormSidebar } from "./FlightFormSidebar";
import { PreFlightBriefingModal } from "./PreFlightBriefingModal";
import { FeasibilityOverrideModal } from "./FeasibilityOverrideModal";
import { FlightEditorHeaderActions } from "./FlightEditorHeaderActions";
import { useFlightLifecycleActions } from "./useFlightLifecycleActions";
import { useFlightEditorState } from "./useFlightEditorState";
import { usePermissions } from "@/hooks";
import {
    ACTIVE_FLIGHT_STATUSES,
    DEFAULT_FLIGHT_STATUS,
    FLIGHT_STATUS,
    FLIGHT_AUTHORIZATION_STATUS,
    FEASIBILITY_VERDICT,
    type Hub,
    type Drone,
    type Flight,
    type FlightStatus,
    type FlightAuthorizationStatus,
    type CreateFlightPayload,
    type UpdateFlightPayload,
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
    const tCommon = useTranslations("common");
    const { canAuthorizeFlight } = usePermissions();

    const [briefingOpen, setBriefingOpen] = useState(false);
    const [overrideModalOpen, setOverrideModalOpen] = useState(false);
    const [confirmAbortOpen, setConfirmAbortOpen] = useState(false);

    const state = useFlightEditorState({ mode, initialData, hubs, drones, onSave });

    const flightStatus: FlightStatus = initialData?.status ?? DEFAULT_FLIGHT_STATUS;
    const authStatus: FlightAuthorizationStatus =
        initialData?.authorizationStatus ?? FLIGHT_AUTHORIZATION_STATUS.PENDING;
    const flightLabel =
        state.formData.flightNumber || initialData?.flightNumber || initialData?.id || "";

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
            : state.isReadOnly
              ? t("editor.viewTitle", {
                    flight: state.formData.flightNumber || initialData?.flightNumber || "",
                })
              : t("editor.editTitle", {
                    flight: state.formData.flightNumber || initialData?.flightNumber || "",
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
                    disabled: state.submitting || isLifecyclePending,
                }}
                headerActions={
                    <FlightEditorHeaderActions
                        mode={mode}
                        flightId={initialData?.id}
                        flightStatus={flightStatus}
                        isReadOnly={state.isReadOnly}
                        submitting={state.submitting}
                        loading={loading}
                        isLifecyclePending={isLifecyclePending}
                        isAuthorizing={authorizeFlightMutation.isPending}
                        isStarting={startFlightMutation.isPending}
                        canAuthorizeNow={canAuthorizeNow}
                        authorizeDisabled={state.hasUnsavedFeasibilityChanges}
                        authorizeTitle={
                            state.hasUnsavedFeasibilityChanges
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
                            startFlightMutation.mutate({ flight: initialData!, label: flightLabel })
                        }
                        onComplete={() =>
                            completeFlightMutation.mutate({
                                flight: initialData!,
                                label: flightLabel,
                            })
                        }
                        onRequestAbort={() => setConfirmAbortOpen(true)}
                        onSave={state.handleSave}
                    />
                }
                mapContent={
                    <FlightMapEditor
                        departureHub={state.selectedDepHub}
                        arrivalHub={state.selectedArrHub}
                        waypoints={state.waypoints}
                        cruisingAltitude={state.formData.cruisingAltitudeM ?? 120}
                        onCruisingAltitudeChange={(alt) =>
                            state.handleFormChange("cruisingAltitudeM", alt)
                        }
                        selectedWaypointId={state.selectedWaypointId}
                        onAddWaypoint={state.addWaypoint}
                        onMoveWaypoint={state.moveWaypoint}
                        onSelectWaypoint={state.handleSelectWaypoint}
                        onUndoWaypoint={state.undoWaypoint}
                        onClearWaypoints={state.clearWaypoints}
                        isReadOnly={state.isReadOnly}
                        className="h-full"
                    />
                }
                sidebarContent={
                    <FlightFormSidebar
                        flightId={mode === "edit" ? initialData?.id : undefined}
                        flight={initialData}
                        formData={state.formData}
                        onFormChange={state.handleFormChange}
                        mode={mode}
                        drones={drones}
                        hubs={hubs}
                        departureHub={state.selectedDepHub}
                        arrivalHub={state.selectedArrHub}
                        waypoints={state.waypoints}
                        selectedWaypoint={state.selectedWaypoint}
                        onSelectWaypoint={state.handleSelectWaypoint}
                        onUpdateWaypoint={state.updateWaypoint}
                        onDeleteWaypoint={state.deleteWaypoint}
                        onMoveWaypointOrder={state.moveWaypointOrder}
                        totalDistanceM={state.totalDistanceM}
                        hasUnsavedFeasibilityChanges={state.hasUnsavedFeasibilityChanges}
                        payloadWeightKg={state.initialPayloadKg}
                        expectedInitialBatteryPct={state.initialExpectedBatteryPct}
                        activeTab={state.activeSidebarTab}
                        onTabChange={state.setActiveSidebarTab}
                        fieldErrors={state.fieldErrors}
                        onClearFieldError={state.handleClearFieldError}
                        isReadOnly={state.isReadOnly}
                    />
                }
            />

            <PreFlightBriefingModal
                isOpen={briefingOpen}
                flightId={initialData?.id}
                flightNumber={state.formData.flightNumber || initialData?.flightNumber}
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
                tone="danger"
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
