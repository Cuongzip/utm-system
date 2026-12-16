import type { useTranslations } from "next-intl";
import {
    ActionMenu,
    StatusBadge,
    type ActionMenuItem,
    type DataTableColumn,
} from "@/components/ui";
import {
    OFFLINE_DEVICE_STATUS,
    TELEMETRY_MODES,
    type DeviceRegistration,
    type TelemetryMode,
} from "@/types";
import { formatDateTime, formatRelativeTime } from "@/utils";

export function isKnownTelemetryMode(val: string): val is TelemetryMode {
    return (TELEMETRY_MODES as readonly string[]).includes(val);
}

type DeviceTableTranslator = ReturnType<typeof useTranslations<"connectivity.table">>;
type DeviceModesTranslator = ReturnType<typeof useTranslations<"connectivity.modes">>;
type CommonTranslator = ReturnType<typeof useTranslations<"common">>;

export function resolveDeviceModeDisplay(
    device: DeviceRegistration,
    tModes: DeviceModesTranslator
): string {
    const activeMode = device.telemetryMode ?? "idle";
    return isKnownTelemetryMode(activeMode) ? tModes(activeMode) : activeMode;
}

interface DeviceColumnParams {
    t: DeviceTableTranslator;
    tModes: DeviceModesTranslator;
    tCommon: CommonTranslator;
    onManageCertificate: (device: DeviceRegistration) => void;
    getActions: (device: DeviceRegistration) => ActionMenuItem[];
}

export function buildDeviceColumns({
    t,
    tModes,
    tCommon,
    onManageCertificate,
    getActions,
}: DeviceColumnParams): DataTableColumn<DeviceRegistration>[] {
    return [
        {
            id: "deviceIdentifier",
            header: t("colDeviceId"),
            mono: true,
            bold: true,
            darkText: true,
            truncate: true,
            cellClassName: "min-w-[165px] max-w-[260px]",
            tooltip: (device) => device.deviceIdentifier,
            render: (device) => (
                <button
                    type="button"
                    onClick={() => onManageCertificate(device)}
                    className="font-mono font-bold text-[var(--color-accent-hover)] hover:underline text-left truncate max-w-full block focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded"
                >
                    {device.deviceIdentifier || "--"}
                </button>
            ),
        },
        {
            id: "droneModel",
            header: t("colDroneModel"),
            truncate: true,
            cellClassName: "max-w-[260px]",
            tooltip: (device) =>
                [
                    device.droneRegistrationNumber,
                    device.droneModel,
                    device.droneId ? `ID: ${device.droneId}` : null,
                ]
                    .filter(Boolean)
                    .join(" • ") || undefined,
            render: (device) => (
                <div className="flex flex-col min-w-0">
                    <span className="font-semibold text-[var(--color-text-primary)] truncate">
                        {device.droneRegistrationNumber || t("unlinked")}
                    </span>
                    {device.droneModel && (
                        <span className="text-[11px] text-[var(--color-text-muted)] truncate">
                            {device.droneModel}
                        </span>
                    )}
                </div>
            ),
        },
        {
            id: "status",
            header: t("colStatus"),
            render: (device) => (
                <StatusBadge status={device.connectionStatus ?? OFFLINE_DEVICE_STATUS} />
            ),
        },
        {
            id: "telemetry",
            header: t("colTelemetry"),
            render: (device) => (
                <span className="inline-flex items-center px-2 py-0.5 rounded border border-[var(--color-border-default)] bg-[var(--color-surface-card)] font-mono text-[10px] font-bold uppercase text-[var(--color-text-secondary)]">
                    {resolveDeviceModeDisplay(device, tModes)}
                </span>
            ),
        },
        {
            id: "socket",
            header: t("colSocket"),
            mono: true,
            subtle: true,
            truncate: true,
            cellClassName: "max-w-[220px]",
            tooltip: (device) => device.socketId || undefined,
            render: (device) =>
                device.socketId ? device.socketId.replace(/^wss?:\/\//i, "") : "--",
        },
        {
            id: "lastSeen",
            header: t("colLastSeen"),
            mono: true,
            subtle: true,
            cellClassName: "whitespace-nowrap",
            tooltip: (device) =>
                device.lastSeenAt
                    ? formatDateTime(device.lastSeenAt, "MMM dd, yyyy HH:mm:ss")
                    : undefined,
            render: (device) =>
                device.lastSeenAt ? formatRelativeTime(device.lastSeenAt) : tCommon("never"),
        },
        {
            id: "actions",
            header: t("colActions"),
            align: "right",
            stopPropagation: true,
            render: (device) => <ActionMenu items={getActions(device)} />,
        },
    ];
}
