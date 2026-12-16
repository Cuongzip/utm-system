"use client";

import { useParams, useRouter } from "next/navigation";
import { useTranslations } from "next-intl";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { toast } from "sonner";
import { AlertCircle, ArrowLeft } from "lucide-react";
import { useHubsAll, useAirspaceAll, useAirspaceDetail, usePermissions, QUERY_KEYS } from "@/hooks";
import {
    deleteZone,
    updateZone,
} from "@/generated/registry/api/airspace-geofencing-management/airspace-geofencing-management";
import { AirspaceEditor } from "@/components/airspace";
import { EmptyState, PageEditorSkeleton } from "@/components/ui";
import type { UpdateAirspaceZonePayload } from "@/types";

export function EditAirspaceClient() {
    const router = useRouter();
    const params = useParams();
    const t = useTranslations("airspace");
    const queryClient = useQueryClient();
    const zoneId = Array.isArray(params?.id) ? params.id[0] : (params?.id as string);
    const {
        canCreateAirspaceZone,
        canDeleteAirspaceZone,
        isLoading: permissionsLoading,
    } = usePermissions();

    const { data: hubs = [], isLoading: hubsLoading } = useHubsAll();
    const { data: zones = [] } = useAirspaceAll();

    const { data: zone, isLoading: zoneLoading, error: zoneError } = useAirspaceDetail(zoneId);

    const updateMutation = useMutation({
        mutationFn: (payload: UpdateAirspaceZonePayload) => updateZone(zoneId, payload),
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.airspace });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.airspaceDetail(zoneId) });
            toast.success(t("updatedToast"));
        },
        meta: { defaultErrorMessage: t("updateFailed") },
    });

    const deleteMutation = useMutation({
        mutationFn: () => deleteZone(zoneId),
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.airspace });
            toast.success(t("deactivatedToast"));
            router.push("/dashboard/airspace");
        },
        meta: { defaultErrorMessage: t("deleteFailed") },
    });

    if (zoneLoading || hubsLoading || permissionsLoading) {
        return <PageEditorSkeleton />;
    }

    if (zoneError || !zone) {
        return (
            <div className="flex items-center justify-center min-h-[60vh] p-8">
                <EmptyState
                    icon={AlertCircle}
                    title={t("notFoundTitle")}
                    description={zoneError instanceof Error ? zoneError.message : t("notFoundDesc")}
                    action={{
                        label: t("backToAirspace"),
                        onClick: () => router.push("/dashboard/airspace"),
                        icon: ArrowLeft,
                        variant: "chamfer",
                    }}
                />
            </div>
        );
    }

    return (
        <AirspaceEditor
            mode="edit"
            initialData={zone}
            hubs={hubs}
            existingZones={zones}
            onSave={
                canCreateAirspaceZone
                    ? async (p) => {
                          await updateMutation.mutateAsync(p as UpdateAirspaceZonePayload);
                      }
                    : undefined
            }
            onDelete={
                canDeleteAirspaceZone
                    ? async () => {
                          await deleteMutation.mutateAsync();
                      }
                    : undefined
            }
            loading={updateMutation.isPending || deleteMutation.isPending}
        />
    );
}
