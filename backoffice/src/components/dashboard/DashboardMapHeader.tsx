import { useTranslations } from "next-intl";
import { MapLayerToggle } from "@/components/map";

interface DashboardMapHeaderProps {
    activeFlightsCount: number;
    adsbCount?: number;
    filterTraffic: boolean;
    filterAirspace: boolean;
    filterHubs: boolean;
    filterAdsb: boolean;
    foresightOpen: boolean;
    onToggleTraffic: () => void;
    onToggleAirspace: () => void;
    onToggleHubs: () => void;
    onToggleAdsb: () => void;
    onToggleForesight: () => void;
}

export function DashboardMapHeader({
    activeFlightsCount,
    adsbCount,
    filterTraffic,
    filterAirspace,
    filterHubs,
    filterAdsb,
    foresightOpen,
    onToggleTraffic,
    onToggleAirspace,
    onToggleHubs,
    onToggleAdsb,
    onToggleForesight,
}: DashboardMapHeaderProps) {
    const t = useTranslations("dashboard");
    const tc = useTranslations("controlCenter");

    return (
        <div className="px-4 py-2.5 flex flex-wrap items-center justify-between gap-3 border-b border-[var(--color-border-subtle)] bg-[var(--color-surface-panel)] z-10">
            <h2 className="text-xs font-sans font-bold tracking-wide text-[var(--color-text-primary)] uppercase">
                {t("tacticalMapTitle")}
            </h2>

            <div className="flex items-center gap-1.5 overflow-x-auto max-w-full flex-nowrap utm-scroll pb-0.5">
                <MapLayerToggle
                    tone="traffic"
                    label={t("liveTrafficCount", { count: activeFlightsCount })}
                    active={filterTraffic}
                    onToggle={onToggleTraffic}
                />
                <MapLayerToggle
                    tone="airspace"
                    label={tc("layerAirspace")}
                    active={filterAirspace}
                    onToggle={onToggleAirspace}
                />
                <MapLayerToggle
                    tone="hubs"
                    label={tc("layerHubs")}
                    active={filterHubs}
                    onToggle={onToggleHubs}
                />
                <MapLayerToggle
                    tone="adsb"
                    label={tc("layerAdsb")}
                    count={filterAdsb ? adsbCount : undefined}
                    active={filterAdsb}
                    onToggle={onToggleAdsb}
                />
                <MapLayerToggle
                    tone="foresight"
                    label={t("foresightBtn")}
                    active={foresightOpen}
                    onToggle={onToggleForesight}
                />
            </div>
        </div>
    );
}
