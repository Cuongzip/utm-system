import type { Metadata } from "next";

export const metadata: Metadata = {
    title: "New Mission",
};

export default function NewMissionLayout({ children }: { children: React.ReactNode }) {
    return children;
}
