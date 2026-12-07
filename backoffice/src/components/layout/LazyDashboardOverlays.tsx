"use client";

import { useState } from "react";
import dynamic from "next/dynamic";
import { useLiveAlerts } from "@/providers/LiveAlertsProvider";

const CopilotWidget = dynamic(
    () => import("@/components/copilot/CopilotWidget").then((m) => m.CopilotWidget),
    { ssr: false }
);

const AlertCenterDrawer = dynamic(
    () => import("@/components/alerts/AlertCenterDrawer").then((m) => m.AlertCenterDrawer),
    { ssr: false }
);

export function LazyDashboardOverlays() {
    const { isDrawerOpen } = useLiveAlerts();
    const [hasOpenedDrawer, setHasOpenedDrawer] = useState(false);

    if (isDrawerOpen && !hasOpenedDrawer) {
        setHasOpenedDrawer(true);
    }

    return (
        <>
            <CopilotWidget />
            {hasOpenedDrawer && <AlertCenterDrawer />}
        </>
    );
}
