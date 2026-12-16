import { Suspense } from "react";
import { PageListSkeleton } from "@/components/ui/Skeleton";
import { FleetClient } from "./FleetClient";

export default function FleetPage() {
    return (
        <Suspense fallback={<PageListSkeleton />}>
            <FleetClient />
        </Suspense>
    );
}
