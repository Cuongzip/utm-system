import { useState, useCallback, useMemo } from "react";
import { useTranslations } from "next-intl";
import {
    useFlightRoute,
    type FlightWaypoint,
    type FlightLineStringGeometry,
} from "./useFlightRoute";
import { buildFlightSavePayload } from "./flightUtils";
import { clearFieldError } from "@/utils";
import {
    getInitialFlightFormPayload,
    EDITABLE_FLIGHT_STATUSES,
    FLIGHT_STATUS,
    HUB_STATUS,
    type Hub,
    type Drone,
    type Flight,
    type FlightStatus,
    type CreateFlightPayload,
    type UpdateFlightPayload,
    type FlightFormPayload,
} from "@/types";

interface UseFlightEditorStateParams {
    mode: "create" | "edit";
    initialData?: Flight | null;
    hubs: Hub[];
    drones: Drone[];
    onSave: (payload: CreateFlightPayload | UpdateFlightPayload) => Promise<void>;
}

export function useFlightEditorState({
    mode,
    initialData,
    hubs,
    drones,
    onSave,
}: UseFlightEditorStateParams) {
    const t = useTranslations("flights");
    const tWp = useTranslations("waypoints");

    const [submitting, setSubmitting] = useState(false);
    const [prevInitialData, setPrevInitialData] = useState(initialData);
    const [rawFormData, setRawFormData] = useState<FlightFormPayload>(() =>
        getInitialFlightFormPayload(initialData)
    );
    const [activeSidebarTab, setActiveSidebarTab] = useState<"details" | "waypoints" | "schedule">(
        "details"
    );
    const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});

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

    const routeState = useFlightRoute({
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
            routeState.isRouteModified)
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
            waypoints: routeState.waypoints,
            computedGeoJsonLineString: routeState.computedGeoJsonLineString,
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

    const { setSelectedWaypointId } = routeState;
    const handleSelectWaypoint = useCallback(
        (wp: FlightWaypoint | null) => {
            setSelectedWaypointId(wp ? String(wp.id || wp.tempId) : null);
            if (wp) setActiveSidebarTab("waypoints");
        },
        [setSelectedWaypointId]
    );

    return {
        submitting,
        formData,
        activeSidebarTab,
        setActiveSidebarTab,
        fieldErrors,
        handleClearFieldError,
        handleFormChange,
        isReadOnly,
        selectedDepHub,
        selectedArrHub,
        ...routeState,
        hasUnsavedFeasibilityChanges,
        initialPayloadKg,
        initialExpectedBatteryPct,
        handleSave,
        handleSelectWaypoint,
    };
}
