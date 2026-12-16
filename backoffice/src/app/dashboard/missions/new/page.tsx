"use client";

import { useState } from "react";
import { useRouter } from "next/navigation";
import { useTranslations } from "next-intl";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { toast } from "sonner";
import { useHubsAll, useDronesAll, useCurrentUser, QUERY_KEYS } from "@/hooks";
import { executeMission } from "@/generated/flight-ops/api/mission-executions/mission-executions";
import { createMission } from "@/generated/flight-ops/api/missions/missions";
import { createMissionWaypoints, MissionEditor, type MissionSaveData } from "@/components/missions";
import { showApiError } from "@/utils";
import type { CreateMissionPayload } from "@/types";

export default function NewMissionPage() {
    const router = useRouter();
    const t = useTranslations("missions");
    const queryClient = useQueryClient();
    const [draftKey, setDraftKey] = useState(0);

    const { data: currentUser } = useCurrentUser();
    const { data: hubs = [], isLoading: hubsLoading } = useHubsAll();
    const { data: drones = [], isLoading: dronesLoading } = useDronesAll();

    const createMutation = useMutation({
        mutationFn: async ({ payload, waypoints, defaultAltitude, droneId }: MissionSaveData) => {
            const created = await createMission(payload as CreateMissionPayload);
            const savedMissionId = created.id;

            if (savedMissionId && waypoints.length > 0) {
                await createMissionWaypoints(savedMissionId, waypoints, defaultAltitude);
            }

            if (savedMissionId && droneId) {
                const pilotId = currentUser?.username?.trim() || currentUser?.email?.trim();
                if (!pilotId) {
                    toast.warning(t("toasts.savedDraftNoPilot"));
                } else {
                    try {
                        await executeMission(savedMissionId, {
                            droneId,
                            pilotId,
                        });
                    } catch (err) {
                        showApiError(err, t("toasts.createdExecFailed"));
                    }
                }
            }

            return created;
        },
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.missions });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flights });
            toast.success(t("toasts.created"));
            setDraftKey((k) => k + 1);
            router.push("/dashboard/missions");
        },
        meta: { defaultErrorMessage: t("toasts.createFailed") },
    });

    const handleCancel = () => {
        setDraftKey((k) => k + 1);
        router.push("/dashboard/missions");
    };

    return (
        <MissionEditor
            key={draftKey}
            mode="create"
            hubs={hubs}
            drones={drones}
            onSave={async (data) => {
                await createMutation.mutateAsync(data);
            }}
            onCancel={handleCancel}
            loading={hubsLoading || dronesLoading || createMutation.isPending}
        />
    );
}
