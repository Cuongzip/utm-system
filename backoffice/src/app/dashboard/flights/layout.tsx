import type { Metadata } from "next";

export const metadata: Metadata = {
    title: {
        default: "Flights",
        template: "%s | UTM Backoffice",
    },
};

export default function FlightsLayout({ children }: { children: React.ReactNode }) {
    return children;
}
