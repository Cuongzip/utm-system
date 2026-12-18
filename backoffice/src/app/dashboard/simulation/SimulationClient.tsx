"use client";

import { useCallback, useState } from "react";
import dynamic from "next/dynamic";
import { useTranslations } from "next-intl";
import {
    ChamferButton,
    PageHeader,
    ErrorState,
    UnderlineTabs,
    type UnderlineTabItem,
} from "@/components/ui";
import { Plus } from "lucide-react";
import { toast } from "sonner";
import { SimulationTable } from "@/components/simulation/SimulationTable";
import { DeviceHeartbeatTable } from "@/components/simulation/DeviceHeartbeatTable";
import {
    powerOff,
    powerOn,
} from "@/generated/simulation/api/device-power-simulation/device-power-simulation";
import {
    createSession,
    deleteSession,
    getSessions,
    pauseSession,
    resumeSession,
    stopSession,
} from "@/generated/simulation/api/simulation/simulation";
import { normalizeList } from "@/services/apiClient";
import { useConnectivityDevices, QUERY_KEYS } from "@/hooks";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
    ONLINE_DEVICE_STATUS,
    SIMULATION_STATUS,
    type CreateSimulationSessionPayload,
    type SimulationSession,
} from "@/types";

const AddSimulationModal = dynamic(
    () => import("@/components/simulation/AddSimulationModal").then((m) => m.AddSimulationModal),
    { ssr: false }
);
const BenchmarkTab = dynamic(
    () => import("@/components/simulation/benchmark/BenchmarkTab").then((m) => m.BenchmarkTab),
    { ssr: false }
);

type SimulationTab = "sessions" | "devices" | "benchmark";

export function SimulationClient() {
    const t = useTranslations("simulation");
    const queryClient = useQueryClient();
    const [activeTab, setActiveTab] = useState<SimulationTab>("sessions");
    const [isLaunchOpen, setIsLaunchOpen] = useState(false);

    const {
        data: sessions = [],
        isLoading: loading,
        isError,
        refetch: refreshSessions,
    } = useQuery({
        queryKey: QUERY_KEYS.simulation,
        queryFn: async () => {
            const res = normalizeList<SimulationSession>(
                (await getSessions()) as { items?: SimulationSession[]; total?: number }
            );
            return res.items;
        },
        refetchInterval: (query) => {
            if (activeTab !== "sessions") return false;
            const items = query.state.data ?? [];
            const hasRunning = items.some(
                (s) => String(s.status ?? "").toLowerCase() === SIMULATION_STATUS.RUNNING
            );
            return hasRunning ? 3000 : false;
        },
    });

    const deleteSessionMutation = useMutation({
        mutationFn: (id: string) => deleteSession(id),
        onSuccess: () => {
            toast.success(t("deletedToast"));
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.simulation });
        },
        meta: { defaultErrorMessage: t("deleteError") },
    });

    const openLaunchModal = useCallback(() => setIsLaunchOpen(true), []);
    const closeModal = useCallback(() => setIsLaunchOpen(false), []);

    const {
        data: devicesData,
        isLoading: devicesLoading,
        refetch: refetchDevices,
    } = useConnectivityDevices(activeTab === "devices");
    const devices = devicesData ?? [];

    const createSessionMutation = useMutation({
        mutationFn: (payload: CreateSimulationSessionPayload) => createSession(payload),
        onSuccess: () => {
            toast.success(t("launchedToast"));
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.simulation });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flights });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.drones });
        },
        meta: { defaultErrorMessage: t("launchError") },
    });

    const pauseSessionMutation = useMutation({
        mutationFn: (id: string) => pauseSession(id),
        onSuccess: () => {
            toast.success(t("pausedToast"));
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.simulation });
        },
        meta: { defaultErrorMessage: t("pauseError") },
    });

    const resumeSessionMutation = useMutation({
        mutationFn: (id: string) => resumeSession(id),
        onSuccess: () => {
            toast.success(t("resumedToast"));
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.simulation });
        },
        meta: { defaultErrorMessage: t("resumeError") },
    });

    const stopSessionMutation = useMutation({
        mutationFn: (id: string) => stopSession(id),
        onSuccess: () => {
            toast.success(t("stoppedToast"));
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.simulation });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flights });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.drones });
        },
        meta: { defaultErrorMessage: t("stopError") },
    });

    const handleOpenLaunchModal = useCallback(() => {
        queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flights });
        queryClient.invalidateQueries({ queryKey: QUERY_KEYS.drones });
        openLaunchModal();
    }, [queryClient, openLaunchModal]);

    const powerOnMutation = useMutation({
        mutationFn: (id: string) => powerOn(id),
        onSuccess: (_data, id) => {
            toast.success(t("poweredOnToast", { id: id.slice(0, 8) }));
            refetchDevices();
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.connectivity });
        },
        meta: { defaultErrorMessage: t("powerOnError") },
    });

    const powerOffMutation = useMutation({
        mutationFn: (id: string) => powerOff(id),
        onSuccess: (_data, id) => {
            toast.success(t("poweredOffToast", { id: id.slice(0, 8) }));
            refetchDevices();
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.connectivity });
        },
        meta: { defaultErrorMessage: t("powerOffError") },
    });

    const onlineCount = devices.filter((d) => d.connectionStatus === ONLINE_DEVICE_STATUS).length;

    const tabs: readonly UnderlineTabItem<SimulationTab>[] = [
        { id: "sessions", label: t("tabSessions"), count: sessions.length },
        { id: "devices", label: t("tabDevices"), count: devicesData?.length },
        { id: "benchmark", label: t("tabBenchmark") },
    ];

    return (
        <div className="p-4 sm:p-6 lg:p-8 flex flex-col gap-6 w-full">
            <PageHeader title={t("title")}>
                <ChamferButton variant="dark" size="sm" onClick={handleOpenLaunchModal}>
                    <Plus className="w-4 h-4 text-white" aria-hidden="true" />
                    <span>{t("launchBtn")}</span>
                </ChamferButton>
            </PageHeader>

            <UnderlineTabs
                tabs={tabs}
                activeTab={activeTab}
                onTabChange={setActiveTab}
                ariaLabel={t("viewsAria")}
                rightSlot={
                    activeTab === "devices" && devices.length > 0 ? (
                        <span className="text-xs font-mono text-[var(--color-text-secondary)]">
                            <strong className="text-[var(--color-status-online-text)] tabular-nums">
                                {onlineCount}
                            </strong>{" "}
                            / {devices.length} {t("onlineCountLabel")}
                        </span>
                    ) : undefined
                }
            />

            {activeTab === "sessions" ? (
                isError && sessions.length === 0 ? (
                    <ErrorState
                        title={t("loadErrorTitle")}
                        description={t("loadErrorDesc")}
                        onRetry={() => refreshSessions()}
                    />
                ) : (
                    <SimulationTable
                        sessions={sessions}
                        loading={loading}
                        onPauseSession={(id) => pauseSessionMutation.mutate(id)}
                        onResumeSession={(id) => resumeSessionMutation.mutate(id)}
                        onStopSession={(id) => stopSessionMutation.mutate(id)}
                        onDeleteSession={(id) => deleteSessionMutation.mutate(id)}
                        onRefresh={() =>
                            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.simulation })
                        }
                    />
                )
            ) : activeTab === "devices" ? (
                <DeviceHeartbeatTable
                    devices={devices}
                    loading={devicesLoading}
                    onPowerOnDevice={(id) => powerOnMutation.mutateAsync(id)}
                    onPowerOffDevice={(id) => powerOffMutation.mutateAsync(id)}
                />
            ) : (
                <BenchmarkTab />
            )}

            {isLaunchOpen && (
                <AddSimulationModal
                    isOpen
                    onClose={closeModal}
                    activeSessions={sessions}
                    onSubmit={async (payload) => {
                        await createSessionMutation.mutateAsync(payload);
                    }}
                />
            )}
        </div>
    );
}
