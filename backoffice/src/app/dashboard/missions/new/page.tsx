import { Suspense } from "react";
import { PageEditorSkeleton } from "@/components/ui/Skeleton";
import { NewMissionClient } from "./NewMissionClient";

export default function NewMissionPage() {
    return (
        <Suspense fallback={<PageEditorSkeleton />}>
            <NewMissionClient />
        </Suspense>
    );
}
