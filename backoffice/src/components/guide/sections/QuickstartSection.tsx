import type { ComponentType } from "react";
import { useTranslations } from "next-intl";
import { Building2, Compass, PlaneTakeoff, PlayCircle, Radar, Shield } from "lucide-react";
import { ChamferCard } from "@/components/ui/ChamferCard";
import { StatusBadge } from "@/components/ui/StatusBadge";
import { translateRoleLabel, type AppLocale } from "@/i18n";
import { cn } from "@/lib";
import type { StandardRole } from "@/utils/auth/rbac";
import { QUICKSTART_STEPS, type QuickstartStepKey } from "../guideData";
import { GuideInlineLink, GuideRouteButton } from "../GuideRouteLinks";

interface QuickstartSectionProps {
    authenticated: boolean;
    activeRoles: readonly StandardRole[];
    locale: AppLocale;
}

const STEP_ICONS: Record<QuickstartStepKey, ComponentType<{ className?: string }>> = {
    signInClearance: Shield,
    verifyRegistry: Building2,
    planMission: Compass,
    submitApproveFlight: PlaneTakeoff,
    monitorTelemetrySafety: Radar,
    replayDossier: PlayCircle,
};

type SecondaryStepKey = "verifyRegistry" | "submitApproveFlight" | "monitorTelemetrySafety";

function hasSecondaryLabels(key: QuickstartStepKey): key is SecondaryStepKey {
    return (
        key === "verifyRegistry" ||
        key === "submitApproveFlight" ||
        key === "monitorTelemetrySafety"
    );
}

export function QuickstartSection({ authenticated, activeRoles, locale }: QuickstartSectionProps) {
    const t = useTranslations("guide.quickstart");

    return (
        <section aria-labelledby="guide-quickstart-heading" className="space-y-6">
            <header className="space-y-1.5">
                <h2
                    id="guide-quickstart-heading"
                    className="text-lg sm:text-xl font-bold tracking-tight text-[var(--color-text-primary)]"
                >
                    {t("heading")}
                </h2>
                <p className="text-sm font-sans text-[var(--color-text-secondary)] max-w-3xl">
                    {t("lead")}
                </p>
            </header>

            <div role="region" aria-label={t("railAria")} className="hidden lg:block">
                <ChamferCard
                    size="sm"
                    className="[--chamfer-border:var(--color-border-default)]"
                    innerClassName="p-4 bg-white"
                >
                    <ol className="grid grid-cols-6 gap-2 items-stretch">
                        {QUICKSTART_STEPS.map((step, index) => {
                            const Icon = STEP_ICONS[step.key];
                            const hasActiveRole =
                                authenticated &&
                                step.roles.some((role) => activeRoles.includes(role));
                            return (
                                <li key={step.key} className="relative flex flex-col gap-1.5 pr-2">
                                    <div className="flex items-center gap-2">
                                        <span
                                            className={cn(
                                                "inline-flex items-center justify-center w-7 h-7 chamfer-xs font-mono text-xs font-bold tabular-nums shrink-0",
                                                hasActiveRole
                                                    ? "bg-[#1E293B] text-white"
                                                    : "chamfer-border-xs [--chamfer-border:var(--color-border-dark)] [--chamfer-bg:var(--color-surface-card)] text-[var(--color-text-primary)]"
                                            )}
                                        >
                                            {step.number}
                                        </span>
                                        <Icon
                                            className="w-4 h-4 text-[var(--color-accent)] shrink-0"
                                            aria-hidden="true"
                                        />
                                        {index < QUICKSTART_STEPS.length - 1 && (
                                            <svg
                                                viewBox="0 0 36 8"
                                                className="flex-1 h-2 text-[#94A3B8]"
                                                aria-hidden="true"
                                            >
                                                <line
                                                    x1="0"
                                                    y1="4"
                                                    x2="30"
                                                    y2="4"
                                                    stroke="currentColor"
                                                    strokeWidth="1.5"
                                                />
                                                <polyline
                                                    points="26,1 31,4 26,7"
                                                    fill="none"
                                                    stroke="currentColor"
                                                    strokeWidth="1.5"
                                                />
                                            </svg>
                                        )}
                                    </div>
                                    <p className="text-xs font-sans font-semibold text-[var(--color-text-primary)] leading-snug">
                                        {t(`steps.${step.key}.title`)}
                                    </p>
                                    <span className="font-mono text-[11px] font-medium text-[var(--color-text-muted)]">
                                        {t(`steps.${step.key}.primaryLabel`)}
                                    </span>
                                </li>
                            );
                        })}
                    </ol>
                </ChamferCard>
            </div>

            <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-4">
                {QUICKSTART_STEPS.map((step) => {
                    const Icon = STEP_ICONS[step.key];
                    const hasActiveRole =
                        authenticated && step.roles.some((role) => activeRoles.includes(role));
                    const rawSecondary =
                        step.secondaryHrefs.length > 0 && hasSecondaryLabels(step.key)
                            ? t.raw(`steps.${step.key}.secondaryLabels`)
                            : [];
                    const secondaryLabels = Array.isArray(rawSecondary)
                        ? rawSecondary.filter((item): item is string => typeof item === "string")
                        : [];
                    const primaryLabel = t(`steps.${step.key}.primaryLabel`);

                    return (
                        <ChamferCard
                            key={step.key}
                            size="sm"
                            className={cn(
                                hasActiveRole
                                    ? "[--chamfer-border:var(--color-accent)]"
                                    : "[--chamfer-border:var(--color-border-default)]"
                            )}
                            innerClassName="p-4 flex flex-col justify-between gap-4 bg-white"
                        >
                            <div className="space-y-3">
                                <div className="flex items-center justify-between gap-2">
                                    <div className="flex items-center gap-2">
                                        <span className="px-2 py-0.5 chamfer-xs bg-[#1E293B] text-white font-mono text-xs font-bold tabular-nums">
                                            {step.number}
                                        </span>
                                        <Icon
                                            className="w-4 h-4 text-[var(--color-accent)] shrink-0"
                                            aria-hidden="true"
                                        />
                                    </div>
                                    {hasActiveRole && (
                                        <StatusBadge status="online" label={t("yourRoleBadge")} />
                                    )}
                                </div>

                                <div className="space-y-1.5">
                                    <h3 className="text-sm font-sans font-semibold text-[var(--color-text-primary)] leading-snug">
                                        {t(`steps.${step.key}.title`)}
                                    </h3>
                                    <p className="text-xs font-sans leading-relaxed text-[var(--color-text-secondary)]">
                                        {t(`steps.${step.key}.summary`)}
                                    </p>
                                </div>

                                <div className="flex flex-wrap items-center gap-1.5">
                                    {step.roles.map((role) => {
                                        const isUserRole =
                                            authenticated && activeRoles.includes(role);
                                        return (
                                            <span
                                                key={role}
                                                className={cn(
                                                    "px-2 py-0.5 chamfer-border-xs font-sans text-[11px] font-semibold",
                                                    isUserRole
                                                        ? "[--chamfer-border:#0f172a] [--chamfer-bg:#1e293b] text-white"
                                                        : "[--chamfer-border:var(--color-border-subtle)] [--chamfer-bg:var(--color-surface-card)] text-[var(--color-text-secondary)]"
                                                )}
                                            >
                                                {translateRoleLabel(
                                                    role.replace(/_/g, " ").toUpperCase(),
                                                    locale
                                                )}
                                            </span>
                                        );
                                    })}
                                </div>
                            </div>

                            <div className="pt-3 border-t border-[var(--color-border-subtle)] flex flex-wrap items-center gap-2">
                                <GuideRouteButton
                                    href={step.href}
                                    authenticated={authenticated}
                                    variant="dark"
                                    size="xs"
                                >
                                    <span>{t("openScreen", { screen: primaryLabel })}</span>
                                </GuideRouteButton>
                                {step.secondaryHrefs.map((secHref, idx) => (
                                    <GuideInlineLink
                                        key={secHref}
                                        href={secHref}
                                        authenticated={authenticated}
                                    >
                                        {secondaryLabels[idx] ?? secHref}
                                    </GuideInlineLink>
                                ))}
                            </div>
                        </ChamferCard>
                    );
                })}
            </div>
        </section>
    );
}
