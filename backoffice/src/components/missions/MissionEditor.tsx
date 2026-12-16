import { useState } from "react";
import { useRouter } from "next/navigation";
import { useTranslations } from "next-intl";
import { Save, Loader2, Play } from "lucide-react";
import { SplitMapLayout, ChamferButton, StatusBadge } from "@/components/ui";
import { MissionMapEditor, MissionFormSidebar, ExecuteMissionModal } from "@/components/missions";
import type {
    Hub,
    Drone,
    Mission,
    Waypoint,
    CreateMissionPayload,
    UpdateMissionPayload,
} from "@/types";
import { DEFAULT_MISSION_STATUS, EXECUTABLE_MISSION_STATUSES, MISSION_STATUS } from "@/types";
import { useMissionEditorState } from "./useMissionEditorState";

export interface MissionSaveData {
    payload: CreateMissionPayload | UpdateMissionPayload;
    waypoints: Waypoint[];
    persistedWaypoints?: Waypoint[];
    defaultAltitude: number;
    droneId?: string;
}

interface MissionEditorProps {
    mode: "create" | "edit";
    initialData?: Mission | null;
    hubs: Hub[];
    drones: Drone[];
    onSave: (data: MissionSaveData) => Promise<void>;
    onCancel?: () => void;
    loading: boolean;
}

export function MissionEditor({
    mode,
    initialData,
    hubs = [],
    drones = [],
    onSave,
    onCancel,
    loading = false,
}: MissionEditorProps) {
    const router = useRouter();
    const t = useTranslations("missions");
    const tCommon = useTranslations("common");
    const [isExecuteOpen, setIsExecuteOpen] = useState(false);

    const state = useMissionEditorState({ mode, initialData, hubs, onSave });

    const canExecute = Boolean(
        mode === "edit" &&
        initialData?.status &&
        EXECUTABLE_MISSION_STATUSES.has(initialData.status)
    );
    const isReExecute = Boolean(
        initialData?.status &&
        (initialData.status === MISSION_STATUS.COMPLETED ||
            initialData.status === MISSION_STATUS.ABORTED ||
            initialData.status === MISSION_STATUS.FAILED)
    );

    const pageTitle =
        mode === "create"
            ? t("editor.newTitle")
            : state.isReadOnly
              ? t("editor.viewTitle", { name: initialData?.name || "" })
              : t("editor.editTitle", { name: initialData?.name || "" });

    return (
        <>
            <SplitMapLayout
                title={pageTitle}
                badges={
                    mode === "edit" ? (
                        <StatusBadge
                            status={initialData?.status ?? DEFAULT_MISSION_STATUS}
                            showDot
                        />
                    ) : null
                }
                backAction={{
                    label: tCommon("back"),
                    onClick: () => (onCancel ? onCancel() : router.push("/dashboard/missions")),
                    disabled: state.submitting,
                }}
                headerActions={
                    <div className="flex items-center gap-3">
                        {canExecute && (
                            <ChamferButton
                                variant="outline"
                                size="sm"
                                clip="xs"
                                onClick={() => setIsExecuteOpen(true)}
                                disabled={state.submitting || loading}
                            >
                                <Play className="w-3.5 h-3.5 text-slate-700" />
                                <span>
                                    {isReExecute ? t("actions.reExecute") : t("actions.execute")}
                                </span>
                            </ChamferButton>
                        )}

                        {!state.isReadOnly && (
                            <ChamferButton
                                variant="dark"
                                size="sm"
                                clip="sm"
                                onClick={state.handleSave}
                                disabled={state.submitting || loading}
                            >
                                {state.submitting ? (
                                    <Loader2 className="w-4 h-4 animate-spin text-white" />
                                ) : (
                                    <Save className="w-4 h-4 text-white" />
                                )}
                                <span>
                                    {mode === "create"
                                        ? t("editor.saveMission")
                                        : t("editor.updateMission")}
                                </span>
                            </ChamferButton>
                        )}
                    </div>
                }
                mapContent={
                    <MissionMapEditor
                        waypoints={state.waypoints}
                        selectedWaypointId={state.selectedWaypointId}
                        defaultAltitude={state.defaultAltitude}
                        onDefaultAltitudeChange={state.setDefaultAltitude}
                        departureHub={state.selectedDepartureHub}
                        arrivalHub={state.selectedArrivalHub}
                        onAddWaypoint={state.handleAddWaypoint}
                        onMoveWaypoint={state.handleMoveWaypoint}
                        onSelectWaypoint={state.onSelectWaypoint}
                        onUndoWaypoint={state.handleUndoWaypoint}
                        onClearWaypoints={state.handleClearWaypoints}
                        onGenerateHubToHub={state.handleGenerateHubToHub}
                        isReadOnly={state.isReadOnly}
                        className="h-full"
                    />
                }
                sidebarContent={
                    <MissionFormSidebar
                        missionId={initialData?.id}
                        formData={state.formData}
                        onFormChange={state.handleFormChange}
                        droneId={state.droneId}
                        onDroneIdChange={state.setDroneId}
                        drones={drones}
                        hubs={hubs}
                        departureHub={state.selectedDepartureHub}
                        arrivalHub={state.selectedArrivalHub}
                        waypoints={state.waypoints}
                        selectedWaypoint={state.selectedWaypoint}
                        defaultAltitude={state.defaultAltitude}
                        onSelectWaypoint={state.onSelectWaypoint}
                        onAddHubWaypoint={state.handleAddHubWaypoint}
                        onUpdateWaypoint={state.handleUpdateWaypoint}
                        onDeleteWaypoint={state.handleDeleteWaypoint}
                        onMoveWaypointOrder={state.handleMoveWaypointOrder}
                        activeTab={state.activeSidebarTab}
                        onTabChange={state.setActiveSidebarTab}
                        isEdit={mode === "edit"}
                        isReadOnly={state.isReadOnly}
                        onAutoPlanHubs={
                            mode === "edit" && initialData?.id && !state.isReadOnly
                                ? () => state.autoPlanHubsMutation.mutate()
                                : undefined
                        }
                        isAutoPlanning={state.autoPlanHubsMutation.isPending}
                        fieldErrors={state.fieldErrors}
                        onClearFieldError={state.handleClearFieldError}
                    />
                }
            />

            <ExecuteMissionModal
                isOpen={isExecuteOpen}
                mission={initialData ?? null}
                defaultDroneId={state.droneId || undefined}
                onClose={() => setIsExecuteOpen(false)}
            />
        </>
    );
}
