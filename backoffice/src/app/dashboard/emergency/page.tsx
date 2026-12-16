import { Suspense } from "react";
import { PageListSkeleton } from "@/components/ui/Skeleton";
import { EmergencyClient } from "./EmergencyClient";

export default function EmergencyResponsePage() {
    return (
        <Suspense fallback={<PageListSkeleton />}>
            <EmergencyClient />
        </Suspense>
    );
}
