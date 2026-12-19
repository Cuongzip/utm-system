import { Suspense, type ReactNode } from "react";
import { GuideDocsShell, GuidePageSkeleton } from "@/components/guide";

export default function GuideLayout({ children }: { children: ReactNode }) {
    return (
        <Suspense fallback={<GuidePageSkeleton />}>
            <GuideDocsShell>{children}</GuideDocsShell>
        </Suspense>
    );
}
