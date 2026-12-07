"use client";

import { memo, useEffect, useMemo, useRef } from "react";
import type { Entity } from "cesium";
import { useCesium } from "../CesiumContext";
import { getCesium } from "../cesiumLoader";
import { useSceneMorphRevision } from "../useSceneMorphRevision";
import { HUB_STATUS, type Hub, type HubDraftPreview, type HubStatus } from "@/types";
import { getHubIconUri } from "../mapIcons";
import { createTacticalLabel } from "../mapLabels";
import { fitCameraToBounds } from "../cesiumUtils";
import { buildClosedRingCartesian, generateGeodesicCircleRing } from "../cesiumOutlineUtils";

interface HubsLayerProps {
    hubs: Hub[];
    selectedHubId?: string | null;
    autoFitBounds?: boolean;
    draftPreview?: HubDraftPreview | null;
    editingHubId?: string | null;
}

const DRAFT_ENTITY_ID = "__hub_draft_preview__";

function getHubStatusPalette(status: HubStatus | undefined, isSelected: boolean) {
    switch (status) {
        case HUB_STATUS.MAINTENANCE:
            return {
                icon: isSelected ? "#fbbf24" : "#f59e0b",
                fill: "#f59e0b",
                fillAlpha: isSelected ? 0.28 : 0.14,
                outline: isSelected ? "#fcd34d" : "#f59e0b",
                outlineAlpha: isSelected ? 0.95 : 0.72,
            };
        case HUB_STATUS.INACTIVE:
            return {
                icon: isSelected ? "#cbd5e1" : "#94a3b8",
                fill: "#64748b",
                fillAlpha: isSelected ? 0.2 : 0.08,
                outline: isSelected ? "#cbd5e1" : "#94a3b8",
                outlineAlpha: isSelected ? 0.85 : 0.55,
            };
        case HUB_STATUS.ACTIVE:
        default:
            return {
                icon: isSelected ? "#00e5ff" : "#06b6d4",
                fill: "#06b6d4",
                fillAlpha: isSelected ? 0.24 : 0.12,
                outline: isSelected ? "#00e5ff" : "#06b6d4",
                outlineAlpha: isSelected ? 0.95 : 0.7,
            };
    }
}

const EMPTY_HUBS: Hub[] = [];

interface RenderedHubMeta {
    entity: Entity;
    status: HubStatus | undefined;
    coordKey: string;
    stackIndex: number;
    labelText: string;
    hasNeighbors: boolean;
    horizontalOrigin: number;
    verticalOrigin: number;
    offsetX: number;
    offsetY: number;
    lat: number;
    lng: number;
    airspaceRadius: number;
}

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
                    if (!viewer.isDestroyed()) {
                        viewer.entities.resumeEvents();
                    }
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
                const coordTotals: Record<string, number> = {};
                const coordHasSelected = new Set<string>();
                for (const h of hubs) {
                    if (editingHubId && h.id === editingHubId && hasDraftPreview) continue;
                    const hLat = h.location?.latitude;
                    const hLng = h.location?.longitude;
                    if (hLat === undefined || hLng === undefined) continue;
                    const key = `${hLat.toFixed(4)}_${hLng.toFixed(4)}`;
                    coordTotals[key] = (coordTotals[key] ?? 0) + 1;
                    if (activeSelectedId === h.id) {
                        coordHasSelected.add(key);
                    }
                }

                const visibleHubCoords: Array<{ id: string; lat: number; lng: number }> = [];
                for (const h of hubs) {
                    if (editingHubId && h.id === editingHubId && hasDraftPreview) continue;
                    const hLat = h.location?.latitude;
                    const hLng = h.location?.longitude;
                    if (hLat === undefined || hLng === undefined) continue;
                    visibleHubCoords.push({ id: h.id, lat: hLat, lng: hLng });
                }

                const coordCounter: Record<string, number> = {};
                const newEntityIds: string[] = [];

                hubs.forEach((hub) => {
                    if (editingHubId && hub.id === editingHubId && hasDraftPreview) {
                        return;
                    }
                    const lat = hub.location?.latitude;
                    const lng = hub.location?.longitude;
                    if (lat === undefined || lng === undefined) return;

                    const isSelected = activeSelectedId === hub.id;
                    const radius = Math.max(hub.airspaceRadius ?? 1500, 50);
                    const floor = hub.airspaceFloor ?? 0;
                    const ceiling = Math.max(hub.airspaceCeiling ?? 120, floor + 10);
                    const palette = getHubStatusPalette(hub.status, isSelected);

                    const coordKey = `${lat.toFixed(4)}_${lng.toFixed(4)}`;
                    const stackIndex = coordCounter[coordKey] ?? 0;
                    coordCounter[coordKey] = stackIndex + 1;
                    const groupCount = coordTotals[coordKey] ?? 1;
                    const showHubLabel =
                        isSelected || (!coordHasSelected.has(coordKey) && stackIndex === 0);
                    const baseHubCode = hub.code || hub.name || "HUB";
                    const hubLabelText =
                        groupCount > 1 ? `${baseHubCode} (+${groupCount - 1})` : baseHubCode;

                    const nearbyNeighbors = visibleHubCoords.filter(
                        (other) =>
                            other.id !== hub.id &&
                            Math.hypot(other.lat - lat, other.lng - lng) < 0.085
                    );
                    const hasNeighbors = nearbyNeighbors.length > 0;
                    let horizontalOrigin = Cesium.HorizontalOrigin.CENTER;
                    let verticalOrigin = Cesium.VerticalOrigin.TOP;
                    let offsetX = 0;
                    let offsetY = isSelected ? 26 : 22;
                    if (hasNeighbors) {
                        const avgLat =
                            nearbyNeighbors.reduce((sum, n) => sum + n.lat, 0) /
                            nearbyNeighbors.length;
                        const avgLng =
                            nearbyNeighbors.reduce((sum, n) => sum + n.lng, 0) /
                            nearbyNeighbors.length;
                        const dx = lng - avgLng;
                        const dy = lat - avgLat;
                        if (Math.abs(dx) >= Math.abs(dy)) {
                            horizontalOrigin =
                                dx >= 0
                                    ? Cesium.HorizontalOrigin.LEFT
                                    : Cesium.HorizontalOrigin.RIGHT;
                            verticalOrigin = Cesium.VerticalOrigin.CENTER;
                            offsetX = dx >= 0 ? 22 : -22;
                            offsetY = dy >= 0 ? -8 : 8;
                        } else {
                            horizontalOrigin = Cesium.HorizontalOrigin.CENTER;
                            verticalOrigin =
                                dy >= 0 ? Cesium.VerticalOrigin.BOTTOM : Cesium.VerticalOrigin.TOP;
                            offsetX = 0;
                            offsetY = dy >= 0 ? -24 : 24;
                        }
                    }
                    const pixelOffset = new Cesium.Cartesian2(offsetX, offsetY);

                    const ringDegrees = generateGeodesicCircleRing(lat, lng, radius, 64);
                    const ringPositions = buildClosedRingCartesian(
                        Cesium,
                        ringDegrees,
                        is3D ? ceiling : 2
                    );

                    const entity = viewer.entities.add({
                        id: hub.id,
                        name: hub.name,
                        position: Cesium.Cartesian3.fromDegrees(
                            lng,
                            lat,
                            is3D ? Math.max(ceiling, 20) : 10
                        ),
                        billboard: {
                            image: getHubIconUri(palette.icon, isSelected, "default"),
                            width: isSelected ? 42 : 34,
                            height: isSelected ? 42 : 34,
                            eyeOffset: new Cesium.Cartesian3(0, 0, -10),
                        },
                        label: showHubLabel
                            ? createTacticalLabel(Cesium, {
                                  text: hubLabelText,
                                  isSelected,
                                  variant: "hub",
                                  fontSize: isSelected ? 11 : hasNeighbors ? 10 : 11,
                                  horizontalOrigin,
                                  verticalOrigin,
                                  pixelOffset,
                                  maxDistance: isSelected ? 250000 : hasNeighbors ? 110000 : 220000,
                              })
                            : undefined,
                        ellipse: {
                            semiMinorAxis: radius,
                            semiMajorAxis: radius,
                            height: is3D ? floor : 0,
                            extrudedHeight: is3D ? ceiling : undefined,
                            material: Cesium.Color.fromAlpha(
                                Cesium.Color.fromCssColorString(palette.fill),
                                palette.fillAlpha
                            ),
                            outline: is3D,
                            outlineColor: Cesium.Color.fromAlpha(
                                Cesium.Color.fromCssColorString(palette.outline),
                                0.45
                            ),
                            outlineWidth: 1,
                        },
                        polyline:
                            ringPositions.length >= 2
                                ? {
                                      positions: ringPositions,
                                      width: isSelected ? 2.8 : 1.8,
                                      material: Cesium.Color.fromCssColorString(
                                          palette.outline
                                      ).withAlpha(palette.outlineAlpha),
                                      clampToGround: false,
                                  }
                                : undefined,
                    });

                    hubMetaRef.current.set(hub.id, {
                        entity,
                        status: hub.status,
                        coordKey,
                        stackIndex,
                        labelText: hubLabelText,
                        hasNeighbors,
                        horizontalOrigin,
                        verticalOrigin,
                        offsetX,
                        offsetY,
                        lat,
                        lng,
                        airspaceRadius: hub.airspaceRadius ?? 1000,
                    });
                    newEntityIds.push(entity.id);
                });

                entityIdsRef.current = newEntityIds;
                lastSignatureRef.current = renderSignature;
                prevSelectedHubIdRef.current = activeSelectedId;
            } finally {
                if (!viewer.isDestroyed()) {
                    viewer.entities.resumeEvents();
                }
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
                    .map((h) => ({
                        lat: h.location?.latitude,
                        lng: h.location?.longitude,
                    }))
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
                const palette = getHubStatusPalette(meta.status, isSelected);
                const entity = meta.entity;

                if (id === prevId || id === selectedHubId) {
                    if (entity.billboard) {
                        const size = isSelected ? 42 : 34;
                        entity.billboard.image = new Cesium.ConstantProperty(
                            getHubIconUri(palette.icon, isSelected, "default")
                        );
                        entity.billboard.width = new Cesium.ConstantProperty(size);
                        entity.billboard.height = new Cesium.ConstantProperty(size);
                    }
                    if (entity.ellipse) {
                        entity.ellipse.material = new Cesium.ColorMaterialProperty(
                            Cesium.Color.fromAlpha(
                                Cesium.Color.fromCssColorString(palette.fill),
                                palette.fillAlpha
                            )
                        );
                        entity.ellipse.outlineColor = new Cesium.ConstantProperty(
                            Cesium.Color.fromAlpha(
                                Cesium.Color.fromCssColorString(palette.outline),
                                0.45
                            )
                        );
                    }
                    if (entity.polyline) {
                        entity.polyline.width = new Cesium.ConstantProperty(isSelected ? 2.8 : 1.8);
                        entity.polyline.material = new Cesium.ColorMaterialProperty(
                            Cesium.Color.fromCssColorString(palette.outline).withAlpha(
                                palette.outlineAlpha
                            )
                        );
                    }
                }

                entity.label = showHubLabel
                    ? new Cesium.LabelGraphics(
                          createTacticalLabel(Cesium, {
                              text: meta.labelText,
                              isSelected,
                              variant: "hub",
                              fontSize: isSelected ? 11 : meta.hasNeighbors ? 10 : 11,
                              horizontalOrigin: meta.horizontalOrigin,
                              verticalOrigin: meta.verticalOrigin,
                              pixelOffset: new Cesium.Cartesian2(
                                  meta.offsetX,
                                  meta.hasNeighbors ? meta.offsetY : isSelected ? 26 : 22
                              ),
                              maxDistance: isSelected
                                  ? 250000
                                  : meta.hasNeighbors
                                    ? 110000
                                    : 220000,
                          })
                      )
                    : undefined;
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

            if (updated) {
                viewer.scene.requestRender();
            }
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

            const existing = viewer.entities.getById(DRAFT_ENTITY_ID);
            if (existing) viewer.entities.remove(existing);

            if (
                draftPreview &&
                Number.isFinite(draftPreview.latitude) &&
                Number.isFinite(draftPreview.longitude) &&
                draftPreview.latitude >= -90 &&
                draftPreview.latitude <= 90 &&
                draftPreview.longitude >= -180 &&
                draftPreview.longitude <= 180
            ) {
                const is3D = viewer.scene.mode === Cesium.SceneMode.SCENE3D;
                const draftRadius = Math.max(draftPreview.airspaceRadius ?? 1500, 50);
                const draftFloor = Math.max(draftPreview.airspaceFloor ?? 0, 0);
                const draftCeiling = Math.max(draftPreview.airspaceCeiling ?? 120, draftFloor + 10);
                const draftRingDegrees = generateGeodesicCircleRing(
                    draftPreview.latitude,
                    draftPreview.longitude,
                    draftRadius,
                    64
                );
                const draftRingPositions = buildClosedRingCartesian(
                    Cesium,
                    draftRingDegrees,
                    is3D ? draftCeiling : 2
                );

                viewer.entities.add({
                    id: DRAFT_ENTITY_ID,
                    name: draftPreview.name || "Draft Hub",
                    position: Cesium.Cartesian3.fromDegrees(
                        draftPreview.longitude,
                        draftPreview.latitude,
                        is3D ? Math.max(draftCeiling, 20) : 10
                    ),
                    billboard: {
                        image: getHubIconUri("#ffffff", false, "draft"),
                        width: 42,
                        height: 42,
                        eyeOffset: new Cesium.Cartesian3(0, 0, -15),
                    },
                    label: createTacticalLabel(Cesium, {
                        text: draftPreview.code?.trim() || draftPreview.name?.trim() || "NEW HUB",
                        isSelected: true,
                        variant: "hub",
                        accentColor: "#ffffff",
                        verticalOrigin: Cesium.VerticalOrigin.TOP,
                        pixelOffset: new Cesium.Cartesian2(0, 26),
                    }),
                    ellipse: {
                        semiMinorAxis: draftRadius,
                        semiMajorAxis: draftRadius,
                        height: is3D ? draftFloor : 0,
                        extrudedHeight: is3D ? draftCeiling : undefined,
                        material: Cesium.Color.fromAlpha(
                            Cesium.Color.fromCssColorString("#ffffff"),
                            0.2
                        ),
                        outline: is3D,
                        outlineColor: Cesium.Color.WHITE.withAlpha(0.6),
                        outlineWidth: 1,
                    },
                    polyline:
                        draftRingPositions.length >= 2
                            ? {
                                  positions: draftRingPositions,
                                  width: 3,
                                  material: Cesium.Color.WHITE,
                                  clampToGround: false,
                              }
                            : undefined,
                });
            }

            viewer.scene.requestRender();
        }

        renderDraftPreview();

        return () => {
            cancelled = true;
            if (viewer && !viewer.isDestroyed()) {
                const existing = viewer.entities.getById(DRAFT_ENTITY_ID);
                if (existing) {
                    viewer.entities.remove(existing);
                    viewer.scene.requestRender();
                }
            }
        };
    }, [viewer, isLoaded, draftPreview, sceneRevision]);

    return null;
});
