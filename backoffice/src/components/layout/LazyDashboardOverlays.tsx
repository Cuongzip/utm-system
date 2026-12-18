"use client";

import { useState } from "react";
import dynamic from "next/dynamic";
import { useContextualHelp } from "@/providers/ContextualHelpProvider";
import { useLiveAlerts } from "@/providers/LiveAlertsProvider";
import { GlobalEmergencyConfirmationHost } from "@/components/emergency/GlobalEmergencyConfirmationHost";
import { SessionExpiredDialog } from "./SessionExpiredDialog";

const CopilotWidget = dynamic(
    () => import("@/components/copilot/CopilotWidget").then((m) => m.CopilotWidget),
    { ssr: false }
);

const AlertCenterDrawer = dynamic(
    () => import("@/components/alerts/AlertCenterDrawer").then((m) => m.AlertCenterDrawer),
    { ssr: false }
);

const ContextualHelpDrawer = dynamic(
    () => import("@/components/guide/ContextualHelpDrawer").then((m) => m.ContextualHelpDrawer),
    { ssr: false }
);

export function LazyDashboardOverlays() {
    const { isDrawerOpen } = useLiveAlerts();
    const { isOpen: isHelpOpen } = useContextualHelp();
    const [hasOpenedDrawer, setHasOpenedDrawer] = useState(false);
    const [hasOpenedHelp, setHasOpenedHelp] = useState(false);

    if (isDrawerOpen && !hasOpenedDrawer) {
        setHasOpenedDrawer(true);
    }

    if (isHelpOpen && !hasOpenedHelp) {
        setHasOpenedHelp(true);
    }

    return (
        <>
            <CopilotWidget />
            {hasOpenedDrawer && <AlertCenterDrawer />}
            {hasOpenedHelp && <ContextualHelpDrawer />}
            <GlobalEmergencyConfirmationHost />
            <SessionExpiredDialog />
        </>
    );
}
