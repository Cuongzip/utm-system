import { Skeleton } from "@/components/ui/Skeleton";

export function GuidePageSkeleton() {
    return (
        <div
            role="status"
            aria-busy="true"
            aria-label="Loading operations guide"
            className="min-h-screen flex flex-col bg-[var(--color-surface-panel)]"
        >
            <div className="h-14 px-4 sm:px-6 bg-[var(--color-surface-panel)] border-b border-[var(--color-border-default)] flex items-center justify-between">
                <Skeleton className="h-7 w-44" />
                <div className="flex items-center gap-2">
                    <Skeleton className="h-8 w-20" />
                    <Skeleton className="h-8 w-28" />
                </div>
            </div>

            <div className="flex-1 max-w-[1440px] w-full mx-auto lg:flex lg:items-start">
                <div className="hidden lg:block w-[256px] shrink-0 border-r border-[var(--color-border-default)] p-4 space-y-4">
                    {Array.from({ length: 5 }).map((_, groupIdx) => (
                        <div key={groupIdx} className="space-y-2 pt-2">
                            <Skeleton className="h-4 w-36" />
                            <div className="pl-3 space-y-1.5">
                                <Skeleton className="h-3.5 w-32" />
                                <Skeleton className="h-3.5 w-28" />
                            </div>
                        </div>
                    ))}
                </div>

                <div className="flex-1 min-w-0 px-4 sm:px-8 lg:px-12 py-8">
                    <div className="max-w-[740px] mx-auto space-y-6">
                        <div className="space-y-3 pb-6 border-b border-[var(--color-border-default)]">
                            <div className="flex items-center justify-between gap-4">
                                <Skeleton className="h-9 w-64" />
                                <Skeleton className="h-8 w-8" />
                            </div>
                            <Skeleton className="h-4 w-full" />
                            <Skeleton className="h-4 w-4/5" />
                        </div>

                        {Array.from({ length: 3 }).map((_, idx) => (
                            <div key={idx} className="space-y-3 pt-4">
                                <Skeleton className="h-6 w-52" />
                                <Skeleton className="h-4 w-full" />
                                <Skeleton className="h-4 w-11/12" />
                                <Skeleton className="h-24 w-full" />
                            </div>
                        ))}
                    </div>
                </div>

                <div className="hidden xl:block w-[224px] shrink-0 py-8 pr-6 space-y-3">
                    <Skeleton className="h-4 w-24" />
                    <div className="border-l border-[var(--color-border-default)] pl-3.5 space-y-2">
                        {Array.from({ length: 5 }).map((_, idx) => (
                            <Skeleton key={idx} className="h-3.5 w-32" />
                        ))}
                    </div>
                </div>
            </div>
            <span className="sr-only">Loading operations guide...</span>
        </div>
    );
}
