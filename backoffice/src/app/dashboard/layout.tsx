import type { Metadata } from "next";
import { Sidebar } from "@/components/layout/Sidebar";
import { SystemHealthBanner } from "@/components/layout/SystemHealthBanner";
import { TopAlertBanner } from "@/components/alerts/TopAlertBanner";
import { LazyDashboardOverlays } from "@/components/layout/LazyDashboardOverlays";
import { ContextualHelpProvider } from "@/providers/ContextualHelpProvider";
import { LiveAlertsProvider } from "@/providers/LiveAlertsProvider";

export const metadata: Metadata = {
    title: {
        default: "Operations Center",
        template: "%s | UTM Backoffice",
    },
};

export default function DashboardLayout({ children }: { children: React.ReactNode }) {
    return (
        <LiveAlertsProvider>
            <ContextualHelpProvider>
                <a href="#main-content" className="skip-link">
                    Skip to main content
                </a>
                <div className="h-screen flex flex-col lg:flex-row font-sans antialiased overflow-hidden bg-[var(--color-surface-base)] text-[var(--color-text-primary)]">
                    <Sidebar />
                    <div className="relative flex-1 flex flex-col min-w-0 min-h-0 overflow-hidden bg-[var(--color-surface-base)]">
                        <SystemHealthBanner />
                        <TopAlertBanner />
                        <main
                            id="main-content"
                            tabIndex={-1}
                            className="flex-1 flex flex-col min-w-0 overflow-y-auto utm-scroll focus:outline-none"
                        >
                            {children}
                        </main>
                    </div>
                </div>
                <LazyDashboardOverlays />
            </ContextualHelpProvider>
        </LiveAlertsProvider>
    );
}
