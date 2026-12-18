import { useState, useCallback, useMemo } from "react";
import { useTranslations } from "next-intl";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { toast } from "sonner";
import {
    useMissionWaypoints,
    waypointsValidationSchema,
    sanitizeWaypointForApi,
    syncMissionWaypoints,
    determineActiveTabFromErrors,
} from "@/components/missions";
import { extractIntermediateWaypoints } from "@/components/waypoints";
import { QUERY_KEYS } from "@/hooks";
import { autoPlanHubs } from "@/generated/flight-ops/api/waypoints/waypoints";
import { clearFieldError, parseApiError } from "@/utils";
import { validateSchema } from "@/utils/validation/validateSchema";
import { createMissionBody, updateMissionBody } from "@/generated/flight-ops/zod/missions/missions";
import {
    getInitialMissionFormPayload,
    HUB_STATUS,
    MISSION_STATUS,
    MISSION_SCHEDULE_TYPE,
    STOPOVER_TYPE,
    WAYPOINT_TYPE,
    type Hub,
    type Mission,
    type Waypoint,
    type MissionFormPayload,
    type CreateMissionPayload,
    type UpdateMissionPayload,
} from "@/types";
import type { MissionSaveData } from "./MissionEditor";

function resolveInitialMissionAltitude(
    serverWaypoints: Waypoint[] | undefined,
    departureHub: Hub | null,
    arrivalHub: Hub | null
): number {
    const intermediates = extractIntermediateWaypoints(
        serverWaypoints ?? [],
        departureHub,
        arrivalHub
    );
    const coordWp = intermediates.find(
        (w) =>
            w.waypointType !== WAYPOINT_TYPE.HUB &&
            !w.hubId &&
            typeof w.altitude === "number" &&
            w.altitude > 0
    );
    return coordWp?.altitude ?? 120;
}

interface UseMissionEditorStateParams {
    mode: "create" | "edit";
    initialData?: Mission | null;
    hubs: Hub[];
    onSave: (data: MissionSaveData) => Promise<void>;
}

export function useMissionEditorState({
    mode,
    initialData,
    hubs,
    onSave,
}: UseMissionEditorStateParams) {
    const t = useTranslations("missions");
    const queryClient = useQueryClient();

    const [submitting, setSubmitting] = useState(false);
    const [droneId, setDroneId] = useState(initialData?.droneId || "");
    const [prevInitialData, setPrevInitialData] = useState(initialData);
    const [persistedWaypoints, setPersistedWaypoints] = useState<Waypoint[]>(
        () => initialData?.waypoints ?? []
    );
    const [rawFormData, setFormData] = useState<MissionFormPayload>(() =>
        getInitialMissionFormPayload(initialData)
    );
    const [userTouchedDepartureHub, setUserTouchedDepartureHub] = useState(false);
    const [userTouchedArrivalHub, setUserTouchedArrivalHub] = useState(false);
    const [activeSidebarTab, setActiveSidebarTab] = useState<"details" | "waypoints" | "schedule">(
        "details"
    );
    const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});

    const activeHubs = useMemo(
        () => hubs.filter((h) => (h.status || "").toLowerCase() !== HUB_STATUS.INACTIVE),
        [hubs]
    );

    const formData = useMemo<MissionFormPayload>(() => {
        if (mode !== "create") return rawFormData;
        const defaultHubPool = activeHubs.length > 0 ? activeHubs : hubs;
        return {
            ...rawFormData,
            departureHubId: userTouchedDepartureHub
                ? rawFormData.departureHubId
                : rawFormData.departureHubId || (defaultHubPool[0]?.id ?? ""),
            arrivalHubId: userTouchedArrivalHub
                ? rawFormData.arrivalHubId
                : rawFormData.arrivalHubId ||
                  (defaultHubPool[1]?.id ?? defaultHubPool[0]?.id ?? ""),
        };
    }, [mode, rawFormData, hubs, activeHubs, userTouchedDepartureHub, userTouchedArrivalHub]);

    const handleClearFieldError = (...fields: string[]) =>
        clearFieldError(setFieldErrors, ...fields);

    const isReadOnly = Boolean(
        mode === "edit" && initialData?.status && initialData.status !== MISSION_STATUS.DRAFT
    );

    const handleFormChange = <K extends keyof MissionFormPayload>(
        field: K,
        value: MissionFormPayload[K]
    ) => {
        if (field === "departureHubId") setUserTouchedDepartureHub(true);
        if (field === "arrivalHubId") setUserTouchedArrivalHub(true);
        setFormData((prev) => ({ ...prev, [field]: value }));
    };

    const onClearWaypointErrors = useCallback(() => {
        setFieldErrors((prev) => {
            const next = { ...prev };
            for (const k of Object.keys(next)) {
                if (k.startsWith("waypoints")) delete next[k];
            }
            return next;
        });
    }, []);

    const selectedDepartureHub = useMemo(
        () => hubs.find((h) => h.id === formData.departureHubId) || null,
        [hubs, formData.departureHubId]
    );
    const selectedArrivalHub = useMemo(
        () => hubs.find((h) => h.id === (formData.arrivalHubId || formData.departureHubId)) || null,
        [hubs, formData.arrivalHubId, formData.departureHubId]
    );

    const wpState = useMissionWaypoints({
        initialWaypoints: initialData?.waypoints,
        initialAltitude: resolveInitialMissionAltitude(
            initialData?.waypoints,
            selectedDepartureHub,
            selectedArrivalHub
        ),
        isReadOnly,
        departureHub: selectedDepartureHub,
        arrivalHub: selectedArrivalHub,
        onClearWaypointErrors,
    });

    const onSelectWaypoint = useCallback(
        (wp: Waypoint | null) => {
            wpState.handleSelectWaypoint(wp);
            if (wp) setActiveSidebarTab("waypoints");
        },
        [wpState]
    );

    if (initialData !== prevInitialData) {
        const isDifferentMission = initialData?.id !== prevInitialData?.id;
        setPrevInitialData(initialData);
        const nextFormData = getInitialMissionFormPayload(initialData);
        const nextDepartureHub = hubs.find((h) => h.id === nextFormData.departureHubId) || null;
        const nextArrivalHub =
            hubs.find((h) => h.id === (nextFormData.arrivalHubId || nextFormData.departureHubId)) ||
            null;
        const nextServerWaypoints: Waypoint[] = initialData?.waypoints ?? [];
        const nextIntermediateWaypoints: Waypoint[] = extractIntermediateWaypoints(
            nextServerWaypoints,
            nextDepartureHub,
            nextArrivalHub
        );
        setFormData(nextFormData);
        setDroneId(initialData?.droneId || "");
        setPersistedWaypoints(nextServerWaypoints);
        wpState.setWaypoints(nextIntermediateWaypoints);
        const nextCoordAlt = nextIntermediateWaypoints.find(
            (w) =>
                w.waypointType !== WAYPOINT_TYPE.HUB &&
                !w.hubId &&
                typeof w.altitude === "number" &&
                w.altitude > 0
        )?.altitude;
        if (nextCoordAlt !== undefined) {
            wpState.setDefaultAltitude(nextCoordAlt);
        } else if (isDifferentMission) {
            wpState.setDefaultAltitude(120);
        }
        wpState.setSelectedWaypointId((prevSelected) => {
            if (!prevSelected) return null;
            const stillExists = nextIntermediateWaypoints.some(
                (w) =>
                    (w.id && (w.id === prevSelected || `wp-${w.id}` === prevSelected)) ||
                    (w.tempId && w.tempId === prevSelected)
            );
            return stillExists ? prevSelected : null;
        });
    }

    const autoPlanHubsMutation = useMutation({
        mutationFn: async () => {
            if (!initialData?.id) throw new Error(t("toasts.saveBeforeAutoPlan"));
            const normalizedWaypoints = wpState.waypoints.map((wp, idx) => ({
                ...wp,
                sequence: idx + 1,
            }));
            await syncMissionWaypoints(
                initialData.id,
                persistedWaypoints,
                normalizedWaypoints,
                wpState.defaultAltitude,
                selectedDepartureHub,
                selectedArrivalHub
            );
            return autoPlanHubs(initialData.id, {
                droneId: droneId || undefined,
                preferredStopoverType: STOPOVER_TYPE.RECHARGE,
                persist: true,
            });
        },
        onSuccess: (result) => {
            if (Array.isArray(result.waypoints)) {
                const updatedServerWaypoints = result.waypoints as Waypoint[];
                setPersistedWaypoints(updatedServerWaypoints);
                wpState.setWaypoints(
                    extractIntermediateWaypoints(
                        updatedServerWaypoints,
                        selectedDepartureHub,
                        selectedArrivalHub
                    )
                );
                wpState.setSelectedWaypointId(null);
                onClearWaypointErrors();
                if (initialData?.id) {
                    queryClient.setQueryData(
                        QUERY_KEYS.missionDetail(initialData.id),
                        (old: Mission | undefined) =>
                            old ? { ...old, waypoints: updatedServerWaypoints } : old
                    );
                }
            }
            if (initialData?.id) {
                queryClient.invalidateQueries({
                    queryKey: QUERY_KEYS.missionDetail(initialData.id),
                });
                queryClient.invalidateQueries({
                    queryKey: QUERY_KEYS.missionExecutionPlan(initialData.id),
                });
            }
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.missions });
            const inserted = result.insertedHubCount ?? 0;
            const legs = result.plannedLegCount ?? 1;
            toast.success(
                inserted > 0
                    ? t("toasts.autoPlannedInserted", { count: inserted, legs })
                    : t("toasts.autoPlannedFits", { legs })
            );
        },
        meta: { defaultErrorMessage: t("toasts.autoPlanFailed") },
    });

    const handleSave = async () => {
        if (isReadOnly) return;
        const scheduledIso =
            formData.scheduleType === MISSION_SCHEDULE_TYPE.SCHEDULED && formData.scheduledAt
                ? new Date(formData.scheduledAt).toISOString()
                : undefined;

        const payload = {
            ...(mode === "create" ? { code: formData.code?.toUpperCase() } : {}),
            name: (formData.name || "").trim(),
            description: formData.description?.trim() || undefined,
            departureHubId: formData.departureHubId,
            arrivalHubId: formData.arrivalHubId || formData.departureHubId,
            droneId: droneId || undefined,
            scheduleType: formData.scheduleType,
            scheduledAt: scheduledIso,
            flightType: formData.flightType || "delivery",
            operationCategory: formData.operationCategory || "specific",
            vlosMode: formData.vlosMode || "bvlos",
            lostC2LinkProcedure: formData.lostC2LinkProcedure || "return_to_home",
            priority: formData.specialOperation
                ? Math.max(100, formData.priority ?? 100)
                : (formData.priority ?? 0),
            specialOperation: Boolean(formData.specialOperation),
        };

        setFieldErrors({});
        const schema = mode === "create" ? createMissionBody : updateMissionBody;
        const validation = validateSchema(schema, payload);
        const newFieldErrors: Record<string, string> = {};

        if (formData.scheduleType === MISSION_SCHEDULE_TYPE.SCHEDULED) {
            if (!formData.scheduledAt || !formData.scheduledAt.trim()) {
                newFieldErrors.scheduledAt = t("validation.scheduledRequired");
            } else if (new Date(formData.scheduledAt).getTime() <= Date.now()) {
                newFieldErrors.scheduledAt = t("validation.scheduledFuture");
            }
        }

        const routeWaypoints: Waypoint[] = wpState.waypoints.map((wp, idx) => ({
            ...wp,
            sequence: idx + 1,
        }));
        const waypointValidation = validateSchema(waypointsValidationSchema, {
            waypoints: routeWaypoints.map((w) =>
                sanitizeWaypointForApi(w, wpState.defaultAltitude)
            ),
        });

        if (
            !waypointValidation.success ||
            !validation.success ||
            Object.keys(newFieldErrors).length > 0
        ) {
            if (!waypointValidation.success)
                Object.assign(newFieldErrors, waypointValidation.errors);
            if (!validation.success) Object.assign(newFieldErrors, validation.errors);
            setFieldErrors(newFieldErrors);
            const { tab, firstInvalidWaypointId } = determineActiveTabFromErrors(
                newFieldErrors,
                wpState.waypoints
            );
            setActiveSidebarTab(tab);
            if (firstInvalidWaypointId) wpState.setSelectedWaypointId(firstInvalidWaypointId);
            return;
        }

        setSubmitting(true);
        try {
            await onSave({
                payload: validation.data as CreateMissionPayload | UpdateMissionPayload,
                waypoints: routeWaypoints,
                persistedWaypoints,
                defaultAltitude: wpState.defaultAltitude,
                droneId: droneId || undefined,
            });
        } catch (err: unknown) {
            const parsed = parseApiError(err, t("toasts.saveFailed"));
            if (parsed.fieldErrors && Object.keys(parsed.fieldErrors).length > 0) {
                setFieldErrors((prev) => ({ ...prev, ...parsed.fieldErrors }));
                const { tab, firstInvalidWaypointId } = determineActiveTabFromErrors(
                    parsed.fieldErrors,
                    wpState.waypoints
                );
                setActiveSidebarTab(tab);
                if (firstInvalidWaypointId) wpState.setSelectedWaypointId(firstInvalidWaypointId);
            }
        } finally {
            setSubmitting(false);
        }
    };

    return {
        submitting,
        droneId,
        setDroneId,
        formData,
        handleFormChange,
        activeSidebarTab,
        setActiveSidebarTab,
        fieldErrors,
        handleClearFieldError,
        isReadOnly,
        selectedDepartureHub,
        selectedArrivalHub,
        ...wpState,
        onSelectWaypoint,
        autoPlanHubsMutation,
        handleSave,
    };
}
