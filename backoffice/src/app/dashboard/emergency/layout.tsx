import type { Metadata } from "next";

export const metadata: Metadata = {
    title: {
        default: "Emergency",
        template: "%s | UTM Backoffice",
    },
};

export default function EmergencyLayout({ children }: { children: React.ReactNode }) {
    return children;
}
