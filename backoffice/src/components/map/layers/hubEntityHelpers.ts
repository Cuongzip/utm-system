import type * as CesiumType from "cesium";
import type { Entity, Viewer } from "cesium";
import type { HubDraftPreview, HubStatus } from "@/types";
import { getHubIconUri } from "../mapIcons";
import { createTacticalLabel } from "../mapLabels";
import { buildClosedRingCartesian } from "../cesiumOutlineUtils";
import {
    buildVertiportDraftGeometry,
    getHubStatusPalette,
    type HubLabelHorizontalAnchor,
    type HubLabelVerticalAnchor,
    type VertiportHubGeometry,
} from "./vertiportGeometryBuilder";

export const HUB_DRAFT_ENTITY_ID = "__hub_draft_preview__";

export interface RenderedHubMeta {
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

function toHorizontalOrigin(Cesium: typeof CesiumType, anchor: HubLabelHorizontalAnchor) {
    if (anchor === "left") return Cesium.HorizontalOrigin.LEFT;
    if (anchor === "right") return Cesium.HorizontalOrigin.RIGHT;
    return Cesium.HorizontalOrigin.CENTER;
}

function toVerticalOrigin(Cesium: typeof CesiumType, anchor: HubLabelVerticalAnchor) {
    if (anchor === "bottom") return Cesium.VerticalOrigin.BOTTOM;
    if (anchor === "center") return Cesium.VerticalOrigin.CENTER;
    return Cesium.VerticalOrigin.TOP;
}

export function addVertiportHubEntity(
    Cesium: typeof CesiumType,
    viewer: Viewer,
    g: VertiportHubGeometry,
    is3D: boolean
): RenderedHubMeta {
    const horizontalOrigin = toHorizontalOrigin(Cesium, g.horizontalAnchor);
    const verticalOrigin = toVerticalOrigin(Cesium, g.verticalAnchor);
    const ringPositions = buildClosedRingCartesian(Cesium, g.ringDegrees, is3D ? g.ceilingM : 2);
    const entity = viewer.entities.add({
        id: g.hub.id,
        name: g.hub.name,
        position: Cesium.Cartesian3.fromDegrees(g.lng, g.lat, is3D ? Math.max(g.ceilingM, 20) : 10),
        billboard: {
            image: getHubIconUri(g.palette.icon, g.isSelected, "default"),
            width: g.isSelected ? 42 : 34,
            height: g.isSelected ? 42 : 34,
            eyeOffset: new Cesium.Cartesian3(0, 0, -10),
        },
        label: g.showHubLabel
            ? createTacticalLabel(Cesium, {
                  text: g.labelText,
                  isSelected: g.isSelected,
                  variant: "hub",
                  fontSize: g.isSelected ? 11 : g.hasNeighbors ? 10 : 11,
                  horizontalOrigin,
                  verticalOrigin,
                  pixelOffset: new Cesium.Cartesian2(g.offsetX, g.offsetY),
                  maxDistance: g.isSelected ? 250000 : g.hasNeighbors ? 110000 : 220000,
              })
            : undefined,
        ellipse: {
            semiMinorAxis: g.radiusM,
            semiMajorAxis: g.radiusM,
            height: is3D ? g.floorM : 0,
            extrudedHeight: is3D ? g.ceilingM : undefined,
            material: Cesium.Color.fromAlpha(
                Cesium.Color.fromCssColorString(g.palette.fill),
                g.palette.fillAlpha
            ),
            outline: is3D,
            outlineColor: Cesium.Color.fromAlpha(
                Cesium.Color.fromCssColorString(g.palette.outline),
                0.45
            ),
            outlineWidth: 1,
        },
        polyline:
            ringPositions.length >= 2
                ? {
                      positions: ringPositions,
                      width: g.isSelected ? 2.8 : 1.8,
                      material: Cesium.Color.fromCssColorString(g.palette.outline).withAlpha(
                          g.palette.outlineAlpha
                      ),
                      clampToGround: false,
                  }
                : undefined,
    });

    return {
        entity,
        status: g.hub.status,
        coordKey: g.coordKey,
        stackIndex: g.stackIndex,
        labelText: g.labelText,
        hasNeighbors: g.hasNeighbors,
        horizontalOrigin,
        verticalOrigin,
        offsetX: g.offsetX,
        offsetY: g.offsetY,
        lat: g.lat,
        lng: g.lng,
        airspaceRadius: g.hub.airspaceRadius ?? 1000,
    };
}

export function applyHubSelectionVisuals(
    Cesium: typeof CesiumType,
    meta: RenderedHubMeta,
    isSelected: boolean,
    isDirectToggle: boolean,
    showHubLabel: boolean
): void {
    const palette = getHubStatusPalette(meta.status, isSelected);
    const entity = meta.entity;

    if (isDirectToggle) {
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
                Cesium.Color.fromAlpha(Cesium.Color.fromCssColorString(palette.outline), 0.45)
            );
        }
        if (entity.polyline) {
            entity.polyline.width = new Cesium.ConstantProperty(isSelected ? 2.8 : 1.8);
            entity.polyline.material = new Cesium.ColorMaterialProperty(
                Cesium.Color.fromCssColorString(palette.outline).withAlpha(palette.outlineAlpha)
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
                  maxDistance: isSelected ? 250000 : meta.hasNeighbors ? 110000 : 220000,
              })
          )
        : undefined;
}

export function renderVertiportDraftEntity(
    Cesium: typeof CesiumType,
    viewer: Viewer,
    draftPreview: HubDraftPreview | null | undefined
): void {
    const existing = viewer.entities.getById(HUB_DRAFT_ENTITY_ID);
    if (existing) viewer.entities.remove(existing);

    const draft = buildVertiportDraftGeometry(draftPreview);
    if (!draft) return;

    const is3D = viewer.scene.mode === Cesium.SceneMode.SCENE3D;
    const draftRingPositions = buildClosedRingCartesian(
        Cesium,
        draft.ringDegrees,
        is3D ? draft.ceilingM : 2
    );
    viewer.entities.add({
        id: HUB_DRAFT_ENTITY_ID,
        name: draft.name,
        position: Cesium.Cartesian3.fromDegrees(
            draft.lng,
            draft.lat,
            is3D ? Math.max(draft.ceilingM, 20) : 10
        ),
        billboard: {
            image: getHubIconUri("#ffffff", false, "draft"),
            width: 42,
            height: 42,
            eyeOffset: new Cesium.Cartesian3(0, 0, -15),
        },
        label: createTacticalLabel(Cesium, {
            text: draft.labelText,
            isSelected: true,
            variant: "hub",
            accentColor: "#ffffff",
            verticalOrigin: Cesium.VerticalOrigin.TOP,
            pixelOffset: new Cesium.Cartesian2(0, 26),
        }),
        ellipse: {
            semiMinorAxis: draft.radiusM,
            semiMajorAxis: draft.radiusM,
            height: is3D ? draft.floorM : 0,
            extrudedHeight: is3D ? draft.ceilingM : undefined,
            material: Cesium.Color.fromAlpha(Cesium.Color.fromCssColorString("#ffffff"), 0.2),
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
