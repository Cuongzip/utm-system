"use client";

import dynamic from "next/dynamic";
import { useParams, useRouter, useSearchParams } from "next/navigation";
import { useTranslations } from "next-intl";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { toast } from "sonner";
import { AlertCircle, ArrowLeft } from "lucide-react";
import { useHubsAll, useDronesAll, useFlightDetail, QUERY_KEYS } from "@/hooks";
import { updateFlight } from "@/generated/flight-ops/api/flights-flight-plans/flights-flight-plans";
import { EmptyState, PageEditorSkeleton } from "@/components/ui";
import { FLIGHT_STATUS, type CreateFlightPayload, type UpdateFlightPayload } from "@/types";

const FlightEditor = dynamic(
    () => import("@/components/flights/FlightEditor").then((m) => m.FlightEditor),
    { ssr: false, loading: () => <PageEditorSkeleton /> }
);
const FlightReplayDossier = dynamic(
    () => import("@/components/flights/FlightReplayDossier").then((m) => m.FlightReplayDossier),
    { ssr: false, loading: () => <PageEditorSkeleton /> }
);

export function FlightDetailClient() {
    const router = useRouter();
    const searchParams = useSearchParams();
    const t = useTranslations("flights");
    const params = useParams();
    const queryClient = useQueryClient();
    const flightId = Array.isArray(params?.id) ? params.id[0] : (params?.id as string);
    const tabParam = searchParams.get("tab");

    const {
        data: flight,
        isLoading: flightLoading,
        error: flightError,
    } = useFlightDetail(flightId, 5000);

    const isPostFlight =
        flight?.status === FLIGHT_STATUS.COMPLETED ||
        flight?.status === FLIGHT_STATUS.EMERGENCY_LANDING ||
        flight?.status === FLIGHT_STATUS.CANCELLED;
    const needsEditorAssets = Boolean(flight) && (!isPostFlight || tabParam === "plan");

    const { data: hubs = [], isLoading: hubsLoading } = useHubsAll(needsEditorAssets);
    const { data: drones = [], isLoading: dronesLoading } = useDronesAll(needsEditorAssets);

    const updateMutation = useMutation({
        mutationFn: (payload: UpdateFlightPayload) => updateFlight(flightId, payload),
        onSuccess: () => {
            toast.success(t("toasts.updated"));
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flights });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flightDetail(flightId) });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flightFeasibility(flightId) });
        },
        meta: { defaultErrorMessage: t("toasts.updateFailed") },
    });

    const handleSave = async (payload: CreateFlightPayload | UpdateFlightPayload) => {
        await updateMutation.mutateAsync(payload as UpdateFlightPayload);
    };

    if (flightLoading || (needsEditorAssets && (hubsLoading || dronesLoading))) {
        return <PageEditorSkeleton />;
    }

    if (flightError || !flight) {
        return (
            <div className="flex items-center justify-center min-h-[60vh] p-8">
                <EmptyState
                    icon={AlertCircle}
                    title={t("notFoundTitle")}
                    description={
                        flightError instanceof Error ? flightError.message : t("notFoundDesc")
                    }
                    action={{
                        label: t("backToFlights"),
                        onClick: () => router.push("/dashboard/flights"),
                        icon: ArrowLeft,
                        variant: "chamfer",
                    }}
                />
            </div>
        );
    }

    if (isPostFlight && tabParam !== "plan") {
        return (
            <FlightReplayDossier
                flight={flight}
                hubs={hubs}
                drones={drones}
                onViewPlan={() => router.replace(`/dashboard/flights/${flightId}?tab=plan`)}
            />
        );
    }

    return (
        <FlightEditor
            mode="edit"
            initialData={flight}
            hubs={hubs}
            drones={drones}
            onSave={handleSave}
            loading={updateMutation.isPending}
            onBackToReplay={
                isPostFlight ? () => router.replace(`/dashboard/flights/${flightId}`) : undefined
            }
        />
    );
}
