import { Suspense } from "react";
import { PageListSkeleton } from "@/components/ui/Skeleton";
import { DashboardClient } from "./DashboardClient";

export default function DashboardPage() {
    return (
        <Suspense fallback={<PageListSkeleton />}>
            <DashboardClient />
        </Suspense>
    );
}
