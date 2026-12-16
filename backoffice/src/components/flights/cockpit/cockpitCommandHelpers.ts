import type { useTranslations } from "next-intl";
import { CircleDot, Home, Pause, PlaneLanding, Play, type LucideIcon } from "lucide-react";
import type { SelectOption } from "@/components/ui";
import { calculateDistance, formatDistance } from "@/utils";
import {
    COMMAND_TYPE,
    HUB_STATUS,
    type CommandType,
    type FlightContingencyActionResult,
    type Hub,
    type TelemetryRecord,
} from "@/types";

export interface AirborneCommandButton {
    type: CommandType;
    label: string;
    icon: LucideIcon;
    disabled: boolean;
    parameters?: string;
    confirm?: { title: string; description: string; confirmText: string };
}

export function clampAdjustedAltitude(
    rawInput: string,
    delta: number,
    fallbackAltitudeM: number,
    maxAltitudeM = 400
): number {
    const base = Number.parseFloat(rawInput);
    const current = Number.isFinite(base) ? base : Math.round(fallbackAltitudeM);
    return Math.min(maxAltitudeM, Math.max(15, Math.round(current + delta)));
}

export function validateAltitudeCommandInput(
    rawInput: string,
    maxCeiling = 500
): { ok: true; roundedAltitudeM: number } | { ok: false; maxCeilingRounded: number } {
    const parsed = Number.parseFloat(rawInput);
    if (!Number.isFinite(parsed) || parsed < 10 || parsed > maxCeiling) {
        return { ok: false, maxCeilingRounded: Math.round(maxCeiling) };
    }
    return { ok: true, roundedAltitudeM: Math.round(parsed * 10) / 10 };
}

export function validateSpeedCommandInput(
    rawInput: string,
    maxSpeedMs = 30
): { ok: true; roundedSpeedMs: number } | { ok: false; maxSpeedRounded: number } {
    const parsed = Number.parseFloat(rawInput);
    if (!Number.isFinite(parsed) || parsed < 2 || parsed > maxSpeedMs) {
        return { ok: false, maxSpeedRounded: Math.round(maxSpeedMs) };
    }
    return { ok: true, roundedSpeedMs: Math.round(parsed * 10) / 10 };
}

export function buildRtlCommandParameters(
    departureHub: Hub | null,
    effectiveAltAgl: number | null | undefined,
    cruisingAltitudeM: number | null | undefined
): string | undefined {
    if (
        departureHub?.location?.latitude === undefined ||
        departureHub.location.longitude === undefined
    ) {
        return undefined;
    }
    return JSON.stringify({
        latitude: departureHub.location.latitude,
        longitude: departureHub.location.longitude,
        altitude: Math.max(40, Math.round(effectiveAltAgl ?? cruisingAltitudeM ?? 80)),
        targetHubId: departureHub.id,
    });
}

export function buildDivertHubOptions(
    hubs: readonly Hub[],
    arrivalHubId: string | undefined,
    telemetry: TelemetryRecord | null,
    placeholderLabel: string
): SelectOption[] {
    const activeHubs = hubs.filter(
        (h) =>
            h.id &&
            h.id !== arrivalHubId &&
            (h.status ?? "").toLowerCase() !== HUB_STATUS.INACTIVE &&
            h.location?.latitude !== undefined &&
            h.location?.longitude !== undefined
    );
    return [
        { value: "", label: placeholderLabel },
        ...activeHubs.map((h) => {
            const distSuffix =
                telemetry?.latitude != null && telemetry?.longitude != null
                    ? ` · ${formatDistance(
                          calculateDistance(
                              telemetry.latitude,
                              telemetry.longitude,
                              h.location!.latitude,
                              h.location!.longitude
                          )
                      )}`
                    : "";
            return { value: h.id, label: `${h.code || h.name}: ${h.name}${distSuffix}` };
        }),
    ];
}

export function isContingencyActionResult(value: unknown): value is FlightContingencyActionResult {
    return Boolean(
        value && typeof value === "object" && "executedAction" in value && "flight" in value
    );
}

export function parseDivertParameters(
    parameters: string | undefined
): { targetHubId: string; reason?: string } | null {
    if (!parameters) return null;
    try {
        const parsed = JSON.parse(parameters) as { targetHubId?: string; reason?: string };
        if (parsed.targetHubId) {
            return { targetHubId: parsed.targetHubId, reason: parsed.reason };
        }
    } catch {
        return null;
    }
    return null;
}

export function buildAirborneCommandButtons(params: {
    tCtrl: ReturnType<typeof useTranslations<"controlCenter">>;
    disabled: boolean;
    rtlParameters?: string;
}): AirborneCommandButton[] {
    const { tCtrl, disabled, rtlParameters } = params;
    return [
        { type: COMMAND_TYPE.HOVER, label: tCtrl("commands.hover"), icon: CircleDot, disabled },
        { type: COMMAND_TYPE.PAUSE, label: tCtrl("commands.pause"), icon: Pause, disabled },
        { type: COMMAND_TYPE.RESUME, label: tCtrl("commands.resume"), icon: Play, disabled },
        {
            type: COMMAND_TYPE.RTL,
            label: tCtrl("commands.rth"),
            icon: Home,
            disabled,
            parameters: rtlParameters,
            confirm: {
                title: tCtrl("confirmDialogs.rthTitle"),
                description: tCtrl("confirmDialogs.rthDesc"),
                confirmText: tCtrl("confirmDialogs.rthBtn"),
            },
        },
        {
            type: COMMAND_TYPE.LAND,
            label: tCtrl("commands.land"),
            icon: PlaneLanding,
            disabled,
            confirm: {
                title: tCtrl("confirmDialogs.landTitle"),
                description: tCtrl("confirmDialogs.landDesc"),
                confirmText: tCtrl("confirmDialogs.landBtn"),
            },
        },
    ];
}
