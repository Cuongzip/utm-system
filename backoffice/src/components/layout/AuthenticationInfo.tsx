"use client";

import { useState } from "react";
import { useLocale, useTranslations } from "next-intl";
import { LogOut, Loader2 } from "lucide-react";
import { toast } from "sonner";
import { useCurrentUser } from "@/hooks";
import { getPrimaryDisplayRole } from "@/utils";
import { translateRoleLabel, type AppLocale } from "@/i18n";

function getUserInitials(name: string): string {
    const parts = name.trim().split(/\s+/).filter(Boolean);
    if (parts.length === 0) return "U";
    if (parts.length === 1) return parts[0].slice(0, 2).toUpperCase();
    return `${parts[0][0]}${parts[parts.length - 1][0]}`.toUpperCase();
}

export function AuthenticationInfo() {
    const t = useTranslations("common");
    const locale = useLocale() as AppLocale;
    const { data: user } = useCurrentUser();
    const [isLoggingOut, setIsLoggingOut] = useState(false);

    const handleLogout = () => {
        if (isLoggingOut) return;
        setIsLoggingOut(true);
        toast.success(t("loggedOutRedirect"));
        setTimeout(() => {
            // /logout is handled by Spring Cloud Gateway BFF OAuth2 logout, not Next.js App Router
            // eslint-disable-next-line @next/next/no-location-assign-relative-destination
            window.location.href = "/logout";
        }, 600);
    };

    if (!user || !user.username || user.username === "anonymous") {
        return null;
    }

    const displayName = user.fullName || user.username;
    const initials = getUserInitials(displayName);
    const primaryRole = translateRoleLabel(getPrimaryDisplayRole(user.roles), locale);

    return (
        <div className="px-3.5 py-2.5 border-t border-[var(--color-border-subtle)] bg-white text-xs">
            <div className="flex items-center justify-between gap-2">
                <div className="flex items-center gap-2.5 min-w-0">
                    <div
                        aria-hidden="true"
                        className="w-7 h-7 rounded-md bg-slate-200/80 text-[var(--color-text-secondary)] text-[11px] font-semibold tracking-tight flex items-center justify-center shrink-0 select-none"
                    >
                        {initials}
                    </div>
                    <div className="min-w-0 truncate">
                        <div className="font-semibold text-[var(--color-text-primary)] truncate leading-tight">
                            {displayName}
                        </div>
                        <div className="text-[11px] font-sans text-[var(--color-text-muted)] truncate leading-tight mt-0.5">
                            {primaryRole}
                        </div>
                    </div>
                </div>

                <button
                    type="button"
                    onClick={handleLogout}
                    disabled={isLoggingOut}
                    title={t("signOut")}
                    aria-label={t("signOut")}
                    className="min-h-11 min-w-11 lg:min-h-0 lg:min-w-0 lg:p-1.5 inline-flex items-center justify-center text-[var(--color-text-muted)] hover:text-[var(--color-status-alert-text)] hover:bg-[var(--color-status-alert-bg)] rounded-md transition-colors shrink-0 disabled:opacity-50 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]"
                >
                    {isLoggingOut ? (
                        <Loader2
                            className="w-3.5 h-3.5 animate-spin text-[var(--color-text-secondary)]"
                            aria-hidden="true"
                        />
                    ) : (
                        <LogOut className="w-3.5 h-3.5" aria-hidden="true" />
                    )}
                </button>
            </div>
        </div>
    );
}
