import type { Metadata } from "next";
import { Suspense } from "react";
import { PageEditorSkeleton } from "@/components/ui/Skeleton";
import { ControlCenterClient } from "./ControlCenterClient";

export const metadata: Metadata = {
    title: "Control Center",
};

export default function ControlCenterPage() {
    return (
        <Suspense fallback={<PageEditorSkeleton />}>
            <ControlCenterClient />
        </Suspense>
    );
}
