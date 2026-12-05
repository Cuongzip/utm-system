import type { Metadata } from "next";

export const metadata: Metadata = {
    title: {
        default: "Airspace",
        template: "%s | UTM Backoffice",
    },
};

export default function AirspaceLayout({ children }: { children: React.ReactNode }) {
    return children;
}
