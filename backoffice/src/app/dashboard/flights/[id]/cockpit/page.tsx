import type { Metadata } from "next";
import { Suspense } from "react";
import { PageEditorSkeleton } from "@/components/ui/Skeleton";
import { FlightCockpitClient } from "./FlightCockpitClient";

export const metadata: Metadata = {
    title: "Flight Cockpit",
};

export default function FlightCockpitPage() {
    return (
        <Suspense fallback={<PageEditorSkeleton />}>
            <FlightCockpitClient />
        </Suspense>
    );
}
