import type { Metadata } from "next";

export const metadata: Metadata = {
    title: "New Flight",
};

export default function NewFlightLayout({ children }: { children: React.ReactNode }) {
    return children;
}
