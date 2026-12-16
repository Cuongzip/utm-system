import type { Metadata } from "next";
import { Suspense } from "react";
import { PageEditorSkeleton } from "@/components/ui/Skeleton";
import { EditMissionClient } from "./EditMissionClient";

export const metadata: Metadata = {
    title: "Mission Details",
};

export default function EditMissionPage() {
    return (
        <Suspense fallback={<PageEditorSkeleton />}>
            <EditMissionClient />
        </Suspense>
    );
}
