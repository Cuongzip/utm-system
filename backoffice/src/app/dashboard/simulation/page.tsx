import { Suspense } from "react";
import { PageListSkeleton } from "@/components/ui/Skeleton";
import { SimulationClient } from "./SimulationClient";

export default function SimulationPage() {
    return (
        <Suspense fallback={<PageListSkeleton />}>
            <SimulationClient />
        </Suspense>
    );
}
