import { memo, type ReactNode, useCallback, useEffect, useRef, useState } from "react";
import { useTranslations } from "next-intl";
import type { Viewer } from "cesium";
import { Globe, Map as MapIcon, Maximize2, Minimize2, RotateCcw } from "lucide-react";
import { ChamferCard } from "@/components/ui";
import { cn } from "@/lib";
import { BaseCesiumMap } from "./BaseCesiumMap";
import { TacticalBasemapMenu } from "./TacticalBasemapMenu";
import { TacticalCompassControls, TacticalMapStatusBar } from "./TacticalMapHud";
import type { ImageryType } from "./types";
import {
    BASEMAP_OPTIONS,
    getMapLayerSnapshot,
    getMapModeSnapshot,
    getServerMapModeSnapshot,
    subscribeMapLayer,
    subscribeMapMode,
    useTacticalMapSettings,
} from "./useTacticalMapSettings";

export {
    BASEMAP_OPTIONS,
    getMapLayerSnapshot,
    getMapModeSnapshot,
    getServerMapModeSnapshot,
    subscribeMapLayer,
    subscribeMapMode,
};

interface TacticalMapContainerProps {
    initialLayerType?: ImageryType;
    onEntityClick?: (entityId: string) => void;
    onMapClick?: (coords: { latitude: number; longitude: number }) => void;
    pickMode?: boolean;
    children?: ReactNode;
    inspector?: ReactNode;
    header?: ReactNode;
    footer?: ReactNode;
    overlay?: ReactNode;
    legendSlot?: ReactNode;
    statusSlot?: ReactNode;
    hideBottomHud?: boolean;
    frameless?: boolean;
    className?: string;
    onFullscreenChange?: (isFullscreen: boolean) => void;
    onResetView?: () => void;
    resetViewTitle?: string;
    resetViewDisabled?: boolean;
}

export const TacticalMapContainer = memo(function TacticalMapContainer({
    initialLayerType = "satellite-hybrid",
    onEntityClick,
    onMapClick,
    pickMode = false,
    children,
    inspector,
    header,
    footer,
    overlay,
    legendSlot,
    statusSlot,
    hideBottomHud = false,
    frameless = false,
    className,
    onFullscreenChange,
    onResetView,
    resetViewTitle,
    resetViewDisabled = false,
}: TacticalMapContainerProps) {
    const t = useTranslations("map");
    const {
        mapMode,
        imageryType,
        enable3DBuildings,
        enable3DTerrain,
        handleModeChange,
        handleLayerChange,
        handleToggle3DSetting,
    } = useTacticalMapSettings(initialLayerType);

    const [activeViewer, setActiveViewer] = useState<Viewer | null>(null);
    const [hasIonToken, setHasIonToken] = useState(false);
    const [isFullscreen, setIsFullscreen] = useState(false);
    const [isLayersOpen, setIsLayersOpen] = useState(false);
    const containerRef = useRef<HTMLDivElement>(null);
    const usingNativeFullscreenRef = useRef(false);
    const layersRef = useRef<HTMLDivElement>(null);

    const handleViewerReady = useCallback((v: Viewer | null, ionAvailable: boolean) => {
        setActiveViewer(v);
        setHasIonToken(ionAvailable);
    }, []);

    useEffect(() => {
        onFullscreenChange?.(isFullscreen);
    }, [isFullscreen, onFullscreenChange]);

    useEffect(() => {
        const handleFullscreenChange = () => {
            const activeEl = document.fullscreenElement;
            if (activeEl) {
                const isThisContainer = activeEl === containerRef.current;
                usingNativeFullscreenRef.current = isThisContainer;
                setIsFullscreen(isThisContainer);
            } else if (usingNativeFullscreenRef.current) {
                usingNativeFullscreenRef.current = false;
                setIsFullscreen(false);
            }
        };

        document.addEventListener("fullscreenchange", handleFullscreenChange);
        return () => {
            document.removeEventListener("fullscreenchange", handleFullscreenChange);
        };
    }, []);

    useEffect(() => {
        if (!activeViewer || activeViewer.isDestroyed()) return;

        const syncViewerSize = () => {
            if (!activeViewer.isDestroyed()) {
                activeViewer.resize();
                activeViewer.scene.requestRender();
            }
        };

        let innerRafId: number | null = null;
        const rafId = requestAnimationFrame(() => {
            syncViewerSize();
            innerRafId = requestAnimationFrame(syncViewerSize);
        });
        const timeoutId = window.setTimeout(syncViewerSize, 120);

        return () => {
            cancelAnimationFrame(rafId);
            if (innerRafId !== null) {
                cancelAnimationFrame(innerRafId);
            }
            window.clearTimeout(timeoutId);
        };
    }, [activeViewer, isFullscreen]);

    const handleToggleFullscreen = useCallback(async () => {
        const target = containerRef.current;
        if (!target) return;

        if (isFullscreen) {
            if (
                document.fullscreenElement === target &&
                typeof document.exitFullscreen === "function"
            ) {
                try {
                    await document.exitFullscreen();
                    return;
                } catch {
                    // Fall back to resetting local state if exitFullscreen fails
                }
            }
            usingNativeFullscreenRef.current = false;
            setIsFullscreen(false);
            return;
        }

        if (typeof target.requestFullscreen === "function") {
            try {
                usingNativeFullscreenRef.current = true;
                await target.requestFullscreen();
                return;
            } catch {
                usingNativeFullscreenRef.current = false;
            }
        }
        setIsFullscreen(true);
    }, [isFullscreen]);

    useEffect(() => {
        if (!isLayersOpen && !isFullscreen) return;
        const handleClickOutside = (e: MouseEvent) => {
            if (
                isLayersOpen &&
                layersRef.current &&
                !layersRef.current.contains(e.target as Node)
            ) {
                setIsLayersOpen(false);
            }
        };
        const handleKeyDown = (e: KeyboardEvent) => {
            if (e.key === "Escape") {
                if (isLayersOpen) {
                    setIsLayersOpen(false);
                } else if (isFullscreen && !document.fullscreenElement) {
                    usingNativeFullscreenRef.current = false;
                    setIsFullscreen(false);
                }
            }
        };
        document.addEventListener("mousedown", handleClickOutside);
        document.addEventListener("keydown", handleKeyDown);
        return () => {
            document.removeEventListener("mousedown", handleClickOutside);
            document.removeEventListener("keydown", handleKeyDown);
        };
    }, [isLayersOpen, isFullscreen]);

    const mapContentBody = (
        <div
            className={cn(
                "relative w-full h-full flex-1 flex flex-col overflow-hidden select-none min-h-0",
                frameless ? "bg-[var(--color-tactical-bg)]" : "bg-[#1E293B]"
            )}
        >
            {header && <div className="shrink-0 z-[var(--z-sticky-header)]">{header}</div>}

            <div className="@container relative flex-1 w-full min-h-0 overflow-hidden">
                {onResetView && (
                    <div className="absolute top-3.5 left-3.5 z-[var(--z-map-hud-active)] pointer-events-auto">
                        <button
                            type="button"
                            disabled={resetViewDisabled}
                            onClick={onResetView}
                            aria-label={resetViewTitle ?? t("resetView")}
                            title={resetViewTitle ?? t("resetView")}
                            className="min-h-11 min-w-11 lg:min-h-0 lg:min-w-0 lg:h-8 lg:w-8 inline-flex items-center justify-center chamfer-border-xs [--chamfer-border:rgba(100,116,139,0.75)] [--chamfer-bg:rgba(30,41,59,0.95)] hover:[--chamfer-bg:#334155] text-slate-200 hover:text-white focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-slate-300 transition-colors shadow-sm cursor-pointer disabled:opacity-45 disabled:cursor-not-allowed"
                        >
                            <RotateCcw className="h-3.5 w-3.5" aria-hidden="true" />
                        </button>
                    </div>
                )}

                <div
                    className={cn(
                        "absolute top-3.5 right-3.5 flex flex-wrap items-center justify-end gap-1.5 pointer-events-none max-w-[calc(100%-2rem)]",
                        isLayersOpen ? "z-[var(--z-map-panel)]" : "z-[var(--z-map-hud-active)]"
                    )}
                >
                    <div
                        role="group"
                        aria-label={t("viewModeAria")}
                        className="lg:h-8 flex items-center chamfer-border-xs [--chamfer-border:rgba(100,116,139,0.75)] [--chamfer-bg:rgba(30,41,59,0.95)] p-0.5 shadow-sm pointer-events-auto"
                    >
                        <button
                            type="button"
                            aria-pressed={mapMode === "globe"}
                            onClick={() => handleModeChange("globe")}
                            title={t("globe3dTitle")}
                            className={`min-h-11 min-w-11 lg:min-h-0 lg:min-w-0 lg:h-full inline-flex items-center justify-center gap-1 chamfer-xs px-2.5 text-[11px] font-semibold font-mono transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-slate-300 ${
                                mapMode === "globe"
                                    ? "bg-[var(--color-accent)] text-white"
                                    : "text-slate-300 hover:text-white"
                            }`}
                        >
                            <Globe className="h-3.5 w-3.5" aria-hidden="true" />
                            <span className="sr-only sm:not-sr-only">{t("mode3d")}</span>
                        </button>
                        <button
                            type="button"
                            aria-pressed={mapMode === "2d"}
                            onClick={() => handleModeChange("2d")}
                            title={t("flat2dTitle")}
                            className={`min-h-11 min-w-11 lg:min-h-0 lg:min-w-0 lg:h-full inline-flex items-center justify-center gap-1 chamfer-xs px-2.5 text-[11px] font-semibold font-mono transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-slate-300 ${
                                mapMode === "2d"
                                    ? "bg-[var(--color-accent)] text-white"
                                    : "text-slate-300 hover:text-white"
                            }`}
                        >
                            <MapIcon className="h-3.5 w-3.5" aria-hidden="true" />
                            <span className="sr-only sm:not-sr-only">{t("mode2d")}</span>
                        </button>
                    </div>

                    <TacticalCompassControls viewer={activeViewer} is3D={mapMode === "globe"} />

                    <TacticalBasemapMenu
                        containerRef={layersRef}
                        isOpen={isLayersOpen}
                        onToggleOpen={() => setIsLayersOpen((open) => !open)}
                        onClose={() => setIsLayersOpen(false)}
                        imageryType={imageryType}
                        onSelectLayer={handleLayerChange}
                        mapMode={mapMode}
                        hasIonToken={hasIonToken}
                        enable3DBuildings={enable3DBuildings}
                        enable3DTerrain={enable3DTerrain}
                        onToggle3DSetting={handleToggle3DSetting}
                    />

                    <button
                        type="button"
                        onClick={handleToggleFullscreen}
                        aria-label={isFullscreen ? t("exitFullscreen") : t("fullscreen")}
                        aria-pressed={isFullscreen}
                        className="min-h-11 min-w-11 lg:min-h-0 lg:min-w-0 lg:h-8 lg:w-8 inline-flex items-center justify-center chamfer-border-xs [--chamfer-border:rgba(100,116,139,0.75)] [--chamfer-bg:rgba(30,41,59,0.95)] hover:[--chamfer-bg:#334155] text-slate-200 hover:text-white focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-slate-300 transition-colors shadow-sm pointer-events-auto"
                        title={isFullscreen ? t("exitFullscreen") : t("fullscreen")}
                    >
                        {isFullscreen ? (
                            <Minimize2 className="h-3.5 w-3.5" aria-hidden="true" />
                        ) : (
                            <Maximize2 className="h-3.5 w-3.5" aria-hidden="true" />
                        )}
                    </button>
                </div>

                <BaseCesiumMap
                    mode={mapMode === "globe" ? "3d" : "2d"}
                    layerType={imageryType}
                    enable3DBuildings={enable3DBuildings}
                    enable3DTerrain={enable3DTerrain}
                    onViewerReady={handleViewerReady}
                    onEntityClick={onEntityClick}
                    onMapClick={onMapClick}
                    pickMode={pickMode}
                >
                    {children}
                </BaseCesiumMap>
                {!hideBottomHud && !inspector && (
                    <div className="absolute inset-x-2.5 sm:inset-x-3 bottom-2.5 sm:bottom-3 z-[var(--z-map-hud-base)] flex flex-wrap items-end justify-between gap-1.5 sm:gap-2 pointer-events-none">
                        {legendSlot ? (
                            <div className="flex flex-wrap items-center gap-x-2.5 gap-y-1 px-2.5 py-1 rounded-md bg-[#1E293B]/95 text-slate-100 border border-slate-500/75 text-[11px] font-sans font-medium shadow-md max-w-full pointer-events-auto">
                                {legendSlot}
                            </div>
                        ) : (
                            <span aria-hidden="true" />
                        )}
                        <TacticalMapStatusBar
                            viewer={activeViewer}
                            statusSlot={statusSlot}
                            hidden={false}
                            inline
                        />
                    </div>
                )}
                {inspector}
                {overlay}
            </div>

            {footer && <div className="shrink-0 z-[var(--z-sticky-header)]">{footer}</div>}
        </div>
    );

    if (frameless) {
        return (
            <div
                ref={containerRef}
                className={cn(
                    "w-full flex-1 flex flex-col min-h-0 overflow-hidden",
                    isFullscreen
                        ? "fixed inset-0 z-[var(--z-map-fullscreen)] h-screen w-screen bg-[var(--color-tactical-bg)]"
                        : cn("h-full", className)
                )}
            >
                {mapContentBody}
            </div>
        );
    }

    return (
        <ChamferCard
            ref={containerRef}
            size="lg"
            flat={isFullscreen}
            className={cn(
                "w-full transition-shadow",
                isFullscreen
                    ? "fixed inset-0 z-[var(--z-map-fullscreen)] h-screen w-screen rounded-none"
                    : cn("h-full min-h-[420px]", className)
            )}
        >
            {mapContentBody}
        </ChamferCard>
    );
});
