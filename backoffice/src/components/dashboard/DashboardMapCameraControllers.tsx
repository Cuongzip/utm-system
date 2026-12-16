import { useEffect, useRef } from "react";
import { useCesium, getCesium, fitCameraToBounds, TACTICAL_3D_PITCH_DEG } from "@/components/map";
import type { Flight, ForesightPrediction, Hub } from "@/types";
import { isValidGeoPoint } from "@/utils";

export type CameraFocusRequest =
    | { kind: "cpa"; seq: number; lat: number; lng: number; altitudeM: number }
    | { kind: "bounds"; seq: number; points: { lat: number; lng: number }[] };

export function isRegionalPoint(lat: number, lng: number): boolean {
    return isValidGeoPoint(lat, lng) && lat >= 8 && lat <= 24 && lng >= 100 && lng <= 112;
}

export function collectForesightDroneBounds(
    prediction: ForesightPrediction | null | undefined
): { lat: number; lng: number }[] {
    if (!prediction) return [];
    const droneIds = new Set<string>();
    for (const obj of prediction.objects ?? []) {
        if (obj.id && obj.kind !== "manned") droneIds.add(obj.id);
    }
    const pts: { lat: number; lng: number }[] = [];
    for (const frame of prediction.frames ?? []) {
        for (const pt of frame.objects ?? []) {
            if (
                pt.id &&
                droneIds.has(pt.id) &&
                typeof pt.lat === "number" &&
                typeof pt.lon === "number" &&
                isRegionalPoint(pt.lat, pt.lon)
            ) {
                pts.push({ lat: pt.lat, lng: pt.lon });
            }
        }
    }
    for (const c of prediction.predictedConflicts ?? []) {
        if (
            typeof c.location?.lat === "number" &&
            typeof c.location?.lon === "number" &&
            isRegionalPoint(c.location.lat, c.location.lon)
        ) {
            pts.push({ lat: c.location.lat, lng: c.location.lon });
        }
    }
    return pts;
}

export function PerspectiveResetHandler({
    hubs,
    activeFlights,
    trigger,
}: {
    hubs: Hub[];
    activeFlights: Flight[];
    trigger: number;
}) {
    const { viewer, isLoaded } = useCesium();
    const hasInitialFitRef = useRef(false);
    const lastTriggerRef = useRef(0);

    useEffect(() => {
        if (!viewer || !isLoaded) return;
        const isExplicitReset = trigger !== lastTriggerRef.current;
        if (!isExplicitReset && hasInitialFitRef.current) return;
        lastTriggerRef.current = trigger;

        const flightPoints = activeFlights.flatMap((f) => {
            const route = f.plannedRoute;
            if (
                route &&
                typeof route === "object" &&
                "coordinates" in route &&
                Array.isArray((route as { coordinates?: unknown }).coordinates)
            ) {
                return ((route as { coordinates: number[][] }).coordinates ?? [])
                    .filter((pt) => Array.isArray(pt) && pt.length >= 2)
                    .map((pt) => ({ lng: Number(pt[0]), lat: Number(pt[1]) }))
                    .filter((pt) => isRegionalPoint(pt.lat, pt.lng));
            }
            return [];
        });

        const hubPoints = hubs.flatMap((h) =>
            h.location &&
            h.location.latitude !== undefined &&
            h.location.longitude !== undefined &&
            isRegionalPoint(h.location.latitude, h.location.longitude)
                ? [{ lat: h.location.latitude, lng: h.location.longitude }]
                : []
        );

        const points = flightPoints.length > 0 ? [...flightPoints, ...hubPoints] : hubPoints;
        if (points.length > 0 || isExplicitReset) {
            hasInitialFitRef.current = true;
            fitCameraToBounds(viewer, points.length ? points : [{ lat: 10.7769, lng: 106.7009 }], {
                animate: isExplicitReset,
                duration: 1.0,
                minHeight: 2500,
                maxHeight: 80000,
            });
        }
    }, [viewer, isLoaded, trigger, hubs, activeFlights]);

    return null;
}

export function ForesightCameraFocusHandler({ request }: { request: CameraFocusRequest | null }) {
    const { viewer, isLoaded } = useCesium();
    const lastSeqRef = useRef<number>(0);

    useEffect(() => {
        if (!viewer || !isLoaded || viewer.isDestroyed() || !request) return;
        if (request.seq === lastSeqRef.current) return;
        lastSeqRef.current = request.seq;

        if (request.kind === "bounds") {
            if (request.points.length > 0) {
                fitCameraToBounds(viewer, request.points, {
                    animate: true,
                    duration: 1.0,
                    minHeight: 2200,
                    maxHeight: 16000,
                });
            }
            return;
        }

        let cancelled = false;
        async function flyToCpaTarget(lat: number, lng: number, altitudeM: number) {
            const Cesium = await getCesium();
            if (cancelled || !viewer || viewer.isDestroyed()) return;

            const target = Cesium.Cartesian3.fromDegrees(lng, lat, altitudeM);
            const sphere = new Cesium.BoundingSphere(target, 80);
            const is3D = viewer.scene.mode === Cesium.SceneMode.SCENE3D;
            const currentPitchDeg = Cesium.Math.toDegrees(viewer.camera.pitch);
            const pitchRad = is3D
                ? Cesium.Math.toRadians(
                      currentPitchDeg > -78 ? currentPitchDeg : TACTICAL_3D_PITCH_DEG
                  )
                : Cesium.Math.toRadians(-89);

            viewer.camera.flyToBoundingSphere(sphere, {
                offset: new Cesium.HeadingPitchRange(viewer.camera.heading, pitchRad, 1500),
                duration: 0.85,
                complete: () => {
                    if (!viewer.isDestroyed()) viewer.scene.requestRender();
                },
            });
            viewer.scene.requestRender();
        }

        void flyToCpaTarget(request.lat, request.lng, request.altitudeM);
        return () => {
            cancelled = true;
        };
    }, [viewer, isLoaded, request]);

    return null;
}

export function findNearestForesightFrameIndex(
    frames: ReadonlyArray<{ tOffsetSec?: number }>,
    targetOffsetSec: number
): number {
    let bestIdx = 0;
    let bestDiff = Number.POSITIVE_INFINITY;
    frames.forEach((fr, idx) => {
        const diff = Math.abs((fr.tOffsetSec ?? 0) - targetOffsetSec);
        if (diff < bestDiff) {
            bestDiff = diff;
            bestIdx = idx;
        }
    });
    return bestIdx;
}

export const DASHBOARD_OPERATIONAL_QUERY_KEYS = [
    ["bff", "dashboard", "snapshot"],
    ["bff", "alerts", "live-feed"],
    ["flights"],
    ["drones"],
    ["conflicts"],
    ["alerts", "active"],
    ["emergency"],
    ["simulation"],
    ["telemetry", "flight"],
    ["intelligence", "foresight"],
] as const;
