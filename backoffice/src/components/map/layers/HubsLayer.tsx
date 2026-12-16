import { memo, useEffect, useMemo, useRef } from "react";
import { useCesium } from "../CesiumContext";
import { getCesium } from "../cesiumLoader";
import { useSceneMorphRevision } from "../useSceneMorphRevision";
import type { Hub, HubDraftPreview } from "@/types";
import { fitCameraToBounds } from "../cesiumUtils";
import { computeVertiportHubGeometries } from "./vertiportGeometryBuilder";
import {
    HUB_DRAFT_ENTITY_ID,
    addVertiportHubEntity,
    applyHubSelectionVisuals,
    renderVertiportDraftEntity,
    type RenderedHubMeta,
} from "./hubEntityHelpers";

interface HubsLayerProps {
    hubs: Hub[];
    selectedHubId?: string | null;
    autoFitBounds?: boolean;
    draftPreview?: HubDraftPreview | null;
    editingHubId?: string | null;
}

const EMPTY_HUBS: Hub[] = [];

export const HubsLayer = memo(function HubsLayer({
    hubs = EMPTY_HUBS,
    selectedHubId,
    autoFitBounds = true,
    draftPreview = null,
    editingHubId = null,
}: HubsLayerProps) {
    const { viewer, isLoaded } = useCesium();
    const entityIdsRef = useRef<string[]>([]);
    const hubMetaRef = useRef<Map<string, RenderedHubMeta>>(new Map());
    const lastSignatureRef = useRef<string>("");
    const selectedHubIdRef = useRef<string | null | undefined>(selectedHubId);
    const prevSelectedHubIdRef = useRef<string | null | undefined>(selectedHubId);
    const hasAutoFittedRef = useRef(false);
    const sceneRevision = useSceneMorphRevision(viewer, isLoaded);
    const hasDraftPreview = Boolean(draftPreview);

    useEffect(() => {
        selectedHubIdRef.current = selectedHubId;
    }, [selectedHubId]);

    const renderSignature = useMemo(() => {
        const parts = [String(sceneRevision), hasDraftPreview ? (editingHubId ?? "") : ""];
        for (const h of hubs) {
            parts.push(
                `${h.id}|${h.code ?? ""}|${h.name ?? ""}|${h.status ?? ""}|${h.location?.latitude ?? ""}|${h.location?.longitude ?? ""}|${h.airspaceRadius ?? ""}|${h.airspaceFloor ?? ""}|${h.airspaceCeiling ?? ""}`
            );
        }
        return parts.join(";");
    }, [hubs, sceneRevision, hasDraftPreview, editingHubId]);

    useEffect(() => {
        const hubMetaMap = hubMetaRef.current;
        return () => {
            lastSignatureRef.current = "";
            hubMetaMap.clear();
            if (viewer && !viewer.isDestroyed() && entityIdsRef.current.length > 0) {
                viewer.entities.suspendEvents();
                try {
                    entityIdsRef.current.forEach((id) => {
                        const entity = viewer.entities.getById(id);
                        if (entity) viewer.entities.remove(entity);
                    });
                } finally {
                    if (!viewer.isDestroyed()) viewer.entities.resumeEvents();
                }
                entityIdsRef.current = [];
                viewer.scene.requestRender();
            }
        };
    }, [viewer, isLoaded]);

    useEffect(() => {
        if (!viewer || !isLoaded || viewer.isDestroyed()) return;
        if (lastSignatureRef.current === renderSignature) return;
        let cancelled = false;

        async function renderHubs() {
            const Cesium = await getCesium();
            if (!viewer || viewer.isDestroyed() || cancelled) return;

            const activeSelectedId = selectedHubIdRef.current;
            viewer.entities.suspendEvents();
            try {
                entityIdsRef.current.forEach((id) => {
                    const entity = viewer.entities.getById(id);
                    if (entity) viewer.entities.remove(entity);
                });
                entityIdsRef.current = [];
                hubMetaRef.current.clear();

                const is3D = viewer.scene.mode === Cesium.SceneMode.SCENE3D;
                const geometries = computeVertiportHubGeometries(
                    hubs,
                    activeSelectedId,
                    editingHubId,
                    hasDraftPreview
                );
                const newEntityIds: string[] = [];

                for (const g of geometries) {
                    const meta = addVertiportHubEntity(Cesium, viewer, g, is3D);
                    hubMetaRef.current.set(g.hub.id, meta);
                    newEntityIds.push(meta.entity.id);
                }

                entityIdsRef.current = newEntityIds;
                lastSignatureRef.current = renderSignature;
                prevSelectedHubIdRef.current = activeSelectedId;
            } finally {
                if (!viewer.isDestroyed()) viewer.entities.resumeEvents();
            }

            if (activeSelectedId && !hasDraftPreview) {
                const target = hubMetaRef.current.get(activeSelectedId);
                if (target) {
                    const zoomHeight = Math.min(Math.max(target.airspaceRadius * 3.6, 2600), 15000);
                    fitCameraToBounds(viewer, [{ lat: target.lat, lng: target.lng }], {
                        animate: true,
                        duration: 0.6,
                        minHeight: zoomHeight,
                    });
                }
            } else if (autoFitBounds && !hasAutoFittedRef.current && hubs.length > 0) {
                hasAutoFittedRef.current = true;
                const valid = hubs
                    .map((h) => ({ lat: h.location?.latitude, lng: h.location?.longitude }))
                    .filter(
                        (c): c is { lat: number; lng: number } =>
                            c.lat !== undefined && c.lng !== undefined
                    );
                if (valid.length > 0) {
                    fitCameraToBounds(viewer, valid, {
                        animate: false,
                        minHeight: 3500,
                        paddingMultiplier: 1.6,
                    });
                }
            }
            viewer.scene.requestRender();
        }

        renderHubs();
        return () => {
            cancelled = true;
        };
    }, [viewer, isLoaded, renderSignature, hubs, autoFitBounds, hasDraftPreview, editingHubId]);

    useEffect(() => {
        if (!viewer || !isLoaded || viewer.isDestroyed()) return;
        const prevId = prevSelectedHubIdRef.current;
        if (prevId === selectedHubId) return;
        prevSelectedHubIdRef.current = selectedHubId;
        if (hubMetaRef.current.size === 0) return;

        const affectedCoordKeys = new Set<string>();
        const prevMeta = prevId ? hubMetaRef.current.get(prevId) : undefined;
        const nextMeta = selectedHubId ? hubMetaRef.current.get(selectedHubId) : undefined;
        if (prevMeta) affectedCoordKeys.add(prevMeta.coordKey);
        if (nextMeta) affectedCoordKeys.add(nextMeta.coordKey);

        let cancelled = false;
        async function syncHubSelection() {
            const Cesium = await getCesium();
            if (cancelled || !viewer || viewer.isDestroyed()) return;

            const selectedCoordKey = nextMeta?.coordKey ?? null;
            let updated = false;
            for (const [id, meta] of hubMetaRef.current.entries()) {
                if (
                    id !== prevId &&
                    id !== selectedHubId &&
                    !affectedCoordKeys.has(meta.coordKey)
                ) {
                    continue;
                }
                const isSelected = selectedHubId === id;
                const showHubLabel =
                    isSelected || (selectedCoordKey !== meta.coordKey && meta.stackIndex === 0);
                applyHubSelectionVisuals(
                    Cesium,
                    meta,
                    isSelected,
                    id === prevId || id === selectedHubId,
                    showHubLabel
                );
                updated = true;
            }

            if (nextMeta && !hasDraftPreview) {
                const zoomHeight = Math.min(Math.max(nextMeta.airspaceRadius * 3.6, 2600), 15000);
                fitCameraToBounds(viewer, [{ lat: nextMeta.lat, lng: nextMeta.lng }], {
                    animate: true,
                    duration: 0.6,
                    minHeight: zoomHeight,
                });
            }
            if (updated) viewer.scene.requestRender();
        }
        void syncHubSelection();
        return () => {
            cancelled = true;
        };
    }, [viewer, isLoaded, selectedHubId, hasDraftPreview]);

    useEffect(() => {
        if (!viewer || !isLoaded || viewer.isDestroyed()) return;
        let cancelled = false;

        async function renderDraftPreview() {
            const Cesium = await getCesium();
            if (!viewer || viewer.isDestroyed() || cancelled) return;
            renderVertiportDraftEntity(Cesium, viewer, draftPreview);
            viewer.scene.requestRender();
        }

        renderDraftPreview();
        return () => {
            cancelled = true;
            if (viewer && !viewer.isDestroyed()) {
                const existing = viewer.entities.getById(HUB_DRAFT_ENTITY_ID);
                if (existing) {
                    viewer.entities.remove(existing);
                    viewer.scene.requestRender();
                }
            }
        };
    }, [viewer, isLoaded, draftPreview, sceneRevision]);

    return null;
});
