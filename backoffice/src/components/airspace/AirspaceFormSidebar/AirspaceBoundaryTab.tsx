import { useState } from "react";
import { useTranslations } from "next-intl";
import { Circle, Pentagon, Trash2, MapPin } from "lucide-react";
import { cn } from "@/lib";
import { formatCoordinates } from "@/utils";
import { FormInput } from "@/components/ui";
import { GEOMETRY_MODE, type GeometryMode, type GeoPoint } from "../useAirspaceGeometry";

interface AirspaceBoundaryTabProps {
    readOnly?: boolean;
    geometryMode: GeometryMode;
    onGeometryModeChange: (mode: GeometryMode) => void;
    center: GeoPoint;
    onCenterChange: (lat: number, lng: number) => void;
    radiusMeters: number;
    onRadiusChange: (val: number) => void;
    polygonPoints: GeoPoint[];
    onRemovePolygonPoint: (index: number) => void;
    onClearPolygonPoints: () => void;
    fieldErrors: Record<string, string>;
}

export function AirspaceBoundaryTab({
    readOnly = false,
    geometryMode,
    onGeometryModeChange,
    center,
    onCenterChange,
    radiusMeters,
    onRadiusChange,
    polygonPoints,
    onRemovePolygonPoint,
    onClearPolygonPoints,
    fieldErrors = {},
}: AirspaceBoundaryTabProps) {
    const t = useTranslations("airspace");
    const [prevCenter, setPrevCenter] = useState(center);
    const [latStr, setLatStr] = useState(() => String(center.lat ?? ""));
    const [lngStr, setLngStr] = useState(() => String(center.lng ?? ""));

    if (center.lat !== prevCenter.lat || center.lng !== prevCenter.lng) {
        setPrevCenter(center);
        if (parseFloat(latStr) !== center.lat) {
            setLatStr(String(center.lat ?? ""));
        }
        if (parseFloat(lngStr) !== center.lng) {
            setLngStr(String(center.lng ?? ""));
        }
    }

    const handleLatChange = (e: React.ChangeEvent<HTMLInputElement>) => {
        const val = e.target.value;
        setLatStr(val);
        const parsed = parseFloat(val);
        if (!isNaN(parsed) && isFinite(parsed)) {
            onCenterChange(parsed, center.lng);
        }
    };

    const handleLngChange = (e: React.ChangeEvent<HTMLInputElement>) => {
        const val = e.target.value;
        setLngStr(val);
        const parsed = parseFloat(val);
        if (!isNaN(parsed) && isFinite(parsed)) {
            onCenterChange(center.lat, parsed);
        }
    };

    const handleLatBlur = () => {
        const parsed = parseFloat(latStr);
        if (isNaN(parsed) || !isFinite(parsed) || latStr.trim() === "") {
            setLatStr(String(center.lat ?? ""));
        }
    };

    const handleLngBlur = () => {
        const parsed = parseFloat(lngStr);
        if (isNaN(parsed) || !isFinite(parsed) || lngStr.trim() === "") {
            setLngStr(String(center.lng ?? ""));
        }
    };

    return (
        <div className="space-y-4">
            <div className="form-group">
                <label className="form-label">{t("boundary.methodLabel")}</label>
                <div className="flex items-center gap-0.5 chamfer-border-xs [--chamfer-bg:var(--color-surface-card)] p-0.5">
                    <button
                        type="button"
                        disabled={readOnly}
                        onClick={() => onGeometryModeChange(GEOMETRY_MODE.RADIUS)}
                        className={cn(
                            "flex-1 inline-flex items-center justify-center gap-1.5 py-1.5 text-xs font-semibold chamfer-xs transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]",
                            readOnly ? "cursor-not-allowed opacity-70" : "cursor-pointer",
                            geometryMode === GEOMETRY_MODE.RADIUS
                                ? "bg-[var(--color-accent)] text-white"
                                : "text-[var(--color-text-secondary)] hover:bg-[var(--color-surface-panel)]"
                        )}
                    >
                        <Circle className="w-3.5 h-3.5" />
                        <span>{t("boundary.radiusCircle")}</span>
                    </button>

                    <button
                        type="button"
                        disabled={readOnly}
                        onClick={() => onGeometryModeChange(GEOMETRY_MODE.POLYGON)}
                        className={cn(
                            "flex-1 inline-flex items-center justify-center gap-1.5 py-1.5 text-xs font-semibold chamfer-xs transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]",
                            readOnly ? "cursor-not-allowed opacity-70" : "cursor-pointer",
                            geometryMode === GEOMETRY_MODE.POLYGON
                                ? "bg-[var(--color-accent)] text-white"
                                : "text-[var(--color-text-secondary)] hover:bg-[var(--color-surface-panel)]"
                        )}
                    >
                        <Pentagon className="w-3.5 h-3.5" />
                        <span>{t("boundary.polygonDraw")}</span>
                    </button>
                </div>
            </div>

            {(fieldErrors.geometry || fieldErrors["geometry.coordinates"]) && (
                <div
                    role="alert"
                    className="-mx-5 px-5 py-2.5 border-y border-[var(--color-border-subtle)] text-[var(--color-status-alert-text)] text-xs font-sans flex items-center gap-2"
                >
                    <span
                        className="w-1.5 h-1.5 rounded-full bg-[#DC2626] shrink-0"
                        aria-hidden="true"
                    />
                    <span>{fieldErrors.geometry || fieldErrors["geometry.coordinates"]}</span>
                </div>
            )}

            {geometryMode === GEOMETRY_MODE.RADIUS ? (
                <div className="space-y-4">
                    <p className="text-xs text-[var(--color-text-secondary)] flex items-center gap-1.5">
                        <MapPin className="w-3.5 h-3.5 text-slate-500 shrink-0" />
                        <span>{t("boundary.clickCenterHint")}</span>
                    </p>

                    <div className="form-row-2">
                        <FormInput
                            id="center-lat"
                            label={t("boundary.centerLat")}
                            type="text"
                            inputMode="decimal"
                            disabled={readOnly}
                            value={latStr}
                            onChange={handleLatChange}
                            onBlur={handleLatBlur}
                            placeholder="10.7769"
                            className="font-mono text-xs"
                        />
                        <FormInput
                            id="center-lng"
                            label={t("boundary.centerLng")}
                            type="text"
                            inputMode="decimal"
                            disabled={readOnly}
                            value={lngStr}
                            onChange={handleLngChange}
                            onBlur={handleLngBlur}
                            placeholder="106.7009"
                            className="font-mono text-xs"
                        />
                    </div>

                    <div className="form-group">
                        <div className="flex justify-between items-center">
                            <label className="form-label text-xs">{t("boundary.radius")}</label>
                            <span className="font-mono text-xs font-bold text-[var(--color-text-primary)]">
                                {radiusMeters} m
                            </span>
                        </div>
                        <input
                            type="range"
                            min="100"
                            max="10000"
                            step="50"
                            disabled={readOnly}
                            value={radiusMeters}
                            onChange={(e) => onRadiusChange(Number(e.target.value))}
                            className={cn(
                                "w-full accent-slate-700",
                                readOnly ? "cursor-not-allowed opacity-60" : "cursor-pointer"
                            )}
                        />
                    </div>
                </div>
            ) : (
                <div className="space-y-4">
                    {!readOnly && (
                        <div className="flex items-center justify-between text-xs text-[var(--color-text-secondary)]">
                            <span>{t("boundary.clickPolygonHint")}</span>
                            {polygonPoints.length > 0 && (
                                <button
                                    type="button"
                                    onClick={onClearPolygonPoints}
                                    className="text-[var(--color-status-alert-text)] hover:text-[var(--color-danger-hover)] text-xs font-medium cursor-pointer"
                                >
                                    {t("boundary.clearAll")}
                                </button>
                            )}
                        </div>
                    )}

                    <div className="space-y-2">
                        <div className="flex items-center justify-between">
                            <span className="text-xs font-bold text-[var(--color-text-primary)]">
                                {t("boundary.verticesCount", { count: polygonPoints.length })}
                            </span>
                            {polygonPoints.length < 3 && (
                                <span className="text-xs text-amber-600 font-mono">
                                    {t("boundary.needMore", { count: 3 - polygonPoints.length })}
                                </span>
                            )}
                        </div>

                        {polygonPoints.length === 0 ? (
                            <div className="text-xs text-[var(--color-text-muted)] py-6 text-center border border-dashed border-[var(--color-border-default)] rounded bg-[var(--color-surface-card)]/50">
                                {t("boundary.noPointsHint")}
                            </div>
                        ) : (
                            <div className="max-h-[220px] overflow-y-auto utm-scroll space-y-1.5 pr-1">
                                {polygonPoints.map((pt, idx) => (
                                    <div
                                        key={idx}
                                        className="flex items-center justify-between px-3 py-2 bg-[var(--color-surface-card)] border border-[var(--color-border-default)] rounded text-xs"
                                    >
                                        <span className="font-mono font-semibold text-[var(--color-text-muted)] w-8">
                                            #{idx + 1}
                                        </span>
                                        <span className="font-mono text-[var(--color-text-primary)]">
                                            {formatCoordinates(
                                                { latitude: pt.lat, longitude: pt.lng },
                                                6
                                            )}
                                        </span>
                                        {!readOnly && (
                                            <button
                                                type="button"
                                                onClick={() => onRemovePolygonPoint(idx)}
                                                title={t("boundary.deleteVertex")}
                                                aria-label={t("boundary.deleteVertex")}
                                                className="text-[var(--color-text-muted)] hover:text-red-600 p-1 cursor-pointer transition-colors"
                                            >
                                                <Trash2 className="w-3.5 h-3.5" />
                                            </button>
                                        )}
                                    </div>
                                ))}
                            </div>
                        )}
                    </div>
                </div>
            )}
        </div>
    );
}
