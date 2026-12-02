"use client";

import { useState } from "react";
import { useRouter } from "next/navigation";
import { useTranslations } from "next-intl";
import { ArrowLeft, Save, Trash2, Loader2 } from "lucide-react";
import { SplitMapLayout, ChamferButton, StatusBadge, ConfirmDialog } from "@/components/ui";
import { validateSchema, clearFieldError as clearFields, parseApiError } from "@/utils";
import { createZoneBody, updateZoneBody } from "@/generated/airspace";
import type {
    AirspaceZone,
    CreateAirspaceZonePayload,
    UpdateAirspaceZonePayload,
    AirspaceZoneFormPayload,
    Hub,
} from "@/types";
import { getInitialAirspaceFormPayload, DEFAULT_AIRSPACE_ZONE_STATUS } from "@/types";
import { useAirspaceGeometry } from "./useAirspaceGeometry";
import { AirspaceMapEditor } from "./AirspaceMapEditor";
import { AirspaceFormSidebar } from "./AirspaceFormSidebar";

interface AirspaceEditorProps {
    mode: "create" | "edit";
    initialData?: AirspaceZone | null;
    hubs: Hub[];
    existingZones: AirspaceZone[];
    onSave: (payload: CreateAirspaceZonePayload | UpdateAirspaceZonePayload) => Promise<void>;
    onCancel?: () => void;
    onDelete?: () => Promise<void>;
    loading: boolean;
}

export function AirspaceEditor({
    mode,
    initialData,
    hubs = [],
    existingZones = [],
    onSave,
    onCancel,
    onDelete,
    loading = false,
}: AirspaceEditorProps) {
    const router = useRouter();
    const t = useTranslations("airspace");
    const tCommon = useTranslations("common");

    const [submitting, setSubmitting] = useState(false);
    const [isDeleting, setIsDeleting] = useState(false);
    const [showDeleteConfirm, setShowDeleteConfirm] = useState(false);

    const [prevInitialData, setPrevInitialData] = useState(initialData);
    const [formData, setFormData] = useState<AirspaceZoneFormPayload>(() =>
        getInitialAirspaceFormPayload(initialData)
    );

    if (initialData !== prevInitialData) {
        setPrevInitialData(initialData);
        setFormData(getInitialAirspaceFormPayload(initialData));
    }

    const [activeSidebarTab, setActiveSidebarTab] = useState<"details" | "geometry">("details");
    const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
    const clearFieldError = (...fields: string[]) => clearFields(setFieldErrors, ...fields);

    const {
        geometryMode,
        setGeometryMode,
        center,
        setCenter,
        radiusMeters,
        setRadiusMeters,
        polygonPoints,
        addPolygonPoint,
        updatePolygonPoint,
        removePolygonPoint,
        undoPolygonPoint,
        clearPolygonPoints,
        computedGeoJson,
    } = useAirspaceGeometry(initialData?.geometry);

    const handleFormChange = <K extends keyof AirspaceZoneFormPayload>(
        field: K,
        value: AirspaceZoneFormPayload[K]
    ) => {
        setFormData((prev) => ({ ...prev, [field]: value }));
    };

    const handleSave = async () => {
        setFieldErrors({});

        const toIsoOrUndefined = (val?: string) => {
            if (!val?.trim()) return undefined;
            const d = new Date(val);
            return Number.isNaN(d.getTime()) ? val.trim() : d.toISOString();
        };

        const payload = {
            ...(mode === "create" && formData.code?.trim()
                ? { code: formData.code.trim().toUpperCase() }
                : {}),
            name: (formData.name ?? "").trim(),
            zoneType: formData.zoneType,
            status: formData.status,
            altitudeFloor: Number(formData.altitudeFloor ?? 0),
            altitudeCeiling: Number(formData.altitudeCeiling),
            effectiveStart: toIsoOrUndefined(formData.effectiveStart),
            effectiveEnd: toIsoOrUndefined(formData.effectiveEnd),
            hubId: formData.hubId || undefined,
            description: formData.description?.trim() || undefined,
            geometry: computedGeoJson ?? undefined,
        };

        const schema = mode === "create" ? createZoneBody : updateZoneBody;
        const validation = validateSchema<CreateAirspaceZonePayload | UpdateAirspaceZonePayload>(
            schema,
            payload
        );

        if (!validation.success) {
            setFieldErrors(validation.errors);
            if (validation.errors.geometry || validation.errors["geometry.coordinates"]) {
                setActiveSidebarTab("geometry");
            } else {
                setActiveSidebarTab("details");
            }
            return;
        }

        setSubmitting(true);
        try {
            await onSave(validation.data as CreateAirspaceZonePayload | UpdateAirspaceZonePayload);
        } catch (err: unknown) {
            const parsed = parseApiError(err, t("saveFailed"));
            if (Object.keys(parsed.fieldErrors).length > 0) {
                setFieldErrors((prev) => ({ ...prev, ...parsed.fieldErrors }));
                if (parsed.fieldErrors.geometry || parsed.fieldErrors["geometry.coordinates"]) {
                    setActiveSidebarTab("geometry");
                } else {
                    setActiveSidebarTab("details");
                }
            }
        } finally {
            setSubmitting(false);
        }
    };

    const handleDelete = async () => {
        if (!onDelete) return;
        setIsDeleting(true);
        try {
            await onDelete();
            setShowDeleteConfirm(false);
        } finally {
            setIsDeleting(false);
        }
    };

    const pageTitle =
        mode === "create"
            ? t("editor.newTitle")
            : t("editor.editTitle", { name: initialData?.name || t("editor.fallbackZone") });

    return (
        <>
            <SplitMapLayout
                title={pageTitle}
                badges={
                    mode === "edit" ? (
                        <StatusBadge status={formData.status ?? DEFAULT_AIRSPACE_ZONE_STATUS} />
                    ) : null
                }
                headerActions={
                    <div className="flex items-center gap-3">
                        <ChamferButton
                            variant="outline"
                            size="sm"
                            clip="xs"
                            onClick={() =>
                                onCancel ? onCancel() : router.push("/dashboard/airspace")
                            }
                            disabled={submitting || isDeleting}
                        >
                            <ArrowLeft className="w-3.5 h-3.5 text-[var(--color-text-secondary)]" />
                            <span>{tCommon("cancel")}</span>
                        </ChamferButton>

                        {mode === "edit" && onDelete && (
                            <ChamferButton
                                variant="outline"
                                size="sm"
                                clip="xs"
                                onClick={() => setShowDeleteConfirm(true)}
                                disabled={submitting || isDeleting}
                            >
                                <Trash2 className="w-3.5 h-3.5 text-slate-500" />
                                <span>{tCommon("delete")}</span>
                            </ChamferButton>
                        )}

                        <ChamferButton
                            variant="dark"
                            size="sm"
                            clip="sm"
                            onClick={handleSave}
                            disabled={submitting || isDeleting || loading}
                        >
                            {submitting ? (
                                <Loader2 className="w-4 h-4 animate-spin text-white" />
                            ) : (
                                <Save className="w-4 h-4 text-white" />
                            )}
                            <span>
                                {mode === "create" ? t("editor.saveCreate") : t("editor.saveEdit")}
                            </span>
                        </ChamferButton>
                    </div>
                }
                mapContent={
                    <AirspaceMapEditor
                        geometryMode={geometryMode}
                        onGeometryModeChange={setGeometryMode}
                        center={center}
                        onCenterChange={(lat, lng) => {
                            setCenter(lat, lng);
                            clearFieldError("geometry", "geometry.coordinates");
                        }}
                        radiusMeters={radiusMeters}
                        polygonPoints={polygonPoints}
                        onAddPolygonPoint={(lat, lng) => {
                            addPolygonPoint(lat, lng);
                            clearFieldError("geometry", "geometry.coordinates");
                        }}
                        onUpdatePolygonPoint={(index, lat, lng) => {
                            updatePolygonPoint(index, lat, lng);
                            clearFieldError("geometry", "geometry.coordinates");
                        }}
                        onUndoPolygonPoint={undoPolygonPoint}
                        onClearPolygonPoints={clearPolygonPoints}
                        zoneType={formData.zoneType}
                        altitudeFloor={formData.altitudeFloor ?? 0}
                        altitudeCeiling={formData.altitudeCeiling}
                        existingZones={existingZones}
                        currentZoneId={initialData?.id}
                        className="h-full"
                    />
                }
                sidebarContent={
                    <AirspaceFormSidebar
                        formData={formData}
                        onFormChange={handleFormChange}
                        isEdit={mode === "edit"}
                        hubs={hubs}
                        geometryMode={geometryMode}
                        onGeometryModeChange={setGeometryMode}
                        center={center}
                        onCenterChange={(lat, lng) => {
                            setCenter(lat, lng);
                            clearFieldError("geometry", "geometry.coordinates");
                        }}
                        radiusMeters={radiusMeters}
                        onRadiusChange={(r) => {
                            setRadiusMeters(r);
                            clearFieldError("geometry", "geometry.coordinates");
                        }}
                        polygonPoints={polygonPoints}
                        onRemovePolygonPoint={removePolygonPoint}
                        onClearPolygonPoints={clearPolygonPoints}
                        activeTab={activeSidebarTab}
                        onTabChange={setActiveSidebarTab}
                        fieldErrors={fieldErrors}
                        onClearFieldError={clearFieldError}
                    />
                }
            />

            <ConfirmDialog
                isOpen={showDeleteConfirm}
                title={t("editor.deleteTitle")}
                description={t("editor.deleteDesc", {
                    name: formData.name || t("editor.fallbackZone"),
                })}
                confirmText={t("editor.deleteConfirm")}
                loading={isDeleting}
                onConfirm={handleDelete}
                onClose={() => setShowDeleteConfirm(false)}
            />
        </>
    );
}
