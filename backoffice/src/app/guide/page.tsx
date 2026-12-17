import { Suspense } from "react";
import type { Metadata } from "next";
import { GuidePageSkeleton, GuideWorkspace } from "@/components/guide";

export const metadata: Metadata = {
    title: "Operations Guide",
};

export default function GuidePage() {
    return (
        <Suspense fallback={<GuidePageSkeleton />}>
            <GuideWorkspace />
        </Suspense>
    );
}
