"use client";

import { memo, useEffect, useRef } from "react";
import { useCesium } from "../CesiumContext";
import { getCesium } from "../cesiumLoader";
import { useSceneMorphRevision } from "../useSceneMorphRevision";
import { getAircraftIconUri } from "../mapIcons";
import { createTacticalLabel } from "../mapLabels";
import { computeScreenHeadingRotation } from "../cesiumUtils";
import { addAltitudeDropLine } from "../cesiumOutlineUtils";
import type { AdsbAircraft } from "@/types";

interface AdsbLayerProps {
    aircraft: AdsbAircraft[];
}

const EMPTY_AIRCRAFT: AdsbAircraft[] = [];

function buildAdsbSignature(aircraft: readonly AdsbAircraft[], sceneRevision: number): string {
    let sig = `${sceneRevision}|${aircraft.length}`;
    for (const target of aircraft) {
        sig += `;${target.hex ?? ""}|${target.callsign ?? ""}|${target.aircraftType ?? ""}|${target.latitude ?? ""}|${target.longitude ?? ""}|${target.altitudeM ?? ""}|${target.altitudeFt ?? ""}|${target.headingDeg ?? ""}|${target.onGround ? 1 : 0}`;
    }
    return sig;
}

export const AdsbLayer = memo(function AdsbLayer({ aircraft = EMPTY_AIRCRAFT }: AdsbLayerProps) {
    const { viewer, isLoaded } = useCesium();
    const entityIdsRef = useRef<string[]>([]);
    const lastSignatureRef = useRef<string>("");
    const sceneRevision = useSceneMorphRevision(viewer, isLoaded);

    useEffect(() => {
        return () => {
            lastSignatureRef.current = "";
            if (viewer && !viewer.isDestroyed() && entityIdsRef.current.length > 0) {
                viewer.entities.suspendEvents();
                try {
                    for (const id of entityIdsRef.current) {
                        const entity = viewer.entities.getById(id);
                        if (entity) viewer.entities.remove(entity);
                    }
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

        const signature = buildAdsbSignature(aircraft, sceneRevision);
        if (signature === lastSignatureRef.current) return;

        let cancelled = false;

        async function renderAdsb() {
            const Cesium = await getCesium();
            if (!viewer || viewer.isDestroyed() || cancelled) return;

            viewer.entities.suspendEvents();
            try {
                for (const id of entityIdsRef.current) {
                    const entity = viewer.entities.getById(id);
                    if (entity) viewer.entities.remove(entity);
                }
                entityIdsRef.current = [];

                const nextIds: string[] = [];
                const iconAirborne = getAircraftIconUri("#f59e0b");
                const iconGround = getAircraftIconUri("#94a3b8");

                for (const target of aircraft) {
                    if (
                        typeof target.latitude !== "number" ||
                        typeof target.longitude !== "number" ||
                        Number.isNaN(target.latitude) ||
                        Number.isNaN(target.longitude)
                    ) {
                        continue;
                    }

                    const id = `adsb-${target.hex || target.callsign || nextIds.length}`;
                    const altM = target.onGround
                        ? 5
                        : typeof target.altitudeM === "number" && target.altitudeM >= 0
                          ? Math.min(Math.max(target.altitudeM, 15), 15000)
                          : 300;
                    const heading = target.headingDeg ?? 0;
                    const callsign = target.callsign || target.hex || "AIRCRAFT";
                    const altLabel =
                        target.altitudeFt !== undefined
                            ? `${Math.round(target.altitudeFt).toLocaleString()}ft`
                            : `${Math.round(altM)}m`;

                    const pos = Cesium.Cartesian3.fromDegrees(
                        target.longitude,
                        target.latitude,
                        altM
                    );

                    viewer.entities.add({
                        id,
                        name: `${callsign} (${target.aircraftType || "ADS-B"})`,
                        position: pos,
                        billboard: {
                            image: target.onGround ? iconGround : iconAirborne,
                            width: 30,
                            height: 30,
                            rotation: new Cesium.CallbackProperty(
                                () => computeScreenHeadingRotation(Cesium, viewer, pos, heading),
                                false
                            ),
                            eyeOffset: new Cesium.Cartesian3(0, 0, -25),
                            disableDepthTestDistance: Number.POSITIVE_INFINITY,
                        },
                        label: createTacticalLabel(Cesium, {
                            text: `${callsign} • ${altLabel}`,
                            isSelected: false,
                            variant: "aircraft",
                            accentColor: "#f59e0b",
                            pixelOffset: new Cesium.Cartesian2(0, -20),
                            eyeOffset: new Cesium.Cartesian3(0, 0, -25),
                            maxDistance: 400000,
                        }),
                    });
                    nextIds.push(id);

                    if (!target.onGround) {
                        const dropId = addAltitudeDropLine(Cesium, viewer, {
                            id: `${id}-drop`,
                            lng: target.longitude,
                            lat: target.latitude,
                            altitudeM: altM,
                            colorCss: "#f59e0b",
                            alpha: 0.35,
                        });
                        if (dropId) nextIds.push(dropId);
                    }
                }

                entityIdsRef.current = nextIds;
                lastSignatureRef.current = signature;
            } finally {
                if (!viewer.isDestroyed()) {
                    viewer.entities.resumeEvents();
                }
            }
            viewer.scene.requestRender();
        }

        renderAdsb();

        return () => {
            cancelled = true;
        };
    }, [viewer, isLoaded, aircraft, sceneRevision]);

    return null;
});
