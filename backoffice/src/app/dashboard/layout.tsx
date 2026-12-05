import type { Metadata } from "next";
import { Sidebar } from "@/components/layout";
import { AlertCenterDrawer, TopAlertBanner } from "@/components/alerts";
import { CopilotWidget } from "@/components/copilot";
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
            <a href="#main-content" className="skip-link">
                Skip to main content
            </a>
            <div className="h-screen flex flex-col lg:flex-row font-sans antialiased overflow-hidden bg-[var(--color-surface-base)] text-[var(--color-text-primary)]">
                <Sidebar />
                <div className="relative flex-1 flex flex-col min-w-0 min-h-0 overflow-hidden bg-[var(--color-surface-base)]">
                    <TopAlertBanner />
                    <main
                        id="main-content"
                        tabIndex={-1}
                        className="flex-1 flex flex-col min-w-0 overflow-y-auto utm-scroll focus:outline-none"
                    >
                        {children}
                    </main>
                </div>
                <CopilotWidget />
            </div>
            <AlertCenterDrawer />
        </LiveAlertsProvider>
    );
}
