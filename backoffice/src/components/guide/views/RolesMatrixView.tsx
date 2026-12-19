import { useTranslations } from "next-intl";
import { translateRoleLabel, type AppLocale } from "@/i18n";
import { cn } from "@/lib";
import type { StandardRole } from "@/utils/auth/rbac";
import { CAPABILITY_MATRIX_ROWS, ROLE_PROFILES, type CapabilityAccessLevel } from "../guideData";
import { GuideFieldTable, GuideH2, GuideH3, isGuideFieldList } from "../GuideProseBlocks";
import { GuideInlineLink, GuideRouteButton } from "../GuideRouteLinks";

interface RolesMatrixViewProps {
    authenticated: boolean;
    activeRoles: readonly StandardRole[];
    locale: AppLocale;
}

function getAccessChipClass(level: CapabilityAccessLevel): string {
    switch (level) {
        case "full":
            return "border-[#0F172A] bg-[#1E293B] text-white";
        case "scoped":
            return "border-[var(--color-accent)] bg-white text-[var(--color-text-primary)]";
        case "read":
            return "border-[var(--color-border-default)] bg-[var(--color-surface-card)] text-[var(--color-text-secondary)]";
        case "none":
        default:
            return "border-transparent bg-transparent text-[var(--color-text-muted)]";
    }
}

export function RolesMatrixView({ authenticated, activeRoles, locale }: RolesMatrixViewProps) {
    const t = useTranslations("guide.rolesSection");
    const tTables = useTranslations("guide.commonTables");

    const rawTiers = t.raw("accessTierExplain");
    const accessTiers = isGuideFieldList(rawTiers) ? rawTiers : [];

    return (
        <div>
            <GuideH2 anchorId="roles-handoff" title={t("handoffHeading")} first />

            <ol className="mt-4 divide-y divide-[var(--color-border-subtle)]">
                {ROLE_PROFILES.map((profile) => {
                    const isActiveRole = authenticated && activeRoles.includes(profile.role);
                    const rawScreens = t.raw(`profiles.${profile.role}.screens`);
                    const screenLabels = Array.isArray(rawScreens)
                        ? rawScreens.filter((item): item is string => typeof item === "string")
                        : [];
                    const roleName = translateRoleLabel(
                        profile.role.replace(/_/g, " ").toUpperCase(),
                        locale
                    );

                    return (
                        <li
                            key={profile.role}
                            data-role-card={profile.role}
                            data-active-role={isActiveRole ? "true" : "false"}
                            className="py-5 space-y-2.5"
                        >
                            <div className="flex flex-wrap items-center justify-between gap-2">
                                <div className="flex flex-wrap items-baseline gap-2.5">
                                    <span className="font-mono text-sm font-semibold tabular-nums text-[var(--color-text-muted)] shrink-0">
                                        {String(profile.handoffOrder).padStart(2, "0")}.
                                    </span>
                                    <h3 className="text-base font-sans font-bold text-[var(--color-text-primary)]">
                                        {roleName}
                                    </h3>
                                </div>
                                {isActiveRole && (
                                    <span className="px-2.5 py-0.5 rounded-[3px] border border-[#0F172A] bg-[#1E293B] text-white text-xs font-sans font-semibold whitespace-nowrap">
                                        {t("activeRoleTag")}
                                    </span>
                                )}
                            </div>

                            <p className="text-[15px] font-sans font-medium text-[var(--color-text-primary)] leading-7">
                                {t(`profiles.${profile.role}.handoffRole`)}
                            </p>
                            <p className="text-[15px] font-sans leading-7 text-[var(--color-text-secondary)]">
                                {t(`profiles.${profile.role}.responsibility`)}
                            </p>

                            <div className="flex flex-wrap items-center gap-x-4 gap-y-1 pt-1">
                                <span className="text-sm font-sans font-medium text-[var(--color-text-muted)]">
                                    {t("primaryScreensLabel")}:
                                </span>
                                {profile.primaryRoutes.map((route, idx) => (
                                    <GuideInlineLink
                                        key={route}
                                        href={route}
                                        authenticated={authenticated}
                                    >
                                        {screenLabels[idx] ?? route}
                                    </GuideInlineLink>
                                ))}
                            </div>
                        </li>
                    );
                })}
            </ol>

            <GuideH2 anchorId="roles-matrix" title={t("capabilityHeading")} />

            <div className="mt-4 overflow-x-auto utm-scroll border-b border-[var(--color-border-default)]">
                <table className="w-full text-left border-collapse min-w-[580px]">
                    <thead>
                        <tr className="border-y border-[var(--color-border-default)] bg-[var(--color-surface-base)]">
                            <th className="py-3 pr-4 pl-2 text-[13px] font-sans font-semibold text-[var(--color-text-primary)]">
                                {t("capabilityCol")}
                            </th>
                            {ROLE_PROFILES.map((profile) => {
                                const isActiveRole =
                                    authenticated && activeRoles.includes(profile.role);
                                return (
                                    <th
                                        key={profile.role}
                                        className={cn(
                                            "px-3 py-3 text-[13px] font-sans font-semibold text-center whitespace-nowrap",
                                            isActiveRole
                                                ? "bg-[#1E293B] text-white"
                                                : "text-[var(--color-text-primary)]"
                                        )}
                                    >
                                        {translateRoleLabel(
                                            profile.role.replace(/_/g, " ").toUpperCase(),
                                            locale
                                        )}
                                    </th>
                                );
                            })}
                        </tr>
                    </thead>
                    <tbody className="divide-y divide-[var(--color-border-subtle)]">
                        {CAPABILITY_MATRIX_ROWS.map((row) => (
                            <tr
                                key={row.id}
                                className="hover:bg-[var(--color-surface-card)]/40 transition-colors"
                            >
                                <td className="py-3 pr-4 pl-2 text-sm font-sans font-medium text-[var(--color-text-primary)]">
                                    {t(`capabilities.${row.id}`)}
                                </td>
                                {ROLE_PROFILES.map((profile) => {
                                    const level = row.accessByRole[profile.role];
                                    return (
                                        <td
                                            key={`${row.id}-${profile.role}`}
                                            className="px-3 py-2.5 text-center"
                                        >
                                            <span
                                                className={cn(
                                                    "inline-flex items-center justify-center px-2 py-0.5 rounded-[3px] border text-xs font-sans font-semibold whitespace-nowrap",
                                                    getAccessChipClass(level)
                                                )}
                                            >
                                                {t(`accessLabels.${level}`)}
                                            </span>
                                        </td>
                                    );
                                })}
                            </tr>
                        ))}
                    </tbody>
                </table>
            </div>

            <GuideH3 anchorId="roles-tiers" title={t("tiersHeading")} />
            <GuideFieldTable
                fields={accessTiers}
                labels={{
                    fieldCol: tTables("fieldCol"),
                    unitRuleCol: tTables("unitRuleCol"),
                    purposeCol: tTables("purposeCol"),
                }}
            />

            <GuideH2 anchorId="roles-accounts" title={t("demoHeading")} />
            <div className="mt-3 flex flex-col sm:flex-row sm:items-center sm:justify-between gap-3">
                <p className="text-[15px] font-sans leading-7 text-[var(--color-text-secondary)] max-w-xl">
                    {t("demoDesc")}
                </p>
                <GuideRouteButton
                    href="/dashboard/settings"
                    authenticated={authenticated}
                    variant="outline"
                    size="xs"
                >
                    <span>{t("openSettingsCta")}</span>
                </GuideRouteButton>
            </div>

            <div className="mt-4 overflow-x-auto utm-scroll border-b border-[var(--color-border-default)]">
                <table className="w-full text-left border-collapse">
                    <thead>
                        <tr className="border-y border-[var(--color-border-default)] bg-[var(--color-surface-base)]">
                            <th className="py-3 pr-4 pl-2 text-[13px] font-sans font-semibold text-[var(--color-text-primary)]">
                                {t("demoAccountCol")}
                            </th>
                            <th className="py-3 px-3 text-[13px] font-sans font-semibold text-[var(--color-text-primary)]">
                                {t("demoRoleCol")}
                            </th>
                            <th className="py-3 pl-3 pr-2 text-[13px] font-sans font-semibold text-[var(--color-text-primary)]">
                                {t("demoScopeCol")}
                            </th>
                        </tr>
                    </thead>
                    <tbody className="divide-y divide-[var(--color-border-subtle)]">
                        {ROLE_PROFILES.map((profile) => (
                            <tr key={`demo-${profile.role}`}>
                                <td className="py-3 pr-4 pl-2 font-mono text-[13px] font-medium text-[var(--color-text-primary)]">
                                    {profile.demoUsername ?? t("hubOperatorDemoNote")}
                                </td>
                                <td className="py-3 px-3">
                                    <span className="font-mono text-[13px] text-[var(--color-text-secondary)]">
                                        {profile.role}
                                    </span>
                                </td>
                                <td className="py-3 pl-3 pr-2 text-sm font-sans text-[var(--color-text-secondary)]">
                                    {t(`profiles.${profile.role}.handoffRole`)}
                                </td>
                            </tr>
                        ))}
                    </tbody>
                </table>
            </div>
        </div>
    );
}
