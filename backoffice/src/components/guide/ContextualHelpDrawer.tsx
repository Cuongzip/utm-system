"use client";

import { usePathname } from "next/navigation";
import { useTranslations } from "next-intl";
import { BookOpen, Check } from "lucide-react";
import { ChamferButton, SideDrawer } from "@/components/ui";
import { usePermissions } from "@/hooks";
import { translateRoleLabel, useAppLocale } from "@/i18n";
import { cn } from "@/lib";
import { useContextualHelp } from "@/providers/ContextualHelpProvider";
import { COMPACT_MAP_CONTROL_KEYS } from "./guideData";
import { buildGuideTopicHref, resolveHelpTopic } from "./helpRouteResolver";

export function ContextualHelpDrawer() {
    const pathname = usePathname();
    const locale = useAppLocale();
    const t = useTranslations("contextualHelp");
    const tGuide = useTranslations("guide");
    const { isOpen, setOpen, closeHelp } = useContextualHelp();
    const { roles: userRoles } = usePermissions();

    const currentRoute = pathname || "/dashboard";
    const topic = resolveHelpTopic(pathname);
    const topicTitle = t(`topics.${topic.id}.title`);
    const topicPurpose = t(`topics.${topic.id}.purpose`);
    const rawSteps = t.raw(`topics.${topic.id}.steps`);
    const steps = Array.isArray(rawSteps)
        ? rawSteps.filter((step): step is string => typeof step === "string")
        : [];
    const guideHref = buildGuideTopicHref(topic);
    const sectionLabel = tGuide(`topics.${topic.guideSlug}.title`);

    const footerContent = (
        <div className="w-full py-1">
            <ChamferButton
                href={guideHref}
                variant="dark"
                size="sm"
                onClick={closeHelp}
                className="w-full"
                innerClassName="w-full justify-center"
            >
                <BookOpen className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />
                <span>{t("openFullGuide", { section: sectionLabel })}</span>
            </ChamferButton>
        </div>
    );

    return (
        <SideDrawer
            open={isOpen}
            onOpenChange={setOpen}
            title={topicTitle}
            subtitle={
                <span className="truncate" title={`${t("routeLabel")}: ${currentRoute}`}>
                    {currentRoute}
                </span>
            }
            closeLabel={t("closeHelp")}
            footer={footerContent}
        >
            <div className="px-5 sm:px-6 py-5 sm:py-6 space-y-6 sm:space-y-7">
                <div className="space-y-4">
                    <p className="text-sm font-sans leading-6 text-[var(--color-text-secondary)]">
                        {topicPurpose}
                    </p>

                    <div
                        className="flex flex-wrap items-center gap-2"
                        aria-label={t("operatingRoles")}
                    >
                        <span className="text-xs font-sans font-medium text-[var(--color-text-muted)] mr-0.5">
                            {t("operatingRoles")}
                        </span>
                        {topic.roles.map((role) => {
                            const isActiveUserRole = userRoles.includes(role);
                            const roleLabel = translateRoleLabel(
                                role.replace(/_/g, " ").toUpperCase(),
                                locale
                            );
                            return (
                                <span
                                    key={role}
                                    data-active-role={isActiveUserRole ? "true" : "false"}
                                    className={cn(
                                        "inline-flex items-center gap-1.5 px-2.5 py-0.5 rounded-[3px] border text-xs font-sans font-medium",
                                        isActiveUserRole
                                            ? "border-[#0F172A] bg-[#1E293B] text-white font-semibold"
                                            : "border-[var(--color-border-default)] bg-[var(--color-surface-base)] text-[var(--color-text-secondary)]"
                                    )}
                                >
                                    {isActiveUserRole && (
                                        <Check className="w-3 h-3 shrink-0" aria-hidden="true" />
                                    )}
                                    <span>{roleLabel}</span>
                                    {isActiveUserRole && (
                                        <span className="sr-only"> ({t("yourRoleTag")})</span>
                                    )}
                                </span>
                            );
                        })}
                    </div>
                </div>

                <section
                    aria-labelledby="help-drawer-steps"
                    className="border-t border-[var(--color-border-subtle)] pt-6"
                >
                    <h3
                        id="help-drawer-steps"
                        className="text-xs font-sans font-semibold text-[var(--color-text-muted)] mb-4"
                    >
                        {t("operationalSteps")}
                    </h3>
                    <ol className="space-y-4">
                        {steps.map((stepText, idx) => (
                            <li
                                key={`${topic.id}-step-${idx}`}
                                className="flex items-start gap-3.5"
                            >
                                <span className="font-mono text-xs font-semibold tabular-nums text-[var(--color-text-muted)] shrink-0 w-5 pt-0.5">
                                    {String(idx + 1).padStart(2, "0")}
                                </span>
                                <span className="text-sm font-sans leading-6 text-[var(--color-text-primary)]">
                                    {stepText}
                                </span>
                            </li>
                        ))}
                    </ol>
                </section>

                {topic.hasMapShortcuts && (
                    <section
                        aria-labelledby="help-drawer-map"
                        className="border-t border-[var(--color-border-subtle)] pt-6"
                    >
                        <h3
                            id="help-drawer-map"
                            className="text-xs font-sans font-semibold text-[var(--color-text-muted)] mb-3.5"
                        >
                            {t("mapShortcutsTitle")}
                        </h3>
                        <dl className="space-y-3">
                            {COMPACT_MAP_CONTROL_KEYS.map((controlKey) => (
                                <div
                                    key={controlKey}
                                    className="flex items-baseline justify-between gap-4"
                                >
                                    <dt className="font-mono text-xs font-medium text-[var(--color-text-primary)] shrink-0">
                                        {t(`mapShortcuts.${controlKey}.gesture`)}
                                    </dt>
                                    <dd className="text-xs font-sans text-right text-[var(--color-text-secondary)] leading-5">
                                        {t(`mapShortcuts.${controlKey}.action`)}
                                    </dd>
                                </div>
                            ))}
                        </dl>
                    </section>
                )}
            </div>
        </SideDrawer>
    );
}
