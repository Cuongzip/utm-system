import { useEffect, useRef, type KeyboardEvent, type RefObject } from "react";
import { useTranslations } from "next-intl";
import { Check, Layers } from "lucide-react";
import { cn } from "@/lib";
import type { ImageryType } from "./types";
import { BASEMAP_OPTIONS } from "./useTacticalMapSettings";

interface TacticalBasemapMenuProps {
    containerRef: RefObject<HTMLDivElement | null>;
    isOpen: boolean;
    onToggleOpen: () => void;
    onClose: () => void;
    imageryType: ImageryType;
    onSelectLayer: (layer: ImageryType) => void;
    mapMode: "globe" | "2d";
    hasIonToken: boolean;
    enable3DBuildings: boolean;
    enable3DTerrain: boolean;
    onToggle3DSetting: (storageKey: string, eventName: string, nextValue: boolean) => void;
}

export function TacticalBasemapMenu({
    containerRef,
    isOpen,
    onToggleOpen,
    onClose,
    imageryType,
    onSelectLayer,
    mapMode,
    hasIonToken,
    enable3DBuildings,
    enable3DTerrain,
    onToggle3DSetting,
}: TacticalBasemapMenuProps) {
    const t = useTranslations("map");
    const menuRef = useRef<HTMLDivElement>(null);

    useEffect(() => {
        if (!isOpen) return;
        requestAnimationFrame(() => {
            const firstItem = menuRef.current?.querySelector<HTMLButtonElement>(
                '[role="menuitemradio"], [role="menuitemcheckbox"]'
            );
            firstItem?.focus();
        });
    }, [isOpen]);

    const handleMenuKeyDown = (e: KeyboardEvent<HTMLDivElement>) => {
        const items = Array.from(
            menuRef.current?.querySelectorAll<HTMLButtonElement>(
                '[role="menuitemradio"], [role="menuitemcheckbox"]'
            ) ?? []
        );
        if (items.length === 0) return;
        const currentIdx = items.indexOf(document.activeElement as HTMLButtonElement);
        if (e.key === "ArrowDown") {
            e.preventDefault();
            items[(currentIdx + 1) % items.length]?.focus();
        } else if (e.key === "ArrowUp") {
            e.preventDefault();
            items[(currentIdx - 1 + items.length) % items.length]?.focus();
        } else if (e.key === "Home") {
            e.preventDefault();
            items[0]?.focus();
        } else if (e.key === "End") {
            e.preventDefault();
            items[items.length - 1]?.focus();
        }
    };

    return (
        <div className="relative pointer-events-auto" ref={containerRef}>
            <button
                type="button"
                onClick={onToggleOpen}
                aria-label={t("basemapLayers")}
                aria-expanded={isOpen}
                aria-haspopup="menu"
                className={`min-h-11 min-w-11 lg:min-h-0 lg:min-w-0 lg:h-8 lg:w-8 inline-flex items-center justify-center chamfer-border-xs text-xs font-mono transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-slate-300 shadow-sm ${
                    isOpen
                        ? "[--chamfer-bg:var(--color-accent)] [--chamfer-border:rgba(148,163,184,0.85)] text-white"
                        : "[--chamfer-bg:rgba(30,41,59,0.95)] hover:[--chamfer-bg:#334155] [--chamfer-border:rgba(100,116,139,0.75)] text-slate-200 hover:text-white"
                }`}
                title={t("basemapLayers")}
            >
                <Layers className="h-3.5 w-3.5" aria-hidden="true" />
            </button>

            {isOpen && (
                <div
                    ref={menuRef}
                    role="menu"
                    onKeyDown={handleMenuKeyDown}
                    aria-label={t("basemapOptionsAria")}
                    className="absolute right-0 top-full mt-1.5 w-52 rounded-md border border-slate-500/80 bg-[#1E293B]/96 p-1 text-slate-200 shadow-xl z-[var(--z-map-panel)] text-xs font-sans"
                >
                    <div className="px-2.5 py-1 text-[10px] font-sans font-bold uppercase tracking-wider text-slate-300 border-b border-slate-700 mb-0.5">
                        {t("basemap")}
                    </div>
                    {BASEMAP_OPTIONS.map((layer) => {
                        const isSelected = imageryType === layer.id;
                        return (
                            <button
                                key={layer.id}
                                type="button"
                                role="menuitemradio"
                                aria-checked={isSelected}
                                onClick={() => {
                                    onSelectLayer(layer.id);
                                    onClose();
                                }}
                                className={`w-full text-left rounded-[4px] min-h-11 lg:min-h-0 py-2.5 lg:py-1.5 px-2 flex items-center justify-between gap-2 transition-colors focus-visible:bg-[var(--color-accent-hover)] focus-visible:text-white focus-visible:outline-none cursor-pointer ${
                                    isSelected
                                        ? "bg-[var(--color-accent)] text-white font-semibold"
                                        : "text-slate-300 hover:bg-[var(--color-accent-hover)] hover:text-white"
                                }`}
                            >
                                <span className="flex items-center gap-2 min-w-0">
                                    <span
                                        aria-hidden="true"
                                        className={cn(
                                            "h-3.5 w-3.5 rounded-[3px] shrink-0",
                                            layer.swatchClass
                                        )}
                                    />
                                    <span className="truncate">{t(`basemaps.${layer.id}`)}</span>
                                </span>
                                {isSelected && (
                                    <Check
                                        className="h-3.5 w-3.5 text-slate-100 stroke-[2.5] shrink-0"
                                        aria-hidden="true"
                                    />
                                )}
                            </button>
                        );
                    })}

                    {mapMode === "globe" && hasIonToken && (
                        <div className="mt-1 pt-1 border-t border-slate-700">
                            <div className="px-2.5 py-1 text-[10px] font-sans font-bold uppercase tracking-wider text-slate-300">
                                {t("env3d")}
                            </div>
                            <button
                                type="button"
                                role="menuitemcheckbox"
                                aria-checked={enable3DBuildings}
                                onClick={() =>
                                    onToggle3DSetting(
                                        "utm_map_3d_buildings",
                                        "utm_map_3d_buildings_change",
                                        !enable3DBuildings
                                    )
                                }
                                className={`relative w-full text-left rounded-[4px] min-h-11 lg:min-h-0 py-2.5 lg:py-1.5 pl-7 pr-2.5 flex items-center justify-between transition-colors focus-visible:bg-[var(--color-accent-hover)] focus-visible:text-white focus-visible:outline-none cursor-pointer ${
                                    enable3DBuildings
                                        ? "text-white font-semibold hover:bg-[var(--color-accent-hover)]"
                                        : "text-slate-300 hover:bg-[var(--color-accent-hover)] hover:text-white"
                                }`}
                            >
                                <span className="absolute left-2 flex h-3.5 w-3.5 items-center justify-center">
                                    {enable3DBuildings && (
                                        <Check
                                            className="h-3.5 w-3.5 text-slate-100 stroke-[2.5]"
                                            aria-hidden="true"
                                        />
                                    )}
                                </span>
                                <span>{t("osmBuildings")}</span>
                            </button>
                            <button
                                type="button"
                                role="menuitemcheckbox"
                                aria-checked={enable3DTerrain}
                                onClick={() =>
                                    onToggle3DSetting(
                                        "utm_map_3d_terrain",
                                        "utm_map_3d_terrain_change",
                                        !enable3DTerrain
                                    )
                                }
                                className={`relative w-full text-left rounded-[4px] min-h-11 lg:min-h-0 py-2.5 lg:py-1.5 pl-7 pr-2.5 flex items-center justify-between transition-colors focus-visible:bg-[var(--color-accent-hover)] focus-visible:text-white focus-visible:outline-none cursor-pointer ${
                                    enable3DTerrain
                                        ? "text-white font-semibold hover:bg-[var(--color-accent-hover)]"
                                        : "text-slate-300 hover:bg-[var(--color-accent-hover)] hover:text-white"
                                }`}
                            >
                                <span className="absolute left-2 flex h-3.5 w-3.5 items-center justify-center">
                                    {enable3DTerrain && (
                                        <Check
                                            className="h-3.5 w-3.5 text-slate-100 stroke-[2.5]"
                                            aria-hidden="true"
                                        />
                                    )}
                                </span>
                                <span>{t("worldTerrain")}</span>
                            </button>
                        </div>
                    )}
                </div>
            )}
        </div>
    );
}
