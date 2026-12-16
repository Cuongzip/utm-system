import { Suspense } from "react";
import { PageListSkeleton } from "@/components/ui/Skeleton";
import { MissionsClient } from "./MissionsClient";

export default function MissionsPage() {
    return (
        <Suspense fallback={<PageListSkeleton />}>
            <MissionsClient />
        </Suspense>
    );
}
