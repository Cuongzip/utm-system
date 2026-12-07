"use client";

import { memo, useEffect, useMemo, useRef } from "react";
import type { Entity } from "cesium";
import { useCesium } from "../CesiumContext";
import { getCesium } from "../cesiumLoader";
import { useSceneMorphRevision } from "../useSceneMorphRevision";
import { CONFLICT_SEVERITY, type Conflict, type Flight } from "@/types";
import { getConflictMarkerUri } from "../mapIcons";
import { createTacticalLabel } from "../mapLabels";
import { fitCameraToBounds } from "../cesiumUtils";
import {
    addAltitudeDropLine,
    buildClosedRingCartesian,
    generateGeodesicCircleRing,
} from "../cesiumOutlineUtils";

interface ConflictsLayerProps {
    conflicts: Conflict[];
    flights?: Flight[];
    selectedConflictId?: string | null;
    autoFitBounds?: boolean;
}

function extractRouteMidpoint(flight?: Flight): { lat: number; lng: number; alt: number } | null {
    if (!flight?.plannedRoute) return null;
    let parsed: unknown = flight.plannedRoute;
    if (typeof parsed === "string") {
        try {
            parsed = JSON.parse(parsed);
        } catch {
            return null;
        }
    }
    const coords =
        parsed && typeof parsed === "object" && "coordinates" in parsed
            ? (parsed as { coordinates?: unknown }).coordinates
            : null;
    if (!Array.isArray(coords) || coords.length === 0) return null;
    const mid = coords[Math.floor(coords.length / 2)];
    if (!Array.isArray(mid) || mid.length < 2) return null;
    const lng = Number(mid[0]);
    const lat = Number(mid[1]);
    const alt = typeof mid[2] === "number" ? mid[2] : (flight.cruisingAltitudeM ?? 110);
    if (!Number.isFinite(lat) || !Number.isFinite(lng)) return null;
    return { lat, lng, alt };
}

const EMPTY_CONFLICTS: Conflict[] = [];
const EMPTY_FLIGHTS: Flight[] = [];

interface RenderedConflictMeta {
    entity: Entity;
    lat: number;
    lng: number;
    ringColor: string;
}

export const ConflictsLayer = memo(function ConflictsLayer({
    conflicts = EMPTY_CONFLICTS,
    flights = EMPTY_FLIGHTS,
    selectedConflictId,
    autoFitBounds = true,
}: ConflictsLayerProps) {
    const { viewer, isLoaded } = useCesium();
    const entityIdsRef = useRef<string[]>([]);
    const conflictMetaRef = useRef<Map<string, RenderedConflictMeta>>(new Map());
    const lastSignatureRef = useRef<string>("");
    const selectedConflictIdRef = useRef<string | null | undefined>(selectedConflictId);
    const hasInitialFitRef = useRef(false);
    const lastFocusedIdRef = useRef<string | null>(null);
    const sceneRevision = useSceneMorphRevision(viewer, isLoaded);

    useEffect(() => {
        selectedConflictIdRef.current = selectedConflictId;
    }, [selectedConflictId]);

    const renderSignature = useMemo(() => {
        const parts = [String(sceneRevision), String(conflicts.length)];
        const flightMidMap = new Map<string, string>();
        for (const c of conflicts) {
            let fallbackSig = "";
            if (c.location?.latitude == null || c.location?.longitude == null) {
                for (const fid of [c.primaryFlightId, c.secondaryFlightId]) {
                    if (!fid) continue;
                    let midSig = flightMidMap.get(fid);
                    if (midSig === undefined) {
                        const f = flights.find((item) => item.id === fid);
                        const mid = extractRouteMidpoint(f);
                        midSig = mid ? `${mid.lat},${mid.lng},${mid.alt}` : "";
                        flightMidMap.set(fid, midSig);
                    }
                    fallbackSig += `:${midSig}`;
                }
            }
            parts.push(
                `${c.id}|${c.severity ?? ""}|${c.location?.latitude ?? ""}|${c.location?.longitude ?? ""}|${c.altitude ?? ""}|${c.minSeparationDistance ?? ""}|${c.separationDistance ?? ""}${fallbackSig}`
            );
        }
        return parts.join(";");
    }, [conflicts, flights, sceneRevision]);

    useEffect(() => {
        const conflictMetaMap = conflictMetaRef.current;
        return () => {
            lastSignatureRef.current = "";
            conflictMetaMap.clear();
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
                viewer.scene.requestRender();
            }
            entityIdsRef.current = [];
        };
    }, [viewer, isLoaded]);

    useEffect(() => {
        if (!viewer || !isLoaded || viewer.isDestroyed()) return;
        if (lastSignatureRef.current === renderSignature) return;

        let cancelled = false;

        async function renderConflicts() {
            const Cesium = await getCesium();
            if (!viewer || viewer.isDestroyed() || cancelled) return;

            const activeSelectedId = selectedConflictIdRef.current;
            const conflictCoords: Array<{ id: string; lat: number; lng: number; alt: number }> = [];
            viewer.entities.suspendEvents();
            try {
                entityIdsRef.current.forEach((id) => {
                    const entity = viewer.entities.getById(id);
                    if (entity) viewer.entities.remove(entity);
                });
                entityIdsRef.current = [];
                conflictMetaRef.current.clear();

                const flightMap = new Map(flights.map((f) => [f.id, f]));
                const newEntityIds: string[] = [];

                for (const conflict of conflicts) {
                    const locLat = conflict.location?.latitude;
                    const locLng = conflict.location?.longitude;
                    let lat: number | undefined =
                        typeof locLat === "number" && Number.isFinite(locLat) ? locLat : undefined;
                    let lng: number | undefined =
                        typeof locLng === "number" && Number.isFinite(locLng) ? locLng : undefined;
                    let alt = conflict.altitude ?? 110;

                    if (lat === undefined || lng === undefined) {
                        const primaryMid = conflict.primaryFlightId
                            ? extractRouteMidpoint(flightMap.get(conflict.primaryFlightId))
                            : null;
                        const secondaryMid = conflict.secondaryFlightId
                            ? extractRouteMidpoint(flightMap.get(conflict.secondaryFlightId))
                            : null;
                        if (primaryMid && secondaryMid) {
                            lat = (primaryMid.lat + secondaryMid.lat) / 2;
                            lng = (primaryMid.lng + secondaryMid.lng) / 2;
                            alt = (primaryMid.alt + secondaryMid.alt) / 2;
                        } else if (primaryMid) {
                            lat = primaryMid.lat;
                            lng = primaryMid.lng;
                            alt = primaryMid.alt;
                        }
                    }

                    if (lat === undefined || lng === undefined) continue;

                    conflictCoords.push({ id: conflict.id, lat, lng, alt });

                    const isSelected = activeSelectedId
                        ? activeSelectedId === conflict.id
                        : conflicts.length === 1;
                    const isSevere =
                        conflict.severity === CONFLICT_SEVERITY.EMERGENCY ||
                        conflict.severity === CONFLICT_SEVERITY.CRITICAL ||
                        conflict.severity === CONFLICT_SEVERITY.HIGH;
                    const ringColor = isSevere ? "#ef4444" : "#f59e0b";
                    const radiusM = Math.max(conflict.minSeparationDistance ?? 150, 140);
                    const resolvedAlt = Math.max(alt, 20);

                    const sepText =
                        conflict.separationDistance != null
                            ? `CPA ${Math.round(conflict.separationDistance)}m`
                            : "CONFLICT";

                    const ringDegrees = generateGeodesicCircleRing(lat, lng, radiusM, 48);
                    const ringPositions = buildClosedRingCartesian(Cesium, ringDegrees, 2);

                    const entityId = `conflict-marker-${conflict.id}`;
                    const entity = viewer.entities.add({
                        id: entityId,
                        name: `Conflict ${sepText}`,
                        position: Cesium.Cartesian3.fromDegrees(lng, lat, resolvedAlt),
                        billboard: {
                            image: getConflictMarkerUri(isSevere ? "high" : "medium"),
                            width: isSelected ? 38 : 32,
                            height: isSelected ? 38 : 32,
                            eyeOffset: new Cesium.Cartesian3(0, 0, -40),
                            disableDepthTestDistance: Number.POSITIVE_INFINITY,
                        },
                        label: createTacticalLabel(Cesium, {
                            text: sepText,
                            isSelected: true,
                            variant: "alert",
                            accentColor: isSevere ? "#fca5a5" : "#fcd34d",
                            pixelOffset: new Cesium.Cartesian2(0, -26),
                            eyeOffset: new Cesium.Cartesian3(0, 0, -40),
                            maxDistance: 120000,
                        }),
                        ellipse: {
                            semiMajorAxis: radiusM,
                            semiMinorAxis: radiusM,
                            height: 0,
                            material: Cesium.Color.fromAlpha(
                                Cesium.Color.fromCssColorString(ringColor),
                                isSelected ? 0.22 : 0.14
                            ),
                            outline: false,
                        },
                        polyline:
                            ringPositions.length >= 2
                                ? {
                                      positions: ringPositions,
                                      width: isSelected ? 2.6 : 1.8,
                                      material:
                                          Cesium.Color.fromCssColorString(ringColor).withAlpha(
                                              0.92
                                          ),
                                      clampToGround: false,
                                  }
                                : undefined,
                    });
                    conflictMetaRef.current.set(conflict.id, { entity, lat, lng, ringColor });
                    newEntityIds.push(entityId);

                    const dropId = addAltitudeDropLine(Cesium, viewer, {
                        id: `conflict-drop-${conflict.id}`,
                        lng,
                        lat,
                        altitudeM: resolvedAlt,
                        colorCss: ringColor,
                        alpha: 0.65,
                    });
                    if (dropId) newEntityIds.push(dropId);
                }

                entityIdsRef.current = newEntityIds;
                lastSignatureRef.current = renderSignature;
            } finally {
                if (!viewer.isDestroyed()) {
                    viewer.entities.resumeEvents();
                }
            }

            if (activeSelectedId && lastFocusedIdRef.current !== activeSelectedId) {
                const target = conflictCoords.find((c) => c.id === activeSelectedId);
                if (target) {
                    lastFocusedIdRef.current = activeSelectedId;
                    fitCameraToBounds(viewer, [{ lat: target.lat, lng: target.lng }], {
                        animate: true,
                        duration: 0.9,
                        minHeight: 5500,
                    });
                }
            } else if (autoFitBounds && !hasInitialFitRef.current && conflictCoords.length > 0) {
                hasInitialFitRef.current = true;
                const focusPoints = conflictCoords.map((c) => ({
                    lat: c.lat,
                    lng: c.lng,
                }));

                fitCameraToBounds(viewer, focusPoints, {
                    animate: false,
                    minHeight: 3800,
                    maxHeight: 9500,
                    paddingMultiplier: 1.5,
                });
            }

            viewer.scene.requestRender();
        }

        renderConflicts();

        return () => {
            cancelled = true;
        };
    }, [viewer, isLoaded, renderSignature, conflicts, flights, autoFitBounds]);

    useEffect(() => {
        if (!viewer || !isLoaded || viewer.isDestroyed() || conflictMetaRef.current.size === 0) {
            return;
        }
        let cancelled = false;
        const singleDefault = !selectedConflictId && conflicts.length === 1;
        async function syncConflictSelection() {
            const Cesium = await getCesium();
            if (cancelled || !viewer || viewer.isDestroyed()) return;

            for (const [id, meta] of conflictMetaRef.current.entries()) {
                const isSelected = selectedConflictId ? selectedConflictId === id : singleDefault;
                const size = isSelected ? 38 : 32;
                if (meta.entity.billboard) {
                    meta.entity.billboard.width = new Cesium.ConstantProperty(size);
                    meta.entity.billboard.height = new Cesium.ConstantProperty(size);
                }
                if (meta.entity.ellipse) {
                    meta.entity.ellipse.material = new Cesium.ColorMaterialProperty(
                        Cesium.Color.fromAlpha(
                            Cesium.Color.fromCssColorString(meta.ringColor),
                            isSelected ? 0.22 : 0.14
                        )
                    );
                }
                if (meta.entity.polyline) {
                    meta.entity.polyline.width = new Cesium.ConstantProperty(
                        isSelected ? 2.6 : 1.8
                    );
                }
            }

            if (selectedConflictId && lastFocusedIdRef.current !== selectedConflictId) {
                const target = conflictMetaRef.current.get(selectedConflictId);
                if (target) {
                    lastFocusedIdRef.current = selectedConflictId;
                    fitCameraToBounds(viewer, [{ lat: target.lat, lng: target.lng }], {
                        animate: true,
                        duration: 0.9,
                        minHeight: 5500,
                    });
                }
            }
            viewer.scene.requestRender();
        }
        void syncConflictSelection();
        return () => {
            cancelled = true;
        };
    }, [viewer, isLoaded, selectedConflictId, conflicts.length]);

    return null;
});
