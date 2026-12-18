import { memo, useEffect, useMemo, useRef } from "react";
import { useCesium } from "../CesiumContext";
import { getCesium } from "../cesiumLoader";
import { useSceneMorphRevision } from "../useSceneMorphRevision";
import { ACTIVE_FLIGHT_STATUSES, type Flight, type Hub } from "@/types";
import { fitCameraToBounds } from "../cesiumUtils";
import {
    buildFlightsRenderSignature,
    type FlightRouteStyle,
    type RouteLabelVisibility,
} from "./flightCorridorBuilder";
import { renderFlightCorridorEntities } from "./flightCorridorEntities";

interface FlightsLayerProps {
    flights: Flight[];
    selectedFlightId?: string | null;
    highlightedFlightIds?: ReadonlySet<string>;
    foresightTrackedIds?: ReadonlySet<string>;
    dimUnselected?: boolean;
    showRouteLabels?: RouteLabelVisibility;
    routeStyle?: FlightRouteStyle;
    hubs?: Hub[];
    activeOnly?: boolean;
    autoFocusSelected?: boolean;
}

const EMPTY_FLIGHTS: Flight[] = [];

export const FlightsLayer = memo(function FlightsLayer({
    flights = EMPTY_FLIGHTS,
    selectedFlightId,
    highlightedFlightIds,
    foresightTrackedIds,
    dimUnselected = false,
    showRouteLabels = "all",
    routeStyle = "primary",
    hubs,
    activeOnly = false,
    autoFocusSelected = true,
}: FlightsLayerProps) {
    const { viewer, isLoaded } = useCesium();
    const entityIdsRef = useRef<string[]>([]);
    const lastFocusedFlightIdRef = useRef<string | null>(null);
    const lastSignatureRef = useRef<string>("");
    const sceneRevision = useSceneMorphRevision(viewer, isLoaded);

    const targetFlights = useMemo(
        () =>
            activeOnly
                ? flights.filter(
                      (f) =>
                          f.status &&
                          (ACTIVE_FLIGHT_STATUSES as readonly string[]).includes(
                              f.status.toLowerCase()
                          )
                  )
                : flights,
        [flights, activeOnly]
    );

    const renderSignature = useMemo(
        () =>
            buildFlightsRenderSignature({
                targetFlights,
                hubs,
                sceneRevision,
                activeOnly,
                dimUnselected,
                showRouteLabels,
                routeStyle,
                selectedFlightId,
                highlightedFlightIds,
                foresightTrackedIds,
            }),
        [
            targetFlights,
            hubs,
            sceneRevision,
            activeOnly,
            dimUnselected,
            showRouteLabels,
            routeStyle,
            selectedFlightId,
            highlightedFlightIds,
            foresightTrackedIds,
        ]
    );

    useEffect(() => {
        return () => {
            lastSignatureRef.current = "";
            if (viewer && !viewer.isDestroyed()) {
                viewer.entities.suspendEvents();
                try {
                    entityIdsRef.current.forEach((id) => {
                        const entity = viewer.entities.getById(id);
                        if (entity) viewer.entities.remove(entity);
                    });
                } finally {
                    if (!viewer.isDestroyed()) viewer.entities.resumeEvents();
                }
                viewer.scene.requestRender();
            }
            entityIdsRef.current = [];
        };
    }, [viewer, isLoaded]);

    useEffect(() => {
        if (!selectedFlightId) lastFocusedFlightIdRef.current = null;
    }, [selectedFlightId]);

    useEffect(() => {
        if (!viewer || !isLoaded || viewer.isDestroyed()) return;
        if (lastSignatureRef.current === renderSignature) return;
        let cancelled = false;

        async function renderFlights() {
            const Cesium = await getCesium();
            if (!viewer || viewer.isDestroyed() || cancelled) return;
            lastSignatureRef.current = renderSignature;

            viewer.entities.suspendEvents();
            let selectedCoords: number[][] | null = null;
            try {
                entityIdsRef.current.forEach((id) => {
                    const entity = viewer.entities.getById(id);
                    if (entity) viewer.entities.remove(entity);
                });
                const rendered = renderFlightCorridorEntities(Cesium, viewer, {
                    targetFlights,
                    hubs,
                    selectedFlightId,
                    highlightedFlightIds,
                    foresightTrackedIds,
                    dimUnselected,
                    showRouteLabels,
                    routeStyle,
                });
                entityIdsRef.current = rendered.entityIds;
                selectedCoords = rendered.selectedCoords;
            } finally {
                if (!viewer.isDestroyed()) viewer.entities.resumeEvents();
            }

            if (
                autoFocusSelected &&
                selectedFlightId &&
                lastFocusedFlightIdRef.current !== selectedFlightId &&
                selectedCoords &&
                selectedCoords.length >= 2
            ) {
                lastFocusedFlightIdRef.current = selectedFlightId;
                const pts = selectedCoords
                    .filter((pt) => Array.isArray(pt) && pt.length >= 2)
                    .map((pt) => ({ lng: Number(pt[0]), lat: Number(pt[1]) }));
                fitCameraToBounds(viewer, pts, {
                    animate: true,
                    duration: 0.8,
                    minHeight: 1500,
                    paddingMultiplier: 1.5,
                });
            }
            viewer.scene.requestRender();
        }

        renderFlights();
        return () => {
            cancelled = true;
        };
    }, [
        viewer,
        isLoaded,
        renderSignature,
        targetFlights,
        selectedFlightId,
        highlightedFlightIds,
        foresightTrackedIds,
        dimUnselected,
        showRouteLabels,
        routeStyle,
        hubs,
        autoFocusSelected,
    ]);

    return null;
});
