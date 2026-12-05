import type { Metadata } from "next";

export const metadata: Metadata = {
    title: {
        default: "Missions",
        template: "%s | UTM Backoffice",
    },
};

export default function MissionsLayout({ children }: { children: React.ReactNode }) {
    return children;
}
