import { useTranslations } from "next-intl";
import { ChamferCard } from "@/components/ui/ChamferCard";
import { StatusBadge } from "@/components/ui/StatusBadge";
import { translateRoleLabel, type AppLocale } from "@/i18n";
import { cn } from "@/lib";
import type { StandardRole } from "@/utils/auth/rbac";
import { CAPABILITY_MATRIX_ROWS, ROLE_PROFILES, type CapabilityAccessLevel } from "../guideData";
import { GuideInlineLink } from "../GuideRouteLinks";

interface RolesMatrixSectionProps {
    authenticated: boolean;
    activeRoles: readonly StandardRole[];
    locale: AppLocale;
}

function getAccessChipClass(level: CapabilityAccessLevel): string {
    switch (level) {
        case "full":
            return "chamfer-border-xs [--chamfer-border:#0f172a] [--chamfer-bg:#1e293b] text-white";
        case "scoped":
            return "chamfer-border-xs [--chamfer-border:var(--color-accent)] [--chamfer-bg:#ffffff] text-[var(--color-text-primary)]";
        case "read":
            return "chamfer-border-xs [--chamfer-border:var(--color-border-default)] [--chamfer-bg:var(--color-surface-card)] text-[var(--color-text-secondary)]";
        case "none":
        default:
            return "text-[var(--color-text-muted)]";
    }
}

export function RolesMatrixSection({
    authenticated,
    activeRoles,
    locale,
}: RolesMatrixSectionProps) {
    const t = useTranslations("guide.rolesSection");

    return (
        <section aria-labelledby="guide-roles-heading" className="space-y-6">
            <header className="space-y-1.5">
                <h2
                    id="guide-roles-heading"
                    className="text-lg sm:text-xl font-bold tracking-tight text-[var(--color-text-primary)]"
                >
                    {t("heading")}
                </h2>
                <p className="text-sm font-sans text-[var(--color-text-secondary)] max-w-3xl">
                    {t("lead")}
                </p>
            </header>

            <div className="space-y-3">
                <h3 className="text-sm font-sans font-semibold text-[var(--color-text-primary)]">
                    {t("handoffHeading")}
                </h3>
                <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-4 gap-4">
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
                            <ChamferCard
                                key={profile.role}
                                size="sm"
                                className={cn(
                                    isActiveRole
                                        ? "[--chamfer-border:var(--color-accent)]"
                                        : "[--chamfer-border:var(--color-border-default)]"
                                )}
                                innerClassName="p-4 bg-white flex flex-col justify-between gap-3"
                            >
                                <div
                                    data-role-card={profile.role}
                                    data-active-role={isActiveRole ? "true" : "false"}
                                    className="space-y-2.5"
                                >
                                    <div className="flex items-center justify-between gap-2">
                                        <span className="font-mono text-xs font-bold tabular-nums text-[var(--color-text-muted)]">
                                            {t("handoffStepLabel", { order: profile.handoffOrder })}
                                        </span>
                                        {isActiveRole && (
                                            <StatusBadge
                                                status="online"
                                                label={t("activeRoleTag")}
                                            />
                                        )}
                                    </div>

                                    <div className="space-y-1">
                                        <div className="flex items-baseline justify-between gap-2">
                                            <h4 className="text-base font-bold text-[var(--color-text-primary)]">
                                                {roleName}
                                            </h4>
                                            <span className="font-mono text-xs text-[var(--color-text-muted)]">
                                                {profile.role}
                                            </span>
                                        </div>
                                        <p className="text-xs font-sans font-medium text-[var(--color-text-primary)] leading-snug">
                                            {t(`profiles.${profile.role}.handoffRole`)}
                                        </p>
                                    </div>

                                    <p className="text-xs font-sans leading-relaxed text-[var(--color-text-secondary)]">
                                        {t(`profiles.${profile.role}.responsibility`)}
                                    </p>
                                </div>

                                <div className="pt-2.5 border-t border-[var(--color-border-subtle)] space-y-2">
                                    <p className="text-[11px] font-sans font-semibold text-[var(--color-text-muted)]">
                                        {t("primaryScreensLabel")}
                                    </p>
                                    <div className="flex flex-wrap gap-1.5">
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
                                </div>
                            </ChamferCard>
                        );
                    })}
                </div>
            </div>

            <div className="grid grid-cols-1 lg:grid-cols-12 gap-5 items-start">
                <ChamferCard
                    size="sm"
                    className="lg:col-span-8 [--chamfer-border:var(--color-border-default)]"
                    innerClassName="bg-white overflow-hidden"
                >
                    <div className="px-4 py-3 border-b border-[var(--color-border-subtle)] flex items-center justify-between gap-3">
                        <h3 className="text-sm font-sans font-semibold text-[var(--color-text-primary)]">
                            {t("capabilityHeading")}
                        </h3>
                        <span className="font-mono text-xs tabular-nums text-[var(--color-text-muted)]">
                            4 roles / {CAPABILITY_MATRIX_ROWS.length} domains
                        </span>
                    </div>
                    <div className="overflow-x-auto utm-scroll">
                        <table className="w-full text-left border-collapse min-w-[600px]">
                            <thead>
                                <tr className="border-b border-[var(--color-border-default)] bg-[var(--color-surface-card)]">
                                    <th className="px-4 py-2.5 text-xs font-sans font-semibold text-[var(--color-text-primary)]">
                                        {t("capabilityCol")}
                                    </th>
                                    {ROLE_PROFILES.map((profile) => {
                                        const isActiveRole =
                                            authenticated && activeRoles.includes(profile.role);
                                        return (
                                            <th
                                                key={profile.role}
                                                className={cn(
                                                    "px-3 py-2.5 text-xs font-sans font-semibold text-center whitespace-nowrap",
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
                                        className="hover:bg-[var(--color-surface-card)]/60 transition-colors"
                                    >
                                        <td className="px-4 py-2.5 text-xs font-sans font-medium text-[var(--color-text-primary)]">
                                            {t(`capabilities.${row.id}`)}
                                        </td>
                                        {ROLE_PROFILES.map((profile) => {
                                            const level = row.accessByRole[profile.role];
                                            return (
                                                <td
                                                    key={`${row.id}-${profile.role}`}
                                                    className="px-3 py-2 text-center"
                                                >
                                                    <span
                                                        className={cn(
                                                            "inline-flex items-center justify-center px-2 py-0.5 text-[11px] font-sans font-semibold whitespace-nowrap",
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
                </ChamferCard>

                <ChamferCard
                    size="sm"
                    className="lg:col-span-4 [--chamfer-border:var(--color-border-default)]"
                    innerClassName="bg-white overflow-hidden"
                >
                    <div className="px-4 py-3 border-b border-[var(--color-border-subtle)] space-y-1">
                        <h3 className="text-sm font-sans font-semibold text-[var(--color-text-primary)]">
                            {t("demoHeading")}
                        </h3>
                        <p className="text-xs font-sans leading-relaxed text-[var(--color-text-secondary)]">
                            {t("demoDesc")}
                        </p>
                    </div>
                    <div className="overflow-x-auto utm-scroll">
                        <table className="w-full text-left border-collapse">
                            <thead>
                                <tr className="border-b border-[var(--color-border-default)] bg-[var(--color-surface-card)]">
                                    <th className="px-4 py-2 text-xs font-sans font-semibold text-[var(--color-text-primary)]">
                                        {t("demoAccountCol")}
                                    </th>
                                    <th className="px-3 py-2 text-xs font-sans font-semibold text-[var(--color-text-primary)]">
                                        {t("demoRoleCol")}
                                    </th>
                                </tr>
                            </thead>
                            <tbody className="divide-y divide-[var(--color-border-subtle)]">
                                {ROLE_PROFILES.map((profile) => (
                                    <tr key={`demo-${profile.role}`}>
                                        <td className="px-4 py-2.5 font-mono text-xs font-medium text-[var(--color-text-primary)]">
                                            {profile.demoUsername ?? t("hubOperatorDemoNote")}
                                        </td>
                                        <td className="px-3 py-2.5">
                                            <span className="font-mono text-xs text-[var(--color-text-secondary)]">
                                                {profile.role}
                                            </span>
                                        </td>
                                    </tr>
                                ))}
                            </tbody>
                        </table>
                    </div>
                </ChamferCard>
            </div>
        </section>
    );
}
