import { useTranslations } from "next-intl";
import { translateRoleLabel, type AppLocale } from "@/i18n";
import { cn } from "@/lib";
import type { StandardRole } from "@/utils/auth/rbac";

interface GuideArticleHeaderProps {
    anchorId?: string;
    title: string;
    roles: readonly StandardRole[];
    activeRoles: readonly StandardRole[];
    authenticated: boolean;
    locale: AppLocale;
}

export function GuideArticleHeader({
    anchorId,
    title,
    roles,
    activeRoles,
    authenticated,
    locale,
}: GuideArticleHeaderProps) {
    const tTables = useTranslations("guide.commonTables");

    return (
        <header
            id={anchorId}
            className={cn(
                "space-y-4 pb-6 border-b border-[var(--color-border-default)]",
                anchorId && "scroll-mt-20"
            )}
        >
            <h1 className="text-3xl sm:text-[34px] font-sans font-bold tracking-tight text-[var(--color-text-primary)] leading-tight min-w-0">
                {title}
            </h1>

            {roles.length > 0 && (
                <div className="flex flex-wrap items-center gap-2 pt-0.5">
                    <span className="text-sm font-sans font-medium text-[var(--color-text-muted)] mr-1">
                        {tTables("allowedRolesLabel")}
                    </span>
                    {roles.map((role) => {
                        const isUserRole = authenticated && activeRoles.includes(role);
                        return (
                            <span
                                key={role}
                                data-active-role={isUserRole ? "true" : "false"}
                                className={cn(
                                    "px-2.5 py-0.5 rounded-[3px] border text-[13px] font-sans font-medium",
                                    isUserRole
                                        ? "border-[#0F172A] bg-[#1E293B] text-white font-semibold"
                                        : "border-[var(--color-border-default)] bg-[var(--color-surface-base)] text-[var(--color-text-secondary)]"
                                )}
                            >
                                {translateRoleLabel(role.replace(/_/g, " ").toUpperCase(), locale)}
                            </span>
                        );
                    })}
                </div>
            )}
        </header>
    );
}
