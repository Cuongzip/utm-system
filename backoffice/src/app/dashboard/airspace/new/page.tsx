import { Suspense } from "react";
import { PageEditorSkeleton } from "@/components/ui/Skeleton";
import { NewAirspaceClient } from "./NewAirspaceClient";

export default function NewAirspacePage() {
    return (
        <Suspense fallback={<PageEditorSkeleton />}>
            <NewAirspaceClient />
        </Suspense>
    );
}
