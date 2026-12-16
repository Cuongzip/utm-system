import { Suspense } from "react";
import { PageListSkeleton } from "@/components/ui/Skeleton";
import { DeveloperClient } from "./DeveloperClient";

export default function DeveloperPage() {
    return (
        <Suspense fallback={<PageListSkeleton />}>
            <DeveloperClient />
        </Suspense>
    );
}
