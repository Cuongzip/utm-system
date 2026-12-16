import React, { useEffect, useState } from "react";
import type { Viewer } from "cesium";
import { getCesium } from "./cesiumLoader";
import { formatCoordinates, formatDistance } from "@/utils";

const SCALE_STEPS_M = [
    10, 20, 50, 100, 200, 500, 1000, 2000, 5000, 10000, 20000, 50000, 100000,
] as const;

interface TacticalMapStatusBarProps {
    viewer: Viewer | null;
    statusSlot?: React.ReactNode;
    hidden?: boolean;
    inline?: boolean;
}

export function TacticalMapStatusBar({
    viewer,
    statusSlot,
    hidden = false,
    inline = false,
}: TacticalMapStatusBarProps) {
    const [cursorCoord, setCursorCoord] = useState<{ latitude: number; longitude: number } | null>(
        null
    );
    const [cameraHeightM, setCameraHeightM] = useState<number | null>(null);
    const [scaleBar, setScaleBar] = useState<{ label: string; widthPx: number } | null>(null);

    useEffect(() => {
        if (!viewer || viewer.isDestroyed() || hidden) return;

        let cancelled = false;
        let handler: import("cesium").ScreenSpaceEventHandler | null = null;
        let removeCameraChanged: (() => void) | undefined;
        let removeMoveEnd: (() => void) | undefined;
        let removeMorphComplete: (() => void) | undefined;
        let rafId: number | null = null;
        let trailingTimerId: ReturnType<typeof setTimeout> | null = null;
        let lastMoveTs = 0;
        let lastCamSig = "";

        async function setupHudListeners() {
            const Cesium = await getCesium();
            if (cancelled || !viewer || viewer.isDestroyed()) return;

            const pickGround = (screenPos: import("cesium").Cartesian2) => {
                const ray = viewer.camera.getPickRay(screenPos);
                return (
                    (ray ? viewer.scene.globe.pick(ray, viewer.scene) : undefined) ??
                    viewer.camera.pickEllipsoid(screenPos, viewer.scene.globe.ellipsoid)
                );
            };

            const pickScaleGround = (screenPos: import("cesium").Cartesian2) => {
                const ellipsoidPoint = viewer.camera.pickEllipsoid(
                    screenPos,
                    viewer.scene.globe.ellipsoid
                );
                if (ellipsoidPoint) return ellipsoidPoint;
                const ray = viewer.camera.getPickRay(screenPos);
                return ray ? viewer.scene.globe.pick(ray, viewer.scene) : undefined;
            };

            const updateScaleAndCamera = () => {
                if (viewer.isDestroyed()) return;

                const carto = viewer.camera.positionCartographic;
                if (carto && Number.isFinite(carto.height)) {
                    const nextHeight = Math.max(Math.round(carto.height), 10);
                    setCameraHeightM((prev) => (prev === nextHeight ? prev : nextHeight));
                }

                const canvas = viewer.scene.canvas;
                const w = canvas.clientWidth;
                const h = canvas.clientHeight;
                if (w < 120 || h < 80) return;

                const sampleY = h / 2;
                let c1 = pickScaleGround(new Cesium.Cartesian2(w / 2 - 50, sampleY));
                let c2 = pickScaleGround(new Cesium.Cartesian2(w / 2 + 50, sampleY));
                if (!c1 || !c2) {
                    const fallbackY = h * 0.65;
                    c1 = pickScaleGround(new Cesium.Cartesian2(w / 2 - 50, fallbackY));
                    c2 = pickScaleGround(new Cesium.Cartesian2(w / 2 + 50, fallbackY));
                }

                if (c1 && c2) {
                    const g1 = Cesium.Cartographic.fromCartesian(c1);
                    const g2 = Cesium.Cartographic.fromCartesian(c2);
                    const geodesic = new Cesium.EllipsoidGeodesic(g1, g2);
                    const metersPerPixel = geodesic.surfaceDistance / 100;

                    if (Number.isFinite(metersPerPixel) && metersPerPixel > 0) {
                        let chosenStep: number = SCALE_STEPS_M[0];
                        let bestDiff = Number.POSITIVE_INFINITY;
                        for (const step of SCALE_STEPS_M) {
                            const px = step / metersPerPixel;
                            const diff = Math.abs(px - 72);
                            if (px >= 28 && px <= 120 && diff < bestDiff) {
                                bestDiff = diff;
                                chosenStep = step;
                            }
                        }
                        if (!Number.isFinite(bestDiff)) {
                            for (const step of SCALE_STEPS_M) {
                                const diff = Math.abs(step / metersPerPixel - 72);
                                if (diff < bestDiff) {
                                    bestDiff = diff;
                                    chosenStep = step;
                                }
                            }
                        }
                        const widthPx = Math.min(
                            Math.max(Math.round(chosenStep / metersPerPixel), 34),
                            116
                        );
                        const nextLabel = formatDistance(chosenStep);
                        setScaleBar((prev) =>
                            prev && prev.label === nextLabel && prev.widthPx === widthPx
                                ? prev
                                : { label: nextLabel, widthPx }
                        );
                    }
                }
            };

            let lastScaleSyncTs = 0;
            const syncIfCameraChanged = (force = false) => {
                if (viewer.isDestroyed()) return;
                const now = performance.now();
                if (!force && now - lastScaleSyncTs < 120) return;
                const carto = viewer.camera.positionCartographic;
                const canvas = viewer.scene.canvas;
                const h = carto && Number.isFinite(carto.height) ? Math.round(carto.height) : -1;
                const p = Number.isFinite(viewer.camera.pitch)
                    ? Math.round(viewer.camera.pitch * 100)
                    : 0;
                const sig = `${viewer.scene.mode}|${h}|${p}|${canvas.clientWidth}x${canvas.clientHeight}`;
                if (!force && sig === lastCamSig) return;
                lastCamSig = sig;
                lastScaleSyncTs = now;
                updateScaleAndCamera();
            };

            const scheduleThrottledScaleUpdate = () => {
                syncIfCameraChanged(false);
                if (trailingTimerId !== null) clearTimeout(trailingTimerId);
                trailingTimerId = setTimeout(() => {
                    trailingTimerId = null;
                    if (!cancelled && !viewer.isDestroyed()) syncIfCameraChanged(true);
                }, 130);
            };

            const scheduleFinalScaleUpdate = () => {
                if (trailingTimerId !== null) {
                    clearTimeout(trailingTimerId);
                    trailingTimerId = null;
                }
                if (rafId !== null) cancelAnimationFrame(rafId);
                rafId = requestAnimationFrame(() => {
                    rafId = null;
                    if (!cancelled && !viewer.isDestroyed()) {
                        lastCamSig = "";
                        syncIfCameraChanged(true);
                    }
                });
            };

            syncIfCameraChanged(true);
            removeCameraChanged = viewer.camera.changed.addEventListener(
                scheduleThrottledScaleUpdate
            );
            removeMoveEnd = viewer.camera.moveEnd.addEventListener(scheduleFinalScaleUpdate);
            removeMorphComplete =
                viewer.scene.morphComplete.addEventListener(scheduleFinalScaleUpdate);

            const moveHandler = new Cesium.ScreenSpaceEventHandler(viewer.scene.canvas);
            moveHandler.setInputAction((movement: { endPosition: import("cesium").Cartesian2 }) => {
                const now = performance.now();
                if (now - lastMoveTs < 65 || viewer.isDestroyed()) return;
                lastMoveTs = now;

                const cartesian = pickGround(movement.endPosition);
                if (cartesian) {
                    const carto = Cesium.Cartographic.fromCartesian(cartesian);
                    setCursorCoord({
                        latitude: Number(Cesium.Math.toDegrees(carto.latitude).toFixed(5)),
                        longitude: Number(Cesium.Math.toDegrees(carto.longitude).toFixed(5)),
                    });
                }
            }, Cesium.ScreenSpaceEventType.MOUSE_MOVE);
            handler = moveHandler;
        }

        setupHudListeners();

        return () => {
            cancelled = true;
            if (rafId !== null) cancelAnimationFrame(rafId);
            if (trailingTimerId !== null) clearTimeout(trailingTimerId);
            removeCameraChanged?.();
            removeMoveEnd?.();
            removeMorphComplete?.();
            if (handler && !handler.isDestroyed()) handler.destroy();
        };
    }, [viewer, hidden]);

    if (hidden) return null;

    return (
        <div
            className={
                inline
                    ? "ml-auto shrink-0 flex items-center justify-end gap-2 px-2 sm:px-2.5 py-1 rounded-md bg-[#1E293B]/95 border border-slate-500/75 text-[10px] font-mono text-slate-200 shadow-md pointer-events-none whitespace-nowrap"
                    : "absolute bottom-3 right-3 z-20 flex flex-wrap items-center justify-end gap-2 px-2.5 py-1 rounded-md bg-[#1E293B]/95 border border-slate-500/75 text-[10px] font-mono text-slate-200 shadow-md pointer-events-none max-w-[calc(100%-1.5rem)]"
            }
        >
            {cursorCoord && (
                <span className="hidden @[680px]:inline-flex items-center gap-1 tabular-nums text-slate-200">
                    <span>{formatCoordinates(cursorCoord, 4)}</span>
                </span>
            )}

            {cameraHeightM !== null && (
                <span className="hidden @[540px]:inline-flex items-center gap-1 tabular-nums text-slate-300 @[680px]:border-l @[680px]:border-slate-700 @[680px]:pl-2 first:border-l-0 first:pl-0">
                    <span>CAM</span>
                    <strong className="text-slate-100 font-semibold">
                        {formatDistance(cameraHeightM)}
                    </strong>
                </span>
            )}

            {scaleBar && (
                <span className="inline-flex items-center gap-1.5 tabular-nums text-slate-200 @[540px]:border-l @[540px]:border-slate-700 @[540px]:pl-2 first:border-l-0 first:pl-0">
                    <span>{scaleBar.label}</span>
                    <span
                        className="inline-block h-1.5 border-x border-b border-slate-300/90"
                        style={{ width: `${scaleBar.widthPx}px` }}
                    />
                </span>
            )}

            {statusSlot && (
                <span className="inline-flex items-center border-l border-slate-700 first:border-l-0 first:pl-0 pl-2">
                    {statusSlot}
                </span>
            )}
        </div>
    );
}
