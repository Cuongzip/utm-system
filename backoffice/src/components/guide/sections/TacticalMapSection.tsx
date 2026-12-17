import { useTranslations } from "next-intl";
import { ChamferCard } from "@/components/ui/ChamferCard";
import { MAP_CONTROL_KEYS } from "../guideData";
import { GuideRouteButton } from "../GuideRouteLinks";

interface TacticalMapSectionProps {
    authenticated: boolean;
}

export function TacticalMapSection({ authenticated }: TacticalMapSectionProps) {
    const t = useTranslations("guide.tacticalMapSection");
    const rawMissionPoints = t.raw("missionPoints");
    const missionPoints = Array.isArray(rawMissionPoints)
        ? rawMissionPoints.filter((item): item is string => typeof item === "string")
        : [];

    return (
        <section aria-labelledby="guide-tactical-map-heading" className="space-y-6">
            <header className="space-y-1.5">
                <h2
                    id="guide-tactical-map-heading"
                    className="text-lg sm:text-xl font-bold tracking-tight text-[var(--color-text-primary)]"
                >
                    {t("heading")}
                </h2>
                <p className="text-sm font-sans text-[var(--color-text-secondary)] max-w-3xl">
                    {t("lead")}
                </p>
            </header>

            <div className="grid grid-cols-1 lg:grid-cols-12 gap-5 items-start">
                <ChamferCard
                    size="sm"
                    className="lg:col-span-7 [--chamfer-border:var(--color-border-default)]"
                    innerClassName="bg-white overflow-hidden"
                >
                    <div className="px-4 py-3 border-b border-[var(--color-border-subtle)] flex items-center justify-between gap-2">
                        <h3 className="text-sm font-sans font-semibold text-[var(--color-text-primary)]">
                            {t("controlsHeading")}
                        </h3>
                        <span className="font-mono text-xs font-semibold text-[var(--color-text-muted)]">
                            2D | 3D
                        </span>
                    </div>

                    <div className="overflow-x-auto utm-scroll">
                        <table className="w-full text-left border-collapse min-w-[540px]">
                            <thead>
                                <tr className="border-b border-[var(--color-border-default)] bg-[var(--color-surface-card)]">
                                    <th className="px-4 py-2.5 text-xs font-sans font-semibold text-[var(--color-text-primary)]">
                                        {t("colAction")}
                                    </th>
                                    <th className="px-4 py-2.5 text-xs font-sans font-semibold text-[var(--color-text-primary)]">
                                        {t("colMode2d")}
                                    </th>
                                    <th className="px-4 py-2.5 text-xs font-sans font-semibold text-[var(--color-text-primary)]">
                                        {t("colMode3d")}
                                    </th>
                                </tr>
                            </thead>
                            <tbody className="divide-y divide-[var(--color-border-subtle)]">
                                {MAP_CONTROL_KEYS.map((key) => (
                                    <tr key={key}>
                                        <td className="px-4 py-2.5 align-top">
                                            <span className="inline-block px-2 py-0.5 chamfer-border-xs [--chamfer-border:var(--color-border-default)] [--chamfer-bg:var(--color-surface-card)] font-mono text-xs font-semibold text-[var(--color-text-primary)] whitespace-nowrap">
                                                {t(`controls.${key}.gesture`)}
                                            </span>
                                        </td>
                                        <td className="px-4 py-2.5 text-xs font-sans leading-relaxed text-[var(--color-text-secondary)] align-top">
                                            {t(`controls.${key}.mode2d`)}
                                        </td>
                                        <td className="px-4 py-2.5 text-xs font-sans leading-relaxed text-[var(--color-text-secondary)] align-top">
                                            {t(`controls.${key}.mode3d`)}
                                        </td>
                                    </tr>
                                ))}
                            </tbody>
                        </table>
                    </div>
                </ChamferCard>

                <div className="lg:col-span-5 space-y-5">
                    <ChamferCard
                        size="sm"
                        className="[--chamfer-border:var(--color-border-default)]"
                        innerClassName="p-4 bg-white space-y-3"
                    >
                        <h3 className="text-sm font-sans font-semibold text-[var(--color-text-primary)]">
                            {t("airspaceHeading")}
                        </h3>
                        <p className="text-xs font-sans leading-relaxed text-[var(--color-text-secondary)]">
                            {t("airspaceSummary")}
                        </p>

                        <figure className="chamfer-border-xs [--chamfer-border:var(--color-border-subtle)] [--chamfer-bg:var(--color-surface-card)] p-3">
                            <svg
                                viewBox="0 0 360 154"
                                role="img"
                                aria-label={t("schematicAria")}
                                className="w-full h-auto"
                            >
                                <line
                                    x1="16"
                                    y1="24"
                                    x2="344"
                                    y2="24"
                                    stroke="#0284C7"
                                    strokeWidth="1.5"
                                    strokeDasharray="4 3"
                                />
                                <text
                                    x="20"
                                    y="18"
                                    fill="#0F172A"
                                    fontSize="10"
                                    fontFamily="var(--font-ibm-plex-mono), monospace"
                                    fontWeight="600"
                                >
                                    {t("schematicAmslLabel")}
                                </text>

                                <rect
                                    x="92"
                                    y="38"
                                    width="224"
                                    height="46"
                                    fill="#E2E8F0"
                                    stroke="#334155"
                                    strokeWidth="1.5"
                                />
                                <text
                                    x="204"
                                    y="64"
                                    textAnchor="middle"
                                    fill="#0F172A"
                                    fontSize="10"
                                    fontFamily="var(--font-ibm-plex-mono), monospace"
                                    fontWeight="600"
                                >
                                    {t("schematicBandLabel")}
                                </text>

                                <line
                                    x1="56"
                                    y1="38"
                                    x2="56"
                                    y2="112"
                                    stroke="#0F172A"
                                    strokeWidth="1.5"
                                />
                                <line
                                    x1="48"
                                    y1="38"
                                    x2="64"
                                    y2="38"
                                    stroke="#0F172A"
                                    strokeWidth="1.5"
                                />
                                <line
                                    x1="48"
                                    y1="84"
                                    x2="64"
                                    y2="84"
                                    stroke="#0F172A"
                                    strokeWidth="1.5"
                                />
                                <line
                                    x1="48"
                                    y1="112"
                                    x2="64"
                                    y2="112"
                                    stroke="#0F172A"
                                    strokeWidth="1.5"
                                />
                                <text
                                    x="44"
                                    y="78"
                                    textAnchor="end"
                                    fill="#334155"
                                    fontSize="9"
                                    fontFamily="var(--font-ibm-plex-mono), monospace"
                                    fontWeight="600"
                                >
                                    AGL
                                </text>

                                <path
                                    d="M 16 116 Q 110 100 190 112 T 344 108 L 344 126 L 16 126 Z"
                                    fill="#CBD5E1"
                                    stroke="#475569"
                                    strokeWidth="1.5"
                                />
                                <text
                                    x="180"
                                    y="122"
                                    textAnchor="middle"
                                    fill="#0F172A"
                                    fontSize="9"
                                    fontFamily="var(--font-ibm-plex-mono), monospace"
                                    fontWeight="600"
                                >
                                    {t("schematicTerrainLabel")}
                                </text>

                                <line
                                    x1="16"
                                    y1="138"
                                    x2="344"
                                    y2="138"
                                    stroke="#334155"
                                    strokeWidth="1.5"
                                />
                                <text
                                    x="20"
                                    y="150"
                                    fill="#334155"
                                    fontSize="9"
                                    fontFamily="var(--font-ibm-plex-mono), monospace"
                                    fontWeight="600"
                                >
                                    {t("schematicMslLabel")}
                                </text>
                            </svg>
                        </figure>

                        <div className="space-y-1.5 text-xs font-sans text-[var(--color-text-secondary)]">
                            <p>{t("aglNote")}</p>
                            <p>{t("amslNote")}</p>
                        </div>

                        <div className="pt-2 border-t border-[var(--color-border-subtle)]">
                            <GuideRouteButton
                                href="/dashboard/airspace/new"
                                authenticated={authenticated}
                                variant="outline"
                                size="xs"
                            >
                                <span>{t("openAirspaceEditor")}</span>
                            </GuideRouteButton>
                        </div>
                    </ChamferCard>

                    <ChamferCard
                        size="sm"
                        className="[--chamfer-border:var(--color-border-default)]"
                        innerClassName="p-4 bg-white space-y-3"
                    >
                        <h3 className="text-sm font-sans font-semibold text-[var(--color-text-primary)]">
                            {t("missionHeading")}
                        </h3>
                        <ol className="space-y-2">
                            {missionPoints.map((point, idx) => (
                                <li
                                    key={`mission-pt-${idx}`}
                                    className="flex items-start gap-2.5 text-xs font-sans leading-relaxed text-[var(--color-text-secondary)]"
                                >
                                    <span className="font-mono text-xs font-bold tabular-nums text-[var(--color-accent)] shrink-0 mt-0.5">
                                        {String(idx + 1).padStart(2, "0")}
                                    </span>
                                    <span>{point}</span>
                                </li>
                            ))}
                        </ol>
                        <div className="pt-2 border-t border-[var(--color-border-subtle)]">
                            <GuideRouteButton
                                href="/dashboard/missions/new"
                                authenticated={authenticated}
                                variant="dark"
                                size="xs"
                            >
                                <span>{t("openMissionEditor")}</span>
                            </GuideRouteButton>
                        </div>
                    </ChamferCard>
                </div>
            </div>
        </section>
    );
}
