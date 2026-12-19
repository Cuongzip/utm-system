import { useTranslations } from "next-intl";
import { translateRoleLabel, type AppLocale } from "@/i18n";
import { cn } from "@/lib";
import type { StandardRole } from "@/utils/auth/rbac";
import { getGuideTopicHref, type GuideTopicSlug } from "../guideCatalog";
import { QUICKSTART_STEPS, type QuickstartStepKey } from "../guideData";
import {
    GuideFieldTable,
    GuideH2,
    GuideProseList,
    isGuideFieldList,
    type GuideProseListItem,
} from "../GuideProseBlocks";
import { GuideInlineLink, GuideRouteButton } from "../GuideRouteLinks";

interface QuickstartViewProps {
    authenticated: boolean;
    activeRoles: readonly StandardRole[];
    locale: AppLocale;
}

interface HowToRawItem {
    slug: string;
    label: string;
    description: string;
}

type SecondaryStepKey = "verifyRegistry" | "submitApproveFlight" | "monitorTelemetrySafety";

function hasSecondaryLabels(key: QuickstartStepKey): key is SecondaryStepKey {
    return (
        key === "verifyRegistry" ||
        key === "submitApproveFlight" ||
        key === "monitorTelemetrySafety"
    );
}

function isHowToItemList(val: unknown): val is HowToRawItem[] {
    return (
        Array.isArray(val) &&
        val.every(
            (item) =>
                typeof item === "object" &&
                item !== null &&
                typeof (item as HowToRawItem).slug === "string" &&
                typeof (item as HowToRawItem).label === "string" &&
                typeof (item as HowToRawItem).description === "string"
        )
    );
}

export function QuickstartView({ authenticated, activeRoles, locale }: QuickstartViewProps) {
    const t = useTranslations("guide.quickstart");
    const tTables = useTranslations("guide.commonTables");
    const tActions = useTranslations("guide.actions");

    const rawOverview = t.raw("overviewBody");
    const overviewParagraphs = Array.isArray(rawOverview)
        ? rawOverview.filter((item): item is string => typeof item === "string")
        : [];

    const rawHowTo = t.raw("howToItems");
    const howToItems: GuideProseListItem[] = isHowToItemList(rawHowTo)
        ? rawHowTo.map((item) => ({
              href: getGuideTopicHref(item.slug as GuideTopicSlug),
              label: item.label,
              description: item.description,
          }))
        : [];

    const rawChecklist = t.raw("checklistItems");
    const checklistItems = isGuideFieldList(rawChecklist) ? rawChecklist : [];

    return (
        <div>
            <GuideH2 anchorId="qs-workflow" title={tActions("overviewHeading")} first />
            <div className="mt-4 space-y-4 text-base font-sans leading-7 text-[var(--color-text-secondary)]">
                {overviewParagraphs.map((paragraph, idx) => (
                    <p key={idx}>{paragraph}</p>
                ))}
            </div>

            <GuideH2 anchorId="qs-howto" title={t("howToHeading")} />
            <GuideProseList items={howToItems} />

            <GuideH2 anchorId="qs-steps" title={t("stepsHeading")} />

            <ol className="mt-4 divide-y divide-[var(--color-border-subtle)]">
                {QUICKSTART_STEPS.map((step) => {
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
                        <li key={step.key} className="py-5 space-y-3">
                            <div className="flex flex-wrap items-center justify-between gap-2">
                                <div className="flex items-baseline gap-2.5 min-w-0">
                                    <span className="font-mono text-[13px] font-semibold tabular-nums text-[var(--color-text-muted)] shrink-0">
                                        {step.number}.
                                    </span>
                                    <h3 className="text-base font-sans font-semibold text-[var(--color-text-primary)] leading-snug">
                                        {t(`steps.${step.key}.title`)}
                                    </h3>
                                </div>
                                {hasActiveRole && (
                                    <span className="px-2.5 py-0.5 rounded-[3px] border border-[#0F172A] bg-[#1E293B] text-white text-xs font-sans font-semibold whitespace-nowrap">
                                        {t("yourRoleBadge")}
                                    </span>
                                )}
                            </div>

                            <p className="text-[15px] font-sans leading-7 text-[var(--color-text-secondary)]">
                                {t(`steps.${step.key}.summary`)}
                            </p>

                            <p className="text-sm font-sans text-[var(--color-text-muted)] leading-6">
                                <span className="font-semibold text-[var(--color-text-secondary)]">
                                    {tTables("stepResultLabel")}{" "}
                                </span>
                                <span>{t(`steps.${step.key}.verification`)}</span>
                            </p>

                            <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-3 pt-1">
                                <div className="flex flex-wrap items-center gap-1.5">
                                    {step.roles.map((role) => {
                                        const isUserRole =
                                            authenticated && activeRoles.includes(role);
                                        return (
                                            <span
                                                key={role}
                                                className={cn(
                                                    "px-2.5 py-0.5 rounded-[3px] border text-xs font-sans font-medium",
                                                    isUserRole
                                                        ? "border-[#0F172A] bg-[#1E293B] text-white font-semibold"
                                                        : "border-[var(--color-border-default)] bg-[var(--color-surface-base)] text-[var(--color-text-secondary)]"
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

                                <div className="flex flex-wrap items-center gap-3">
                                    <GuideRouteButton
                                        href={step.href}
                                        authenticated={authenticated}
                                        variant="outline"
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
                            </div>
                        </li>
                    );
                })}
            </ol>

            <GuideH2 anchorId="qs-checklist" title={t("checklistHeading")} />
            <GuideFieldTable
                fields={checklistItems}
                labels={{
                    fieldCol: tTables("fieldCol"),
                    unitRuleCol: tTables("unitRuleCol"),
                    purposeCol: tTables("purposeCol"),
                }}
            />
        </div>
    );
}
