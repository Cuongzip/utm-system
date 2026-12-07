"use client";

import { useTranslations } from "next-intl";
import { Radio } from "lucide-react";
import { MapCameraButton, MapLayerToggle } from "@/components/map";
import { StatusBadge } from "@/components/ui";

interface ReplayMapToolbarProps {
    followUav: boolean;
    onToggleFollowUav: () => void;
    filterAirspace: boolean;
    onToggleAirspace: () => void;
    filterHubs: boolean;
    onToggleHubs: () => void;
}

export function ReplayMapToolbar({
    followUav,
    onToggleFollowUav,
    filterAirspace,
    onToggleAirspace,
    filterHubs,
    onToggleHubs,
}: ReplayMapToolbarProps) {
    const td = useTranslations("flights.deck");
    const tCtrl = useTranslations("controlCenter");

    return (
        <div className="px-3.5 py-2 flex flex-wrap items-center justify-between gap-2 border-b border-[var(--color-border-default)] bg-white z-10">
            <div className="flex items-center gap-2">
                <StatusBadge status="standby" label={td("replayBadge")} />
                <MapCameraButton
                    icon={Radio}
                    label={td("followUav")}
                    active={followUav}
                    onClick={onToggleFollowUav}
                />
            </div>

            <div className="flex flex-wrap items-center gap-1.5">
                <MapLayerToggle
                    tone="airspace"
                    label={tCtrl("layerAirspace")}
                    active={filterAirspace}
                    onToggle={onToggleAirspace}
                />
                <MapLayerToggle
                    tone="hubs"
                    label={tCtrl("layerHubs")}
                    active={filterHubs}
                    onToggle={onToggleHubs}
                />
            </div>
        </div>
    );
}
