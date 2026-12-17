import { useTranslations } from "next-intl";
import { LogIn } from "lucide-react";
import { ChamferButton } from "@/components/ui/ChamferButton";
import { Skeleton } from "@/components/ui/Skeleton";
import { StatusBadge } from "@/components/ui/StatusBadge";
import { setCurrentLocale, translateRoleLabel, type AppLocale } from "@/i18n";
import { cn } from "@/lib";
import type { StandardRole } from "@/utils/auth/rbac";

interface GuideTopBarProps {
    locale: AppLocale;
    isLoadingAuth: boolean;
    authenticated: boolean;
    username: string | null;
    primaryRole: StandardRole | null;
}

export function GuideTopBar({
    locale,
    isLoadingAuth,
    authenticated,
    username,
    primaryRole,
}: GuideTopBarProps) {
    const t = useTranslations("guide.topBar");

    return (
        <header className="sticky top-0 z-30 bg-white border-b border-[var(--color-border-default)]">
            <div className="max-w-7xl mx-auto h-14 px-4 sm:px-6 lg:px-8 flex items-center justify-between gap-3">
                <div className="flex items-center gap-2.5 min-w-0">
                    {/* eslint-disable-next-line @next/next/no-img-element */}
                    <img
                        src="/images/utm-logo.webp"
                        alt="UTM Logo"
                        width={28}
                        height={28}
                        className="h-7 w-7 object-contain shrink-0"
                    />
                    <span className="text-sm font-bold tracking-widest text-[var(--color-text-primary)] leading-none shrink-0">
                        UTM
                    </span>
                    <span
                        className="hidden sm:inline-block h-4 w-px bg-[var(--color-border-default)] shrink-0"
                        aria-hidden="true"
                    />
                    <span className="hidden sm:inline text-xs font-sans font-semibold text-[var(--color-text-secondary)] truncate">
                        {t("brandLabel")}
                    </span>
                </div>

                <div className="flex items-center gap-2.5 shrink-0">
                    <div
                        role="group"
                        aria-label={t("langSwitchAria")}
                        className="inline-flex items-center gap-1"
                    >
                        {(["en", "vi"] as const).map((lang) => {
                            const active = locale === lang;
                            return (
                                <button
                                    key={lang}
                                    type="button"
                                    aria-pressed={active}
                                    onClick={() => setCurrentLocale(lang)}
                                    className={cn(
                                        "min-h-11 min-w-11 lg:min-h-0 lg:min-w-0 lg:h-8 px-2.5 font-mono text-xs font-semibold transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset",
                                        active
                                            ? "chamfer-xs bg-[var(--color-accent)] hover:bg-[var(--color-accent-hover)] text-white focus-visible:ring-white"
                                            : "chamfer-border-xs [--chamfer-border:var(--color-border-control)] [--chamfer-bg:#ffffff] hover:[--chamfer-bg:var(--color-surface-card)] hover:[--chamfer-border:var(--color-border-dark)] text-[var(--color-text-secondary)] focus-visible:ring-[var(--color-accent)]"
                                    )}
                                >
                                    {lang === "en" ? t("langEn") : t("langVi")}
                                </button>
                            );
                        })}
                    </div>

                    <div className="min-w-[110px] flex items-center justify-end gap-2">
                        {isLoadingAuth ? (
                            <Skeleton className="h-8 w-28" />
                        ) : authenticated ? (
                            <>
                                {username && (
                                    <div className="hidden md:flex items-center gap-2 pr-1">
                                        <span className="text-xs font-mono font-semibold text-[var(--color-text-secondary)] truncate max-w-[140px]">
                                            {username}
                                        </span>
                                        {primaryRole && (
                                            <StatusBadge
                                                status="online"
                                                label={translateRoleLabel(
                                                    primaryRole.replace(/_/g, " ").toUpperCase(),
                                                    locale
                                                )}
                                            />
                                        )}
                                    </div>
                                )}
                                <ChamferButton href="/dashboard" variant="dark" size="sm">
                                    <span>{t("openOperationsCenter")}</span>
                                </ChamferButton>
                            </>
                        ) : (
                            <ChamferButton href="/dashboard" nativeAnchor variant="dark" size="sm">
                                <LogIn className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />
                                <span>{t("signIn")}</span>
                            </ChamferButton>
                        )}
                    </div>
                </div>
            </div>
        </header>
    );
}
