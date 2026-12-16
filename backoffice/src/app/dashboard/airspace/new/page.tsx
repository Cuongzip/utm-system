"use client";

import { useState } from "react";
import { useRouter } from "next/navigation";
import { useTranslations } from "next-intl";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { toast } from "sonner";
import { ArrowLeft, ShieldAlert } from "lucide-react";
import { useHubsAll, useAirspaceAll, usePermissions, QUERY_KEYS } from "@/hooks";
import { createZone } from "@/generated/registry/api/airspace-geofencing-management/airspace-geofencing-management";
import { AirspaceEditor } from "@/components/airspace";
import { EmptyState, PageEditorSkeleton } from "@/components/ui";
import type { CreateAirspaceZonePayload } from "@/types";

export default function NewAirspacePage() {
    const router = useRouter();
    const t = useTranslations("airspace");
    const queryClient = useQueryClient();
    const [draftKey, setDraftKey] = useState(0);
    const { canCreateAirspaceZone, isLoading: permissionsLoading } = usePermissions();

    const { data: hubs = [], isLoading: hubsLoading } = useHubsAll();
    const { data: zones = [], isLoading: zonesLoading } = useAirspaceAll();

    const createMutation = useMutation({
        mutationFn: (payload: CreateAirspaceZonePayload) => createZone(payload),
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.airspace });
            toast.success(t("createdToast"));
            setDraftKey((k) => k + 1);
            router.push("/dashboard/airspace");
        },
        meta: { defaultErrorMessage: t("createFailed") },
    });

    const handleCancel = () => {
        setDraftKey((k) => k + 1);
        router.push("/dashboard/airspace");
    };

    if (permissionsLoading) {
        return <PageEditorSkeleton />;
    }

    if (!canCreateAirspaceZone) {
        return (
            <div className="flex items-center justify-center min-h-[60vh] p-8">
                <EmptyState
                    icon={ShieldAlert}
                    title={t("createRestrictedTitle")}
                    description={t("createRestrictedDesc")}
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
            key={draftKey}
            mode="create"
            hubs={hubs}
            existingZones={zones}
            onSave={async (p) => {
                await createMutation.mutateAsync(p as CreateAirspaceZonePayload);
            }}
            onCancel={handleCancel}
            loading={hubsLoading || zonesLoading || createMutation.isPending}
        />
    );
}
