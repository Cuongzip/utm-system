import type { Metadata } from "next";
import { Suspense } from "react";
import { HubsWorkspace } from "@/components/hubs";

export const metadata: Metadata = {
    title: "Vertiport Hubs",
};

export default function HubsPage() {
    return (
        <Suspense fallback={null}>
            <HubsWorkspace />
        </Suspense>
    );
}
