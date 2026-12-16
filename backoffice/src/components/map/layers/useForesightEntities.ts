import { useEffect, useRef } from "react";
import type { Entity } from "cesium";
import { useCesium } from "../CesiumContext";
import { getCesium } from "../cesiumLoader";
import { useSceneMorphRevision } from "../useSceneMorphRevision";
import { createTacticalLabel } from "../mapLabels";
import type { FlightColorPair } from "../flightPalette";
import { addForesightTrackEntities, collectTrackSamples } from "@/lib/cesium/foresightPrimitives";
import {
    addForesightConflictEntities,
    reconcileForesightGhostMarkers,
    type ConflictMarkerMeta,
} from "@/lib/cesium/foresightConflictEntities";
import type { ForesightPrediction } from "@/types";

export interface ForesightLayerProps {
    prediction: ForesightPrediction | null;
    simulatedPrediction: ForesightPrediction | null;
    frameIndex: number;
    selectedConflictId?: string | null;
    flightColorMap?: ReadonlyMap<string, FlightColorPair>;
    previewTargetObjectId?: string | null;
    hideGhostAtZero?: boolean;
}

export function useForesightEntities({
    prediction,
    simulatedPrediction,
    frameIndex,
    selectedConflictId,
    flightColorMap,
    previewTargetObjectId,
    hideGhostAtZero = false,
}: ForesightLayerProps): void {
    const { viewer, isLoaded } = useCesium();
    const staticEntityIdsRef = useRef<string[]>([]);
    const conflictMarkerMetaRef = useRef<Map<string, ConflictMarkerMeta>>(new Map());
    const selectedConflictIdRef = useRef<string | null | undefined>(selectedConflictId);
    const prevSelectedConflictIdRef = useRef<string | null | undefined>(selectedConflictId);
    const ghostEntitiesRef = useRef<Map<string, Entity>>(new Map());
    const ghostColorRef = useRef<Map<string, string>>(new Map());
    const sceneRevision = useSceneMorphRevision(viewer, isLoaded);

    useEffect(() => {
        selectedConflictIdRef.current = selectedConflictId;
    }, [selectedConflictId]);

    const activeData = simulatedPrediction ?? prediction;
    const isSimPreview = Boolean(simulatedPrediction);

    useEffect(() => {
        if (!viewer || !isLoaded || viewer.isDestroyed()) return;

        let cancelled = false;
        const ghostMap = ghostEntitiesRef.current;
        const conflictMarkerMetaMap = conflictMarkerMetaRef.current;

        async function renderStaticTracksAndConflicts() {
            const Cesium = await getCesium();
            if (!viewer || viewer.isDestroyed() || cancelled) return;

            viewer.entities.suspendEvents();
            try {
                for (const id of staticEntityIdsRef.current) {
                    const entity = viewer.entities.getById(id);
                    if (entity) viewer.entities.remove(entity);
                }
                staticEntityIdsRef.current = [];
                conflictMarkerMetaMap.clear();

                if (!activeData) {
                    for (const ghost of ghostMap.values()) viewer.entities.remove(ghost);
                    ghostMap.clear();
                    viewer.scene.requestRender();
                    return;
                }

                const is3D = viewer.scene.mode === Cesium.SceneMode.SCENE3D;
                const nextStaticIds: string[] = [];
                const trackMap = collectTrackSamples(activeData);

                addForesightTrackEntities(Cesium, viewer, {
                    activeData,
                    prediction,
                    isSimPreview,
                    is3D,
                    flightColorMap,
                    previewTargetObjectId,
                    trackMap,
                    nextStaticIds,
                });

                addForesightConflictEntities(Cesium, viewer, {
                    activeData,
                    isSimPreview,
                    is3D,
                    selectedConflictId: selectedConflictIdRef.current,
                    trackMap,
                    conflictMarkerMetaMap,
                    nextStaticIds,
                });

                staticEntityIdsRef.current = nextStaticIds;
                prevSelectedConflictIdRef.current = selectedConflictIdRef.current;
            } finally {
                if (!viewer.isDestroyed()) viewer.entities.resumeEvents();
            }
            viewer.scene.requestRender();
        }

        renderStaticTracksAndConflicts();

        return () => {
            cancelled = true;
            conflictMarkerMetaMap.clear();
            if (viewer && !viewer.isDestroyed()) {
                viewer.entities.suspendEvents();
                try {
                    for (const id of staticEntityIdsRef.current) {
                        const entity = viewer.entities.getById(id);
                        if (entity) viewer.entities.remove(entity);
                    }
                } finally {
                    if (!viewer.isDestroyed()) viewer.entities.resumeEvents();
                }
                viewer.scene.requestRender();
            }
            staticEntityIdsRef.current = [];
        };
    }, [
        viewer,
        isLoaded,
        activeData,
        prediction,
        isSimPreview,
        flightColorMap,
        previewTargetObjectId,
        sceneRevision,
    ]);

    useEffect(() => {
        if (!viewer || !isLoaded || viewer.isDestroyed()) return;
        const prevId = prevSelectedConflictIdRef.current;
        if (prevId === selectedConflictId) return;
        prevSelectedConflictIdRef.current = selectedConflictId;

        const targetIds = new Set<string>();
        if (prevId) targetIds.add(prevId);
        if (selectedConflictId) targetIds.add(selectedConflictId);
        if (targetIds.size === 0 || conflictMarkerMetaRef.current.size === 0) return;

        let cancelled = false;
        async function syncConflictSelection() {
            const Cesium = await getCesium();
            if (cancelled || !viewer || viewer.isDestroyed()) return;
            let updated = false;
            for (const cid of targetIds) {
                const entry = conflictMarkerMetaRef.current.get(cid);
                if (!entry) continue;
                const isSelected = selectedConflictId === cid;
                const size = isSelected ? 38 : 32;
                if (entry.entity.billboard) {
                    if (entry.entity.billboard.width instanceof Cesium.ConstantProperty) {
                        entry.entity.billboard.width.setValue(size);
                    } else {
                        entry.entity.billboard.width = new Cesium.ConstantProperty(size);
                    }
                    if (entry.entity.billboard.height instanceof Cesium.ConstantProperty) {
                        entry.entity.billboard.height.setValue(size);
                    } else {
                        entry.entity.billboard.height = new Cesium.ConstantProperty(size);
                    }
                }
                entry.entity.label = new Cesium.LabelGraphics(
                    createTacticalLabel(Cesium, {
                        text: entry.labelText,
                        isSelected,
                        variant: "alert",
                        accentColor: "#fca5a5",
                        pixelOffset: new Cesium.Cartesian2(0, -24),
                        eyeOffset: new Cesium.Cartesian3(0, 0, -45),
                        maxDistance: 300000,
                    })
                );
                updated = true;
            }
            if (updated) viewer.scene.requestRender();
        }
        void syncConflictSelection();
        return () => {
            cancelled = true;
        };
    }, [viewer, isLoaded, selectedConflictId]);

    useEffect(() => {
        if (!viewer || !isLoaded || viewer.isDestroyed()) return;

        let cancelled = false;
        const ghostMap = ghostEntitiesRef.current;
        const ghostColorMap = ghostColorRef.current;

        async function updateGhostMarkers() {
            const Cesium = await getCesium();
            if (!viewer || viewer.isDestroyed() || cancelled) return;

            viewer.entities.suspendEvents();
            try {
                reconcileForesightGhostMarkers(Cesium, viewer, {
                    activeData,
                    isSimPreview,
                    frameIndex,
                    flightColorMap,
                    previewTargetObjectId,
                    hideGhostAtZero,
                    ghostMap,
                    ghostColorMap,
                });
            } finally {
                if (!viewer.isDestroyed()) viewer.entities.resumeEvents();
            }
            viewer.scene.requestRender();
        }

        updateGhostMarkers();

        return () => {
            cancelled = true;
        };
    }, [
        viewer,
        isLoaded,
        activeData,
        isSimPreview,
        frameIndex,
        flightColorMap,
        previewTargetObjectId,
        hideGhostAtZero,
        sceneRevision,
    ]);

    useEffect(() => {
        const ghostMap = ghostEntitiesRef.current;
        const ghostColors = ghostColorRef.current;
        return () => {
            if (viewer && !viewer.isDestroyed()) {
                viewer.entities.suspendEvents();
                try {
                    for (const ghost of ghostMap.values()) viewer.entities.remove(ghost);
                } finally {
                    if (!viewer.isDestroyed()) viewer.entities.resumeEvents();
                }
                viewer.scene.requestRender();
            }
            ghostMap.clear();
            ghostColors.clear();
        };
    }, [viewer]);
}
