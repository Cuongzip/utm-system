import type { Metadata } from "next";

export const metadata: Metadata = {
    title: "Drones",
};

export default function DronesLayout({ children }: { children: React.ReactNode }) {
    return children;
}
