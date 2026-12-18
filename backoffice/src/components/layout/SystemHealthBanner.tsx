"use client";

import { useEffect, useState } from "react";
import { useTranslations } from "next-intl";
import { RefreshCw, WifiOff } from "lucide-react";
import { ChamferButton } from "@/components/ui";
import {
    onServiceStompHealthChange,
    reconnectServiceStomp,
    type StompChannelHealth,
} from "@/lib/stomp";
import { isSessionExpiredActive, SESSION_EXPIRED_EVENT } from "@/services/apiClient";

export function SystemHealthBanner() {
    const t = useTranslations("common");
    const [telemetryHealth, setTelemetryHealth] = useState<StompChannelHealth>("idle");
    const [safetyHealth, setSafetyHealth] = useState<StompChannelHealth>("idle");
    const [sessionExpired, setSessionExpired] = useState(() => isSessionExpiredActive());

    useEffect(() => {
        const unsubTelemetry = onServiceStompHealthChange("telemetry", setTelemetryHealth);
        const unsubSafety = onServiceStompHealthChange("safety", setSafetyHealth);
        const handleExpired = () => setSessionExpired(true);
        window.addEventListener(SESSION_EXPIRED_EVENT, handleExpired);
        return () => {
            unsubTelemetry();
            unsubSafety();
            window.removeEventListener(SESSION_EXPIRED_EVENT, handleExpired);
        };
    }, []);

    if (sessionExpired) {
        return null;
    }

    const disconnectedChannels: string[] = [];
    if (telemetryHealth === "disconnected") disconnectedChannels.push(t("channelTelemetry"));
    if (safetyHealth === "disconnected") disconnectedChannels.push(t("channelSafety"));

    if (disconnectedChannels.length === 0) {
        return null;
    }

    const handleReconnect = () => {
        setSessionExpired(isSessionExpiredActive());
        if (telemetryHealth === "disconnected") reconnectServiceStomp("telemetry");
        if (safetyHealth === "disconnected") reconnectServiceStomp("safety");
    };

    return (
        <div
            role="status"
            aria-live="polite"
            className="shrink-0 z-[var(--z-system-banner)] px-4 sm:px-6 py-2 bg-[var(--color-surface-card)] border-b border-[var(--color-border-default)] flex flex-wrap items-center justify-between gap-2 text-xs"
        >
            <div className="flex items-center gap-2 min-w-0 text-[var(--color-text-primary)]">
                <WifiOff className="w-4 h-4 shrink-0 text-[#92400E]" aria-hidden="true" />
                <span className="font-semibold">{t("streamDisconnectedTitle")}</span>
                <span className="text-[var(--color-text-secondary)] truncate">
                    ({disconnectedChannels.join(", ")})
                </span>
            </div>

            <ChamferButton variant="outline" size="xs" clip="xs" onClick={handleReconnect}>
                <RefreshCw className="w-3 h-3" aria-hidden="true" />
                <span>{t("reconnect")}</span>
            </ChamferButton>
        </div>
    );
}
