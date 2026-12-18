"use client";

import { useEffect, useMemo, useState } from "react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useTranslations } from "next-intl";
import { toast } from "sonner";
import { confirmIncident } from "@/generated/safety/api/emergency-incidents/emergency-incidents";
import { QUERY_KEYS, useEmergencyPendingConfirmations, useLiveAlerts } from "@/hooks";
import { EmergencyConfirmationModal } from "./modals/EmergencyConfirmationModal";

export const OPEN_EMERGENCY_CONFIRM_EVENT = "utm:open-emergency-confirm";
const COPILOT_CLOSE_EVENT = "utm:copilot-close";

export function GlobalEmergencyConfirmationHost() {
    const t = useTranslations("emergency");
    const queryClient = useQueryClient();
    const { closeDrawer } = useLiveAlerts();
    const { data: pendingConfirmations = [] } = useEmergencyPendingConfirmations();
    const [dismissedIds, setDismissedIds] = useState<Set<string>>(() => new Set());
    const [manualOpen, setManualOpen] = useState(false);

    useEffect(() => {
        const handleOpen = () => {
            setDismissedIds(new Set());
            setManualOpen(true);
        };
        window.addEventListener(OPEN_EMERGENCY_CONFIRM_EVENT, handleOpen);
        return () => window.removeEventListener(OPEN_EMERGENCY_CONFIRM_EVENT, handleOpen);
    }, []);

    const confirmMutation = useMutation({
        mutationFn: ({ id, approved }: { id: string; approved: boolean }) =>
            confirmIncident(id, { approved }),
        onSuccess: (_, variables) => {
            setDismissedIds((prev) => {
                if (!prev.has(variables.id)) return prev;
                const next = new Set(prev);
                next.delete(variables.id);
                return next;
            });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.emergencyActive });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.emergencyPending });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.emergencyStats });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.emergencyIncidents() });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.bffAlertsLiveFeed });
            toast.success(
                variables.approved ? t("actionConfirmedToast") : t("actionRejectedToast")
            );
        },
        meta: { defaultErrorMessage: t("confirmFailed") },
    });

    const visibleQueue = useMemo(() => {
        if (manualOpen) return pendingConfirmations;
        return pendingConfirmations.filter((item) => !dismissedIds.has(item.incidentId));
    }, [manualOpen, pendingConfirmations, dismissedIds]);

    const isOpen = visibleQueue.length > 0;

    useEffect(() => {
        if (!isOpen) return;
        closeDrawer();
        window.dispatchEvent(new Event(COPILOT_CLOSE_EVENT));
    }, [isOpen, closeDrawer]);

    const handleDismissCurrent = (incidentId: string) => {
        setManualOpen(false);
        setDismissedIds((prev) => {
            const next = new Set(prev);
            next.add(incidentId);
            return next;
        });
    };

    if (!isOpen) return null;

    return (
        <EmergencyConfirmationModal
            isOpen
            pendingConfirmations={visibleQueue}
            onDismiss={handleDismissCurrent}
            onConfirmAction={(id, approved) => confirmMutation.mutate({ id, approved })}
            submitting={confirmMutation.isPending}
        />
    );
}
