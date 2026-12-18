"use client";

import { usePathname } from "next/navigation";
import { useTranslations } from "next-intl";
import { BookOpen } from "lucide-react";
import { ChamferButton, SideDrawer, StatusBadge } from "@/components/ui";
import { usePermissions } from "@/hooks";
import { translateRoleLabel, useAppLocale } from "@/i18n";
import { cn } from "@/lib";
import { useContextualHelp } from "@/providers/ContextualHelpProvider";
import { COMPACT_MAP_CONTROL_KEYS } from "./guideData";
import { resolveHelpTopic } from "./helpRouteResolver";

export function ContextualHelpDrawer() {
    const pathname = usePathname();
    const locale = useAppLocale();
    const t = useTranslations("contextualHelp");
    const tGuide = useTranslations("guide");
    const { isOpen, setOpen, closeHelp } = useContextualHelp();
    const { roles: userRoles } = usePermissions();

    const topic = resolveHelpTopic(pathname);
    const topicTitle = t(`topics.${topic.id}.title`);
    const topicPurpose = t(`topics.${topic.id}.purpose`);
    const rawSteps = t.raw(`topics.${topic.id}.steps`);
    const steps = Array.isArray(rawSteps)
        ? rawSteps.filter((step): step is string => typeof step === "string")
        : [];
    const guideHref = `/guide?section=${topic.guideSection}#${topic.guideSection}`;
    const sectionLabel = tGuide(`sections.${topic.guideSection}`);

    const footerContent = (
        <div className="w-full space-y-2">
            <div className="flex items-center justify-between gap-2 text-xs text-[var(--color-text-secondary)]">
                <span className="font-sans font-semibold">{t("guideSectionRef")}</span>
                <span className="font-mono font-semibold text-[var(--color-text-primary)] truncate">
                    {sectionLabel}
                </span>
            </div>
            <ChamferButton
                href={guideHref}
                variant="dark"
                size="sm"
                onClick={closeHelp}
                className="w-full"
                innerClassName="w-full justify-center"
            >
                <BookOpen className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />
                <span>{t("openFullGuide")}</span>
            </ChamferButton>
        </div>
    );

    return (
        <SideDrawer
            open={isOpen}
            onOpenChange={setOpen}
            title={t("drawerTitle")}
            subtitle={topicTitle}
            closeLabel={t("closeHelp")}
            footer={footerContent}
        >
            <div className="divide-y divide-[var(--color-border-subtle)]">
                <section
                    aria-labelledby="help-drawer-purpose"
                    className="px-4 sm:px-5 py-4 space-y-2"
                >
                    <div className="flex flex-wrap items-center justify-between gap-2">
                        <h3
                            id="help-drawer-purpose"
                            className="text-xs font-sans font-semibold text-[var(--color-text-primary)]"
                        >
                            {t("screenPurpose")}
                        </h3>
                        <span
                            title={`${t("routeLabel")}: ${pathname || "/dashboard"}`}
                            className="px-2 py-0.5 rounded bg-[var(--color-surface-base)] border border-[var(--color-border-default)] font-mono text-[11px] font-medium text-[var(--color-text-secondary)] tabular-nums truncate max-w-[220px]"
                        >
                            {pathname || "/dashboard"}
                        </span>
                    </div>
                    <p className="text-xs font-sans leading-relaxed text-[var(--color-text-secondary)]">
                        {topicPurpose}
                    </p>
                </section>

                <section
                    aria-labelledby="help-drawer-roles"
                    className="px-4 sm:px-5 py-4 space-y-2.5"
                >
                    <h3
                        id="help-drawer-roles"
                        className="text-xs font-sans font-semibold text-[var(--color-text-primary)]"
                    >
                        {t("operatingRoles")}
                    </h3>
                    <div className="flex flex-wrap items-center gap-1.5">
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
                                        "inline-flex items-center gap-1.5 px-2.5 py-1 rounded border font-sans text-xs font-semibold",
                                        isActiveUserRole
                                            ? "border-[#0f172a] bg-[#1e293b] text-white"
                                            : "border-[var(--color-border-default)] bg-[var(--color-surface-base)] text-[var(--color-text-secondary)]"
                                    )}
                                >
                                    <span>{roleLabel}</span>
                                    {isActiveUserRole && (
                                        <StatusBadge
                                            status="online"
                                            label={t("yourRoleTag")}
                                            tone="dark"
                                        />
                                    )}
                                </span>
                            );
                        })}
                    </div>
                </section>

                <section
                    aria-labelledby="help-drawer-steps"
                    className="px-4 sm:px-5 py-4 space-y-2.5"
                >
                    <h3
                        id="help-drawer-steps"
                        className="text-xs font-sans font-semibold text-[var(--color-text-primary)]"
                    >
                        {t("operationalSteps")}
                    </h3>
                    <ol className="divide-y divide-[var(--color-border-subtle)]">
                        {steps.map((stepText, idx) => (
                            <li
                                key={`${topic.id}-step-${idx}`}
                                className="py-2.5 first:pt-0 last:pb-0 flex items-start gap-2.5"
                            >
                                <span className="font-mono text-xs font-bold tabular-nums text-[var(--color-accent)] shrink-0 mt-0.5">
                                    {String(idx + 1).padStart(2, "0")}
                                </span>
                                <span className="text-xs font-sans leading-relaxed text-[var(--color-text-secondary)]">
                                    {stepText}
                                </span>
                            </li>
                        ))}
                    </ol>
                </section>

                {topic.hasMapShortcuts && (
                    <section
                        aria-labelledby="help-drawer-map"
                        className="px-4 sm:px-5 py-4 space-y-2"
                    >
                        <h3
                            id="help-drawer-map"
                            className="text-xs font-sans font-semibold text-[var(--color-text-primary)]"
                        >
                            {t("mapShortcutsTitle")}
                        </h3>
                        <div className="divide-y divide-[var(--color-border-subtle)] border-t border-[var(--color-border-subtle)]">
                            {COMPACT_MAP_CONTROL_KEYS.map((controlKey) => (
                                <div
                                    key={controlKey}
                                    className="py-2 flex items-start justify-between gap-3"
                                >
                                    <span className="font-mono text-[11px] font-semibold text-[var(--color-text-primary)] shrink-0">
                                        {tGuide(
                                            `tacticalMapSection.controls.${controlKey}.gesture`
                                        )}
                                    </span>
                                    <span className="text-[11px] font-sans text-right text-[var(--color-text-secondary)] leading-snug">
                                        {tGuide(`tacticalMapSection.controls.${controlKey}.mode3d`)}
                                    </span>
                                </div>
                            ))}
                        </div>
                    </section>
                )}
            </div>
        </SideDrawer>
    );
}
