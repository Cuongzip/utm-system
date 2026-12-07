import type { Metadata } from "next";
import { Suspense } from "react";
import { PageEditorSkeleton } from "@/components/ui/Skeleton";
import { HubsWorkspace } from "@/components/hubs/HubsWorkspace";

export const metadata: Metadata = {
    title: "Vertiport Hubs",
};

export default function HubsPage() {
    return (
        <Suspense fallback={<PageEditorSkeleton />}>
            <HubsWorkspace />
        </Suspense>
    );
}
