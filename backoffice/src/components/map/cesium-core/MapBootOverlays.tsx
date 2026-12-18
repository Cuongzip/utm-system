import { useTranslations } from "next-intl";

interface MapBootOverlaysProps {
    isLoaded: boolean;
    mapError: string | null;
    onRetry: () => void;
}

export function MapBootOverlays({ isLoaded, mapError, onRetry }: MapBootOverlaysProps) {
    const t = useTranslations("map");

    return (
        <>
            {!isLoaded && !mapError && (
                <div
                    role="status"
                    aria-busy="true"
                    aria-label={t("loadingMap")}
                    className="absolute inset-0 z-30 bg-slate-900/95 p-4 flex flex-col justify-between overflow-hidden"
                >
                    <div className="flex items-center justify-between">
                        <div className="h-7 w-20 rounded bg-slate-800 animate-pulse" />
                        <div className="flex items-center gap-2">
                            <div className="h-7 w-24 rounded bg-slate-800 animate-pulse" />
                            <div className="h-7 w-7 rounded bg-slate-800 animate-pulse" />
                        </div>
                    </div>
                    <div className="flex-1 my-4 rounded border border-slate-800/80 bg-slate-800/40 animate-pulse" />
                    <div className="flex items-center justify-between">
                        <div className="h-5 w-32 rounded bg-slate-800 animate-pulse" />
                        <div className="h-5 w-24 rounded bg-slate-800 animate-pulse" />
                    </div>
                    <span className="sr-only">{t("loadingMap")}</span>
                </div>
            )}

            {mapError && (
                <div className="absolute inset-0 z-[var(--z-map-hud-active)] flex flex-col items-center justify-center gap-3 bg-[#1E293B]/95 px-4 text-center">
                    <span className="text-sm font-mono font-semibold text-red-300">{mapError}</span>
                    <button
                        type="button"
                        onClick={onRetry}
                        className="min-h-11 lg:min-h-0 lg:h-8 px-3.5 chamfer-border-xs [--chamfer-border:rgba(148,163,184,0.7)] [--chamfer-bg:#334155] hover:[--chamfer-bg:#475569] text-xs font-mono font-semibold text-slate-100 transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-slate-300"
                    >
                        {t("retryMap")}
                    </button>
                </div>
            )}
        </>
    );
}
