import { useState, useMemo } from "react";
import { useLocale, useTranslations } from "next-intl";
import { Activity, Trash2, Radio, ShieldCheck, Gauge, Plus } from "lucide-react";
import {
    StatusBadge,
    TableFilterBar,
    type SelectOption,
    EmptyState,
    ConfirmDialog,
    ActionMenu,
    type ActionMenuItem,
    DataTable,
    ChamferButton,
} from "@/components/ui";
import { usePagination } from "@/hooks";
import type { AppLocale } from "@/i18n";
import {
    OFFLINE_DEVICE_STATUS,
    DEVICE_CONNECTION_STATUSES,
    TELEMETRY_MODES,
    type DeviceRegistration,
    type DeviceConnectionStatus,
    type TelemetryMode,
    type TelemetryModeConfig,
} from "@/types";
import { formatRelativeTime, createStatusOptions, compareCreatedDesc } from "@/utils";
import { buildDeviceColumns, resolveDeviceModeDisplay } from "./deviceColumns";
import { DeviceTelemetryModeModal } from "./DeviceTelemetryModeModal";

interface RegisteredDevicesTableProps {
    devices: DeviceRegistration[];
    modeConfigs?: TelemetryModeConfig[];
    loading: boolean;
    onHeartbeat: (id: string) => void;
    onRevoke: (id: string) => void;
    onManageCertificate: (device: DeviceRegistration) => void;
    onSetTelemetryMode: (deviceId: string, mode: TelemetryMode, reason?: string) => void;
    isUpdatingMode?: boolean;
    onRegisterDevice?: () => void;
}

export function RegisteredDevicesTable({
    devices = [],
    modeConfigs = [],
    loading = false,
    onHeartbeat,
    onRevoke,
    onManageCertificate,
    onSetTelemetryMode,
    isUpdatingMode = false,
    onRegisterDevice,
}: RegisteredDevicesTableProps) {
    const t = useTranslations("connectivity.table");
    const tModes = useTranslations("connectivity.modes");
    const tConn = useTranslations("connectivity");
    const tCommon = useTranslations("common");
    const locale = useLocale() as AppLocale;
    const [search, setSearch] = useState("");
    const [statusFilter, setStatusFilter] = useState<"all" | DeviceConnectionStatus>("all");
    const [deviceToRevoke, setDeviceToRevoke] = useState<DeviceRegistration | null>(null);
    const [modeTargetDevice, setModeTargetDevice] = useState<DeviceRegistration | null>(null);
    const [selectedMode, setSelectedMode] = useState<TelemetryMode>("normal");
    const [modeReason, setModeReason] = useState("");

    const deviceStatusOptions: SelectOption[] = useMemo(
        () => createStatusOptions(DEVICE_CONNECTION_STATUSES, undefined, undefined, locale),
        [locale]
    );

    const telemetryModeOptions: SelectOption[] = useMemo(() => {
        const cfgMap = new Map(modeConfigs.filter((c) => Boolean(c.mode)).map((c) => [c.mode!, c]));
        return TELEMETRY_MODES.map((mode) => {
            const cfg = cfgMap.get(mode);
            if (cfg && cfg.rateHz != null) {
                return {
                    value: mode,
                    label: `${tModes(mode)} (${cfg.rateHz} Hz${cfg.intervalMs ? ` · ${cfg.intervalMs}ms` : ""})`,
                };
            }
            return { value: mode, label: tModes(`${mode}Full`) };
        });
    }, [modeConfigs, tModes]);

    const sortedDevices = useMemo(() => [...devices].sort(compareCreatedDesc), [devices]);
    const hasFilters = Boolean(search.trim()) || statusFilter !== "all";

    const filteredDevices = useMemo(() => {
        const q = search.trim().toLowerCase();
        return sortedDevices.filter((d) => {
            const matchSearch =
                !q ||
                d.deviceIdentifier?.toLowerCase().includes(q) ||
                d.droneId?.toLowerCase().includes(q) ||
                d.droneRegistrationNumber?.toLowerCase().includes(q) ||
                d.droneModel?.toLowerCase().includes(q) ||
                d.socketId?.toLowerCase().includes(q);
            const matchStatus = statusFilter === "all" || d.connectionStatus === statusFilter;
            return Boolean(matchSearch && matchStatus);
        });
    }, [sortedDevices, search, statusFilter]);

    const { currentPage, totalPages, totalItems, paginatedItems, setCurrentPage } =
        usePagination(filteredDevices);

    const clearFilters = () => {
        setSearch("");
        setStatusFilter("all");
        setCurrentPage(1);
    };

    const openModeModal = (device: DeviceRegistration) => {
        setModeTargetDevice(device);
        setSelectedMode((device.telemetryMode as TelemetryMode) ?? "normal");
        setModeReason(device.telemetryModeReason ?? "");
    };

    const getActions = (device: DeviceRegistration): ActionMenuItem[] => [
        {
            label: t("pingHeartbeat"),
            icon: (
                <Activity
                    className="w-3.5 h-3.5 text-[var(--color-status-online-text)]"
                    aria-hidden="true"
                />
            ),
            onClick: () => onHeartbeat(device.id),
        },
        {
            label: t("x509Certificate"),
            icon: <ShieldCheck className="w-3.5 h-3.5 text-slate-600" aria-hidden="true" />,
            onClick: () => onManageCertificate(device),
        },
        {
            label: t("telemetryMode"),
            icon: <Gauge className="w-3.5 h-3.5 text-slate-600" aria-hidden="true" />,
            onClick: () => openModeModal(device),
        },
        {
            label: t("revokeDevice"),
            icon: (
                <Trash2
                    className="w-3.5 h-3.5 text-[var(--color-status-alert-text)]"
                    aria-hidden="true"
                />
            ),
            danger: true,
            onClick: () => setDeviceToRevoke(device),
        },
    ];

    const columns = buildDeviceColumns({ t, tModes, tCommon, onManageCertificate, getActions });

    const desktopEmpty = (
        <EmptyState
            icon={Radio}
            title={hasFilters ? t("emptyFilteredTitle") : t("emptyTitle")}
            description={hasFilters ? t("emptyFilteredDesc") : t("emptyDesc")}
            action={
                hasFilters ? (
                    <ChamferButton variant="outline" size="sm" onClick={clearFilters}>
                        {t("clearFilters")}
                    </ChamferButton>
                ) : onRegisterDevice ? (
                    <ChamferButton variant="dark" size="sm" onClick={onRegisterDevice}>
                        <Plus className="w-4 h-4" aria-hidden="true" />
                        <span>{tConn("registerDevice")}</span>
                    </ChamferButton>
                ) : undefined
            }
        />
    );

    const mobileEmpty = (
        <EmptyState
            icon={Radio}
            title={hasFilters ? t("emptyFilteredTitle") : t("emptyTitle")}
            description={hasFilters ? t("emptyFilteredDesc") : t("emptyDesc")}
        />
    );

    return (
        <div className="flex flex-col gap-4 w-full">
            <TableFilterBar
                searchQuery={search}
                onSearchChange={(val) => {
                    setSearch(val);
                    setCurrentPage(1);
                }}
                searchPlaceholder={t("searchPlaceholder")}
                statusFilter={statusFilter}
                onStatusFilterChange={(val) => {
                    setStatusFilter(val as "all" | DeviceConnectionStatus);
                    setCurrentPage(1);
                }}
                statusOptions={deviceStatusOptions}
                onClearFilters={clearFilters}
                totalCount={devices.length}
                filteredCount={filteredDevices.length}
                itemLabel={t("itemLabel")}
            />

            <DataTable
                items={paginatedItems}
                columns={columns}
                getRowKey={(d) => d.id}
                loading={loading}
                loadingMessage={t("loading")}
                mobileLayout="divide"
                emptyState={desktopEmpty}
                mobileEmptyState={mobileEmpty}
                renderMobileCard={(device) => (
                    <div className="px-4 py-3 flex items-start justify-between gap-3 bg-white hover:bg-[var(--color-surface-base)] transition-colors">
                        <button
                            type="button"
                            onClick={() => onManageCertificate(device)}
                            className="min-w-0 flex-1 min-h-11 py-1 text-left space-y-1 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded group"
                        >
                            <div className="flex flex-wrap items-center gap-2">
                                <span className="font-mono text-sm font-bold text-[var(--color-accent-hover)] group-hover:underline break-all">
                                    {device.deviceIdentifier || "--"}
                                </span>
                                <StatusBadge
                                    status={device.connectionStatus ?? OFFLINE_DEVICE_STATUS}
                                />
                            </div>
                            <div className="text-xs text-[var(--color-text-secondary)] truncate">
                                {device.droneRegistrationNumber || t("unlinked")}
                                {device.droneModel ? ` · ${device.droneModel}` : ""}
                            </div>
                            <div className="flex flex-wrap items-center gap-x-3 gap-y-0.5 text-[11px] font-mono text-[var(--color-text-muted)]">
                                <span>{resolveDeviceModeDisplay(device, tModes)}</span>
                                <span>
                                    {device.lastSeenAt
                                        ? formatRelativeTime(device.lastSeenAt)
                                        : tCommon("never")}
                                </span>
                            </div>
                        </button>
                        <div className="shrink-0">
                            <ActionMenu items={getActions(device)} />
                        </div>
                    </div>
                )}
                pagination={{
                    currentPage,
                    totalPages,
                    totalItems,
                    onPageChange: setCurrentPage,
                    itemLabel: t("itemLabel"),
                }}
            />

            <DeviceTelemetryModeModal
                device={modeTargetDevice}
                selectedMode={selectedMode}
                modeReason={modeReason}
                modeOptions={telemetryModeOptions}
                isUpdatingMode={isUpdatingMode}
                onSelectMode={setSelectedMode}
                onChangeReason={setModeReason}
                onClose={() => setModeTargetDevice(null)}
                onApply={() => {
                    if (modeTargetDevice) {
                        onSetTelemetryMode(
                            modeTargetDevice.id,
                            selectedMode,
                            modeReason.trim() || undefined
                        );
                        setModeTargetDevice(null);
                    }
                }}
            />

            <ConfirmDialog
                isOpen={Boolean(deviceToRevoke)}
                tone="danger"
                onClose={() => setDeviceToRevoke(null)}
                onConfirm={() => {
                    if (deviceToRevoke) {
                        onRevoke(deviceToRevoke.id);
                        setDeviceToRevoke(null);
                    }
                }}
                title={t("revokeTitle")}
                description={
                    <span>
                        {t("revokeDescPrefix")}
                        <strong className="text-slate-900 font-mono">
                            {deviceToRevoke?.deviceIdentifier || t("revokeDescFallback")}
                        </strong>
                        {t("revokeDescSuffix")}
                    </span>
                }
                confirmText={t("revokeDevice")}
            />
        </div>
    );
}
