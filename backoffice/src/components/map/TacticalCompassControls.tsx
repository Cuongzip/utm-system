import React, { useEffect, useRef, useState } from "react";
import { useTranslations } from "next-intl";
import type { Viewer } from "cesium";
import { getCesium } from "./cesiumLoader";
import { TACTICAL_3D_PITCH_DEG } from "./cesiumUtils";

interface TacticalCompassControlsProps {
    viewer: Viewer | null;
    is3D: boolean;
}

export function TacticalCompassControls({ viewer, is3D }: TacticalCompassControlsProps) {
    const t = useTranslations("map");
    const needleRef = useRef<SVGSVGElement>(null);
    const [isTilted, setIsTilted] = useState(true);

    useEffect(() => {
        if (!viewer || viewer.isDestroyed()) return;

        let cancelled = false;
        let removeCameraChanged: (() => void) | undefined;
        let removeMoveEnd: (() => void) | undefined;
        let removeMorphComplete: (() => void) | undefined;

        async function bindCameraSync() {
            const Cesium = await getCesium();
            if (cancelled || !viewer || viewer.isDestroyed()) return;

            let lastHeadingDeg = Number.NaN;
            const syncOrientation = () => {
                if (viewer.isDestroyed()) return;
                const headingDeg = Cesium.Math.toDegrees(viewer.camera.heading);
                if (
                    needleRef.current &&
                    (!Number.isFinite(lastHeadingDeg) ||
                        Math.abs(headingDeg - lastHeadingDeg) >= 0.25)
                ) {
                    lastHeadingDeg = headingDeg;
                    needleRef.current.style.transform = `rotate(${-headingDeg}deg)`;
                }
                const pitchDeg = Cesium.Math.toDegrees(viewer.camera.pitch);
                const tiltedNow = pitchDeg > -78;
                setIsTilted((prev) => (prev === tiltedNow ? prev : tiltedNow));
            };

            syncOrientation();
            removeCameraChanged = viewer.camera.changed.addEventListener(syncOrientation);
            removeMoveEnd = viewer.camera.moveEnd.addEventListener(syncOrientation);
            removeMorphComplete = viewer.scene.morphComplete.addEventListener(syncOrientation);
        }

        bindCameraSync();

        return () => {
            cancelled = true;
            removeCameraChanged?.();
            removeMoveEnd?.();
            removeMorphComplete?.();
        };
    }, [viewer, is3D]);

    const handleResetNorth = async () => {
        if (!viewer || viewer.isDestroyed()) return;
        const Cesium = await getCesium();
        if (viewer.isDestroyed()) return;

        const canvas = viewer.scene.canvas;
        const centerScreen = new Cesium.Cartesian2(canvas.clientWidth / 2, canvas.clientHeight / 2);
        const ray = viewer.camera.getPickRay(centerScreen);
        const picked =
            (ray ? viewer.scene.globe.pick(ray, viewer.scene) : undefined) ??
            viewer.camera.pickEllipsoid(centerScreen, viewer.scene.globe.ellipsoid);

        if (picked && viewer.scene.mode === Cesium.SceneMode.SCENE3D) {
            const range = Cesium.Cartesian3.distance(viewer.camera.positionWC, picked);
            const sphere = new Cesium.BoundingSphere(picked, 50);
            viewer.camera.flyToBoundingSphere(sphere, {
                offset: new Cesium.HeadingPitchRange(0, viewer.camera.pitch, range),
                duration: 0.45,
                complete: () => {
                    if (!viewer.isDestroyed()) viewer.scene.requestRender();
                },
            });
        } else {
            viewer.camera.flyTo({
                destination: viewer.camera.positionWC,
                orientation: {
                    heading: 0,
                    pitch: viewer.camera.pitch,
                    roll: 0,
                },
                duration: 0.45,
                complete: () => {
                    if (!viewer.isDestroyed()) viewer.scene.requestRender();
                },
            });
        }
        viewer.scene.requestRender();
    };

    const handleToggleTilt = async () => {
        if (!viewer || viewer.isDestroyed() || !is3D) return;
        const Cesium = await getCesium();
        if (viewer.isDestroyed()) return;

        const canvas = viewer.scene.canvas;
        const centerScreen = new Cesium.Cartesian2(canvas.clientWidth / 2, canvas.clientHeight / 2);
        const ray = viewer.camera.getPickRay(centerScreen);
        const picked =
            (ray ? viewer.scene.globe.pick(ray, viewer.scene) : undefined) ??
            viewer.camera.pickEllipsoid(centerScreen, viewer.scene.globe.ellipsoid);

        if (!picked) return;

        const range = Math.max(Cesium.Cartesian3.distance(viewer.camera.positionWC, picked), 400);
        const nextPitchDeg = isTilted ? -89 : TACTICAL_3D_PITCH_DEG;
        const sphere = new Cesium.BoundingSphere(picked, 50);

        viewer.camera.flyToBoundingSphere(sphere, {
            offset: new Cesium.HeadingPitchRange(
                viewer.camera.heading,
                Cesium.Math.toRadians(nextPitchDeg),
                range
            ),
            duration: 0.5,
            complete: () => {
                if (!viewer.isDestroyed()) viewer.scene.requestRender();
            },
        });
        viewer.scene.requestRender();
    };

    if (!viewer) return null;

    return (
        <div className="flex items-center gap-1.5 pointer-events-auto">
            <button
                type="button"
                onClick={handleResetNorth}
                aria-label={t("resetNorthAria")}
                title={t("resetNorthTitle")}
                className="min-h-11 min-w-11 lg:min-h-0 lg:min-w-0 lg:h-8 lg:w-8 inline-flex items-center justify-center chamfer-border-xs [--chamfer-border:rgba(100,116,139,0.75)] [--chamfer-bg:rgba(30,41,59,0.95)] hover:[--chamfer-bg:#334155] text-slate-200 hover:text-white focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-slate-300 transition-colors shadow-sm"
            >
                <svg
                    ref={needleRef}
                    viewBox="0 0 20 20"
                    className="h-4 w-4 transition-transform duration-75"
                    aria-hidden="true"
                >
                    <circle
                        cx="10"
                        cy="10"
                        r="8.2"
                        fill="none"
                        stroke="currentColor"
                        strokeOpacity="0.28"
                        strokeWidth="1.2"
                    />
                    <polygon points="10,2.5 12.6,10 10,8.8 7.4,10" fill="#ef4444" />
                    <polygon points="10,17.5 12.6,10 10,11.2 7.4,10" fill="#94a3b8" />
                    <circle cx="10" cy="10" r="1.2" fill="#ffffff" />
                </svg>
            </button>

            {is3D && (
                <button
                    type="button"
                    onClick={handleToggleTilt}
                    aria-pressed={isTilted}
                    aria-label={t("toggleTiltAria")}
                    title={isTilted ? t("topDownTitle") : t("tilt3dTitle")}
                    className={`hidden sm:inline-flex min-h-11 min-w-11 lg:min-h-0 lg:min-w-0 lg:h-8 px-2.5 items-center justify-center chamfer-border-xs text-[11px] leading-none font-mono font-semibold transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-slate-300 shadow-sm ${
                        isTilted
                            ? "[--chamfer-bg:var(--color-accent)] [--chamfer-border:rgba(148,163,184,0.85)] text-white"
                            : "[--chamfer-bg:rgba(30,41,59,0.95)] hover:[--chamfer-bg:#334155] [--chamfer-border:rgba(100,116,139,0.75)] text-slate-200 hover:text-white"
                    }`}
                >
                    {isTilted ? "48°" : "90°"}
                </button>
            )}
        </div>
    );
}
