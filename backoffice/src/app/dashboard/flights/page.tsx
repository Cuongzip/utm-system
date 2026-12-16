import { Suspense } from "react";
import { PageListSkeleton } from "@/components/ui/Skeleton";
import { FlightsClient } from "./FlightsClient";

export default function FlightsPage() {
    return (
        <Suspense fallback={<PageListSkeleton />}>
            <FlightsClient />
        </Suspense>
    );
}
