import { Suspense } from "react";
import { PageListSkeleton } from "@/components/ui/Skeleton";
import { OrganizationsClient } from "./OrganizationsClient";

export default function OrganizationsPage() {
    return (
        <Suspense fallback={<PageListSkeleton />}>
            <OrganizationsClient />
        </Suspense>
    );
}
