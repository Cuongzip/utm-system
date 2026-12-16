import { Suspense } from "react";
import { PageEditorSkeleton } from "@/components/ui/Skeleton";
import { NewFlightClient } from "./NewFlightClient";

export default function NewFlightPage() {
    return (
        <Suspense fallback={<PageEditorSkeleton />}>
            <NewFlightClient />
        </Suspense>
    );
}
