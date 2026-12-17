import { useTranslations } from "next-intl";
import { Radio, Radar } from "lucide-react";
import { ChamferCard } from "@/components/ui/ChamferCard";
import { StatusBadge } from "@/components/ui/StatusBadge";
import { GuideInlineLink, GuideRouteButton } from "../GuideRouteLinks";

interface SafetySimulationSectionProps {
    authenticated: boolean;
}

interface ConformanceStateItem {
    status: string;
    detail: string;
}

interface SitlSpecItem {
    label: string;
    value: string;
}

function isStringArray(val: unknown): val is string[] {
    return Array.isArray(val) && val.every((item) => typeof item === "string");
}

function isConformanceStateList(val: unknown): val is ConformanceStateItem[] {
    return (
        Array.isArray(val) &&
        val.every(
            (item) =>
                typeof item === "object" &&
                item !== null &&
                typeof (item as ConformanceStateItem).status === "string" &&
                typeof (item as ConformanceStateItem).detail === "string"
        )
    );
}

function isSitlSpecList(val: unknown): val is SitlSpecItem[] {
    return (
        Array.isArray(val) &&
        val.every(
            (item) =>
                typeof item === "object" &&
                item !== null &&
                typeof (item as SitlSpecItem).label === "string" &&
                typeof (item as SitlSpecItem).value === "string"
        )
    );
}

export function SafetySimulationSection({ authenticated }: SafetySimulationSectionProps) {
    const t = useTranslations("guide.safetySimulationSection");

    const rawConformanceStates = t.raw("conformanceStates");
    const conformanceStates = isConformanceStateList(rawConformanceStates)
        ? rawConformanceStates
        : [];
    const rawForesightPoints = t.raw("foresightPoints");
    const foresightPoints = isStringArray(rawForesightPoints) ? rawForesightPoints : [];
    const rawSimulationPoints = t.raw("simulationPoints");
    const simulationPoints = isStringArray(rawSimulationPoints) ? rawSimulationPoints : [];
    const rawSitlSpecs = t.raw("sitlSpecs");
    const sitlSpecs = isSitlSpecList(rawSitlSpecs) ? rawSitlSpecs : [];

    return (
        <section aria-labelledby="guide-safety-sim-heading" className="space-y-6">
            <header className="space-y-1.5">
                <h2
                    id="guide-safety-sim-heading"
                    className="text-lg sm:text-xl font-bold tracking-tight text-[var(--color-text-primary)]"
                >
                    {t("heading")}
                </h2>
                <p className="text-sm font-sans text-[var(--color-text-secondary)] max-w-3xl">
                    {t("lead")}
                </p>
            </header>

            <ChamferCard
                size="sm"
                className="[--chamfer-border:var(--color-border-default)]"
                innerClassName="bg-white grid grid-cols-1 lg:grid-cols-3 divide-y lg:divide-y-0 lg:divide-x divide-[var(--color-border-subtle)]"
            >
                <div className="p-4 space-y-3">
                    <div className="flex items-center gap-2">
                        <Radar
                            className="w-4 h-4 text-[var(--color-accent)] shrink-0"
                            aria-hidden="true"
                        />
                        <h3 className="text-sm font-sans font-semibold text-[var(--color-text-primary)]">
                            {t("conformanceTitle")}
                        </h3>
                    </div>
                    <p className="text-xs font-sans leading-relaxed text-[var(--color-text-secondary)]">
                        {t("conformanceDesc")}
                    </p>
                    <ul className="space-y-2">
                        {conformanceStates.map((item) => (
                            <li
                                key={item.status}
                                className="chamfer-border-xs [--chamfer-border:var(--color-border-subtle)] [--chamfer-bg:var(--color-surface-card)] p-2.5 space-y-1"
                            >
                                <StatusBadge status={item.status} showDot />
                                <p className="text-xs font-sans text-[var(--color-text-secondary)] leading-snug">
                                    {item.detail}
                                </p>
                            </li>
                        ))}
                    </ul>
                </div>

                <div className="p-4 space-y-3">
                    <h3 className="text-sm font-sans font-semibold text-[var(--color-text-primary)]">
                        {t("foresightTitle")}
                    </h3>
                    <p className="text-xs font-sans leading-relaxed text-[var(--color-text-secondary)]">
                        {t("foresightDesc")}
                    </p>
                    <ul className="space-y-2">
                        {foresightPoints.map((point, idx) => (
                            <li
                                key={`foresight-pt-${idx}`}
                                className="flex items-start gap-2 text-xs font-sans leading-relaxed text-[var(--color-text-secondary)]"
                            >
                                <span className="font-mono text-xs font-bold tabular-nums text-[var(--color-accent)] shrink-0 mt-0.5">
                                    {String(idx + 1).padStart(2, "0")}
                                </span>
                                <span>{point}</span>
                            </li>
                        ))}
                    </ul>
                </div>

                <div className="p-4 flex flex-col justify-between gap-4">
                    <div className="space-y-2.5">
                        <h3 className="text-sm font-sans font-semibold text-[var(--color-text-primary)]">
                            {t("controlTitle")}
                        </h3>
                        <p className="text-xs font-sans leading-relaxed text-[var(--color-text-secondary)]">
                            {t("controlDesc")}
                        </p>
                    </div>
                    <div className="pt-3 border-t border-[var(--color-border-subtle)] flex flex-wrap gap-2">
                        <GuideInlineLink
                            href="/dashboard/control-center"
                            authenticated={authenticated}
                        >
                            {t("controlLinks.controlCenter")}
                        </GuideInlineLink>
                        <GuideInlineLink href="/dashboard/conflicts" authenticated={authenticated}>
                            {t("controlLinks.conflicts")}
                        </GuideInlineLink>
                        <GuideInlineLink href="/dashboard/emergency" authenticated={authenticated}>
                            {t("controlLinks.emergency")}
                        </GuideInlineLink>
                    </div>
                </div>
            </ChamferCard>

            <div className="grid grid-cols-1 lg:grid-cols-2 gap-5">
                <ChamferCard
                    size="sm"
                    className="[--chamfer-border:var(--color-border-default)]"
                    innerClassName="p-4 bg-white flex flex-col justify-between gap-4"
                >
                    <div className="space-y-3">
                        <h3 className="text-sm font-sans font-semibold text-[var(--color-text-primary)]">
                            {t("simulationTitle")}
                        </h3>
                        <p className="text-xs font-sans leading-relaxed text-[var(--color-text-secondary)]">
                            {t("simulationDesc")}
                        </p>
                        <ul className="space-y-2">
                            {simulationPoints.map((point, idx) => (
                                <li
                                    key={`sim-pt-${idx}`}
                                    className="flex items-start gap-2.5 text-xs font-sans leading-relaxed text-[var(--color-text-secondary)]"
                                >
                                    <span className="font-mono text-xs font-bold tabular-nums text-[var(--color-accent)] shrink-0 mt-0.5">
                                        {String(idx + 1).padStart(2, "0")}
                                    </span>
                                    <span>{point}</span>
                                </li>
                            ))}
                        </ul>
                    </div>

                    <div className="pt-3 border-t border-[var(--color-border-subtle)]">
                        <GuideRouteButton
                            href="/dashboard/simulation"
                            authenticated={authenticated}
                            variant="outline"
                            size="xs"
                        >
                            <span>{t("openSimulation")}</span>
                        </GuideRouteButton>
                    </div>
                </ChamferCard>

                <ChamferCard
                    size="sm"
                    className="[--chamfer-border:var(--color-border-default)]"
                    innerClassName="p-4 bg-white flex flex-col justify-between gap-4"
                >
                    <div className="space-y-3">
                        <div className="flex items-center gap-2">
                            <Radio
                                className="w-4 h-4 text-[var(--color-accent)] shrink-0"
                                aria-hidden="true"
                            />
                            <h3 className="text-sm font-sans font-semibold text-[var(--color-text-primary)]">
                                {t("sitlTitle")}
                            </h3>
                        </div>
                        <p className="text-xs font-sans leading-relaxed text-[var(--color-text-secondary)]">
                            {t("sitlDesc")}
                        </p>

                        <dl className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                            {sitlSpecs.map((spec) => (
                                <div
                                    key={spec.label}
                                    className="chamfer-border-xs [--chamfer-border:var(--color-border-subtle)] [--chamfer-bg:var(--color-surface-card)] px-3 py-2 space-y-0.5"
                                >
                                    <dt className="text-[11px] font-sans font-semibold text-[var(--color-text-muted)]">
                                        {spec.label}
                                    </dt>
                                    <dd className="font-mono text-xs font-semibold tabular-nums text-[var(--color-text-primary)]">
                                        {spec.value}
                                    </dd>
                                </div>
                            ))}
                        </dl>

                        <p className="text-xs font-sans leading-relaxed text-[var(--color-text-secondary)]">
                            {t("sitlNote")}
                        </p>
                    </div>

                    <div className="pt-3 border-t border-[var(--color-border-subtle)]">
                        <GuideRouteButton
                            href="/dashboard/connectivity"
                            authenticated={authenticated}
                            variant="dark"
                            size="xs"
                        >
                            <span>{t("openConnectivity")}</span>
                        </GuideRouteButton>
                    </div>
                </ChamferCard>
            </div>
        </section>
    );
}
