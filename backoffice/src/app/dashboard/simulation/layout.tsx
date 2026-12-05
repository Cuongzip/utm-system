import type { Metadata } from "next";

export const metadata: Metadata = {
    title: {
        default: "Simulation",
        template: "%s | UTM Backoffice",
    },
};

export default function SimulationLayout({ children }: { children: React.ReactNode }) {
    return children;
}
