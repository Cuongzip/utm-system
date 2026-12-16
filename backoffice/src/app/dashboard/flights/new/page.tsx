"use client";

import { useState } from "react";
import { useRouter } from "next/navigation";
import { useTranslations } from "next-intl";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { toast } from "sonner";
import { useHubsAll, useDronesAll, QUERY_KEYS } from "@/hooks";
import { createFlight } from "@/generated/flight-ops/api/flights-flight-plans/flights-flight-plans";
import { FlightEditor } from "@/components/flights";
import type { CreateFlightPayload, UpdateFlightPayload } from "@/types";

export default function NewFlightPage() {
    const router = useRouter();
    const t = useTranslations("flights");
    const queryClient = useQueryClient();
    const [draftKey, setDraftKey] = useState(0);

    const { data: hubs = [], isLoading: hubsLoading } = useHubsAll();
    const { data: drones = [], isLoading: dronesLoading } = useDronesAll();

    const createMutation = useMutation({
        mutationFn: (payload: CreateFlightPayload) => createFlight(payload),
        onSuccess: (data) => {
            toast.success(t("toasts.registered", { flight: data.flightNumber || "" }));
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flights });
            setDraftKey((k) => k + 1);
            router.push("/dashboard/flights");
        },
        meta: { defaultErrorMessage: t("toasts.createFailed") },
    });

    const handleSave = async (payload: CreateFlightPayload | UpdateFlightPayload) => {
        await createMutation.mutateAsync(payload as CreateFlightPayload);
    };

    const handleCancel = () => {
        setDraftKey((k) => k + 1);
        router.push("/dashboard/flights");
    };

    return (
        <FlightEditor
            key={draftKey}
            mode="create"
            hubs={hubs}
            drones={drones}
            onSave={handleSave}
            onCancel={handleCancel}
            loading={hubsLoading || dronesLoading || createMutation.isPending}
        />
    );
}
