import { Suspense } from "react";
import { PageListSkeleton } from "@/components/ui/Skeleton";
import { WeatherClient } from "./WeatherClient";

export default function WeatherPage() {
    return (
        <Suspense fallback={<PageListSkeleton />}>
            <WeatherClient />
        </Suspense>
    );
}
