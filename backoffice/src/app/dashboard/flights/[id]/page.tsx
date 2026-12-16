import type { Metadata } from "next";
import { Suspense } from "react";
import { PageEditorSkeleton } from "@/components/ui/Skeleton";
import { FlightDetailClient } from "./FlightDetailClient";

export const metadata: Metadata = {
    title: "Flight Details",
};

export default function EditFlightPage() {
    return (
        <Suspense fallback={<PageEditorSkeleton />}>
            <FlightDetailClient />
        </Suspense>
    );
}
