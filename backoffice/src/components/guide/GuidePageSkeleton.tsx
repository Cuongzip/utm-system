import { Skeleton } from "@/components/ui/Skeleton";

export function GuidePageSkeleton() {
    return (
        <div
            role="status"
            aria-busy="true"
            aria-label="Loading operations guide"
            className="min-h-screen flex flex-col bg-[var(--color-surface-base)]"
        >
            <div className="h-14 px-4 sm:px-6 lg:px-8 bg-white border-b border-[var(--color-border-default)] flex items-center justify-between">
                <Skeleton className="h-7 w-44" />
                <div className="flex items-center gap-2">
                    <Skeleton className="h-8 w-20" />
                    <Skeleton className="h-8 w-28" />
                </div>
            </div>

            <div className="max-w-7xl w-full mx-auto px-4 sm:px-6 lg:px-8 py-6 sm:py-8 space-y-6">
                <div className="space-y-2">
                    <Skeleton className="h-8 w-72" />
                    <Skeleton className="h-4 w-full max-w-2xl" />
                </div>

                <div className="flex gap-4 border-b border-[var(--color-border-default)] pb-2">
                    {Array.from({ length: 4 }).map((_, idx) => (
                        <Skeleton key={idx} className="h-7 w-36" />
                    ))}
                </div>

                <div className="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-4">
                    {Array.from({ length: 6 }).map((_, idx) => (
                        <div
                            key={idx}
                            className="rounded-md border border-[var(--color-border-default)] bg-[var(--color-surface-panel)] p-5 space-y-3"
                        >
                            <Skeleton className="h-5 w-24" />
                            <Skeleton className="h-4 w-full" />
                            <Skeleton className="h-4 w-5/6" />
                            <Skeleton className="h-8 w-36" />
                        </div>
                    ))}
                </div>
            </div>
            <span className="sr-only">Loading operations guide...</span>
        </div>
    );
}
