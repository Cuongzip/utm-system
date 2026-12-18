import { useState } from "react";
import { useLocale, useTranslations } from "next-intl";
import {
    CollapsibleFormSection,
    ReadoutGrid,
    StatusBadge,
    type ReadoutGridItem,
} from "@/components/ui";
import { translateStatusLabel, type AppLocale } from "@/i18n";
import { formatCoordinates, formatRemoteIdAccuracy } from "@/utils";
import {
    DRONE_PHYSICS_DEFAULTS,
    type Drone,
    type Flight,
    type FlightConformance,
    type TelemetryRecord,
} from "@/types";
import type { ReplayDebriefMetrics } from "./useFlightReplayDossierData";

interface ReplayPowerGnssCardsProps {
    flight: Flight;
    drone: Drone | null;
    conformance: FlightConformance | null | undefined;
    debriefMetrics: ReplayDebriefMetrics;
    activeRecord: TelemetryRecord | null;
}

export function ReplayPowerGnssCards({
    flight,
    drone,
    conformance,
    debriefMetrics,
    activeRecord,
}: ReplayPowerGnssCardsProps) {
    const td = useTranslations("flights.deck");
    const locale = useLocale() as AppLocale;
    const [diagnosticsOpen, setDiagnosticsOpen] = useState(true);

    const accuracySummary = formatRemoteIdAccuracy(
        activeRecord?.horizontalAccuracy,
        activeRecord?.verticalAccuracy,
        activeRecord?.speedAccuracy
    );
    const heightRefLabel = activeRecord?.heightReference
        ? (translateStatusLabel(activeRecord.heightReference, locale) ??
          activeRecord.heightReference)
        : null;
    const hasOperatorCoords =
        activeRecord?.operatorLocation?.latitude != null &&
        activeRecord?.operatorLocation?.longitude != null;

    const speedMs = activeRecord?.speed ?? null;
    const batteryPct = activeRecord?.batteryPercentage ?? null;
    const batteryVoltage = activeRecord?.batteryVoltage ?? null;
    const batteryTemp = activeRecord?.batteryTemperature ?? null;
    const powerDrawW =
        activeRecord?.batteryDischargeRate ??
        (speedMs != null && speedMs > 1
            ? (drone?.cruisePowerW ?? DRONE_PHYSICS_DEFAULTS.cruisePowerW)
            : null);

    const xteM = conformance?.crossTrackErrorM ?? 0;
    const corridorM = conformance?.corridorRadiusM ?? flight.corridorRadiusM ?? 15;
    const vertErrM = conformance?.verticalErrorM ?? 0;
    const vertBufM = conformance?.altitudeBufferM ?? flight.altitudeBufferM ?? 10;

    return (
        <CollapsibleFormSection
            title={td("onboardDiagnostics")}
            open={diagnosticsOpen}
            onToggle={() => setDiagnosticsOpen((prev) => !prev)}
            className="-mx-5 px-5 pt-4"
            contentClassName="mt-3.5 space-y-4 font-sans"
        >
            <div className="space-y-2.5">
                <h4 className="text-xs font-bold uppercase tracking-wider text-[var(--color-text-secondary)]">
                    {td("powerPropulsion")}
                </h4>
                <div className="flex items-center justify-between gap-2 py-1 text-xs">
                    <div>
                        <span className="text-[var(--color-text-muted)] block">{td("soc")}</span>
                        <span className="font-mono font-bold text-[var(--color-text-primary)] tabular-nums mt-1 block">
                            {batteryPct != null ? `${Math.round(batteryPct)}%` : "--"}
                        </span>
                    </div>
                    <div
                        className="h-7 w-px bg-[var(--color-border-subtle)] shrink-0"
                        aria-hidden="true"
                    />
                    <div>
                        <span className="text-[var(--color-text-muted)] block">
                            {td("voltage")}
                        </span>
                        <span className="font-mono font-bold text-[var(--color-text-primary)] tabular-nums mt-1 block">
                            {batteryVoltage != null ? `${batteryVoltage.toFixed(1)}V` : "--"}
                        </span>
                    </div>
                    <div
                        className="h-7 w-px bg-[var(--color-border-subtle)] shrink-0"
                        aria-hidden="true"
                    />
                    <div>
                        <span className="text-[var(--color-text-muted)] block">{td("temp")}</span>
                        <span className="font-mono font-bold text-[var(--color-text-primary)] tabular-nums mt-1 block">
                            {batteryTemp != null ? `${batteryTemp.toFixed(0)}°C` : "--"}
                        </span>
                    </div>
                    <div
                        className="h-7 w-px bg-[var(--color-border-subtle)] shrink-0"
                        aria-hidden="true"
                    />
                    <div className="text-right">
                        <span className="text-[var(--color-text-muted)] block">{td("load")}</span>
                        <span className="font-mono font-bold text-[var(--color-text-primary)] tabular-nums mt-1 block">
                            {powerDrawW != null ? `${Math.round(powerDrawW)}W` : "--"}
                        </span>
                    </div>
                </div>
            </div>

            <div className="pt-3.5 border-t border-[var(--color-border-subtle)] space-y-2.5">
                <h4 className="text-xs font-bold uppercase tracking-wider text-[var(--color-text-secondary)]">
                    {td("gnssSignalTitle")}
                </h4>
                <div className="flex items-center justify-between gap-2 py-1 text-xs">
                    <div>
                        <span className="text-[var(--color-text-muted)] block">RSSI</span>
                        <span className="font-mono font-bold text-[var(--color-text-primary)] tabular-nums mt-1 block">
                            {activeRecord?.signalStrength != null
                                ? `${Math.round(activeRecord.signalStrength)}%`
                                : "--"}
                        </span>
                    </div>
                    <div
                        className="h-7 w-px bg-[var(--color-border-subtle)] shrink-0"
                        aria-hidden="true"
                    />
                    <div>
                        <span className="text-[var(--color-text-muted)] block">GNSS</span>
                        <span className="font-mono font-bold text-[var(--color-text-primary)] tabular-nums mt-1 block">
                            {activeRecord?.gpsSatellites ?? "--"} sats
                        </span>
                    </div>
                    <div
                        className="h-7 w-px bg-[var(--color-border-subtle)] shrink-0"
                        aria-hidden="true"
                    />
                    <div className="text-right">
                        <span className="text-[var(--color-text-muted)] block">HDOP</span>
                        <span className="font-mono font-bold text-[var(--color-text-primary)] tabular-nums mt-1 block">
                            {activeRecord?.gpsHdop != null ? activeRecord.gpsHdop.toFixed(1) : "--"}
                        </span>
                    </div>
                </div>

                <ReadoutGrid
                    items={[
                        {
                            key: "peakAltSpeed",
                            label: td("debriefPeakAltSpeed"),
                            value: `${
                                debriefMetrics.peakAltM != null
                                    ? `${Math.round(debriefMetrics.peakAltM)} m`
                                    : "--"
                            } · ${
                                debriefMetrics.maxSpeedKmh != null
                                    ? `${debriefMetrics.maxSpeedKmh} km/h`
                                    : "--"
                            }`,
                            mono: true,
                        },
                        {
                            key: "xteAlt",
                            label: "4D XTE / ΔAlt",
                            value: `${xteM.toFixed(1)}/${Math.round(corridorM)}m · ${vertErrM.toFixed(1)}/${Math.round(vertBufM)}m`,
                            mono: true,
                        },
                        {
                            key: "sla",
                            label: td("debriefConformanceSla"),
                            value:
                                conformance?.conformanceRatePct != null ? (
                                    <>
                                        <span className="font-mono">
                                            {conformance.conformanceRatePct.toFixed(1)}%
                                        </span>
                                        {" · "}
                                        <span>
                                            {td("excursionsShort", {
                                                count: conformance.excursionCount ?? 0,
                                            })}
                                        </span>
                                    </>
                                ) : (
                                    <span className="font-mono">--</span>
                                ),
                        },
                        ...(activeRecord?.operationalStatus || conformance?.operationalStatus
                            ? [
                                  {
                                      key: "remoteId",
                                      label: td("remoteIdTitle"),
                                      value: (
                                          <span className="inline-flex items-center gap-1.5 flex-wrap">
                                              <StatusBadge
                                                  status={
                                                      activeRecord?.operationalStatus ??
                                                      conformance!.operationalStatus!
                                                  }
                                              />
                                              {heightRefLabel && (
                                                  <span className="text-[var(--color-text-muted)] font-normal">
                                                      {heightRefLabel}
                                                  </span>
                                              )}
                                              {conformance?.lastTimeSyncDriftS != null && (
                                                  <span className="font-mono text-[11px] text-[var(--color-text-muted)] font-normal">
                                                      ±{conformance.lastTimeSyncDriftS.toFixed(2)}s
                                                  </span>
                                              )}
                                          </span>
                                      ),
                                  } satisfies ReadoutGridItem,
                              ]
                            : []),
                        ...(accuracySummary
                            ? [
                                  {
                                      key: "accuracy",
                                      label: td("accuracyLabel"),
                                      value: accuracySummary,
                                      mono: true,
                                  } satisfies ReadoutGridItem,
                              ]
                            : []),
                        ...(hasOperatorCoords && activeRecord?.operatorLocation
                            ? [
                                  {
                                      key: "operatorPos",
                                      label: td("operatorPosLabel"),
                                      value: formatCoordinates({
                                          latitude: activeRecord.operatorLocation.latitude!,
                                          longitude: activeRecord.operatorLocation.longitude!,
                                      }),
                                      mono: true,
                                  } satisfies ReadoutGridItem,
                              ]
                            : []),
                    ]}
                />
            </div>
        </CollapsibleFormSection>
    );
}
