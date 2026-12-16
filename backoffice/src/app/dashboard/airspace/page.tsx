import { Suspense } from "react";
import { PageListSkeleton } from "@/components/ui/Skeleton";
import { AirspaceClient } from "./AirspaceClient";

export default function AirspacePage() {
    return (
        <Suspense fallback={<PageListSkeleton />}>
            <AirspaceClient />
        </Suspense>
    );
}
