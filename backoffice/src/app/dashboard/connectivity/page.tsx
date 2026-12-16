import { Suspense } from "react";
import { PageListSkeleton } from "@/components/ui/Skeleton";
import { ConnectivityClient } from "./ConnectivityClient";

export default function ConnectivityPage() {
    return (
        <Suspense fallback={<PageListSkeleton />}>
            <ConnectivityClient />
        </Suspense>
    );
}
