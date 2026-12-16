import type { Metadata } from "next";
import { Suspense } from "react";
import { PageEditorSkeleton } from "@/components/ui/Skeleton";
import { EditAirspaceClient } from "./EditAirspaceClient";

export const metadata: Metadata = {
    title: "Edit Airspace Zone",
};

export default function EditAirspacePage() {
    return (
        <Suspense fallback={<PageEditorSkeleton />}>
            <EditAirspaceClient />
        </Suspense>
    );
}
