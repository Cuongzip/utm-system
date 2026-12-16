import { Suspense } from "react";
import { PageListSkeleton } from "@/components/ui/Skeleton";
import { DronesClient } from "./DronesClient";

export default function DronesPage() {
    return (
        <Suspense fallback={<PageListSkeleton />}>
            <DronesClient />
        </Suspense>
    );
}
