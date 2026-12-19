import type { RefObject } from "react";
import Link from "next/link";
import { useTranslations } from "next-intl";
import { LogIn, Menu } from "lucide-react";
import { ChamferButton } from "@/components/ui/ChamferButton";
import { Skeleton } from "@/components/ui/Skeleton";
import { setCurrentLocale, type AppLocale } from "@/i18n";
import { cn } from "@/lib";

interface GuideTopBarProps {
    locale: AppLocale;
    isLoadingAuth: boolean;
    authenticated: boolean;
    username: string | null;
    mobileNavOpen?: boolean;
    onOpenMobileNav?: () => void;
    menuTriggerRef?: RefObject<HTMLButtonElement | null>;
}

export function GuideTopBar({
    locale,
    isLoadingAuth,
    authenticated,
    username,
    mobileNavOpen = false,
    onOpenMobileNav,
    menuTriggerRef,
}: GuideTopBarProps) {
    const t = useTranslations("guide.topBar");
    const tActions = useTranslations("guide.actions");

    return (
        <header className="sticky top-0 z-30 bg-[var(--color-surface-panel)] border-b border-[var(--color-border-default)]">
            <div className="max-w-[1440px] mx-auto h-14 px-4 sm:px-6 flex items-center justify-between gap-3">
                <div className="flex items-center gap-2.5 min-w-0">
                    {onOpenMobileNav && (
                        <button
                            ref={menuTriggerRef}
                            type="button"
                            onClick={onOpenMobileNav}
                            aria-label={tActions("openMenu")}
                            aria-expanded={mobileNavOpen}
                            aria-controls="guide-left-sidebar"
                            className="lg:hidden min-h-11 min-w-11 px-2.5 chamfer-border-xs [--chamfer-border:var(--color-border-control)] [--chamfer-bg:#ffffff] hover:[--chamfer-bg:var(--color-surface-card)] hover:[--chamfer-border:var(--color-border-dark)] active:[--chamfer-bg:#e2e8f0] text-[var(--color-text-primary)] inline-flex items-center justify-center gap-1.5 shrink-0 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]"
                        >
                            <Menu className="w-4 h-4 shrink-0" aria-hidden="true" />
                            <span className="hidden sm:inline text-xs font-sans font-semibold">
                                {tActions("menuLabel")}
                            </span>
                        </button>
                    )}

                    <Link
                        href="/guide"
                        className="flex items-center gap-2.5 min-w-0 min-h-11 lg:min-h-0 rounded-[4px] no-underline focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]"
                    >
                        {/* eslint-disable-next-line @next/next/no-img-element */}
                        <img
                            src="/images/utm-logo.webp"
                            alt=""
                            aria-hidden="true"
                            width={28}
                            height={28}
                            fetchPriority="high"
                            decoding="sync"
                            className="h-7 w-7 object-contain shrink-0"
                        />
                        <span className="text-sm font-bold tracking-widest text-[var(--color-text-primary)] leading-none shrink-0">
                            UTM
                        </span>
                        <span
                            className="hidden sm:inline-block h-4 w-px bg-[var(--color-border-default)] shrink-0"
                            aria-hidden="true"
                        />
                        <span className="hidden sm:inline text-sm font-sans font-semibold text-[var(--color-text-secondary)] truncate">
                            {t("brandLabel")}
                        </span>
                    </Link>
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
                                            ? "chamfer-xs bg-[var(--color-accent)] hover:bg-[var(--color-accent-hover)] active:bg-[var(--color-accent-active)] text-white focus-visible:ring-white"
                                            : "chamfer-border-xs [--chamfer-border:var(--color-border-control)] [--chamfer-bg:#ffffff] hover:[--chamfer-bg:var(--color-surface-card)] hover:[--chamfer-border:var(--color-border-dark)] active:[--chamfer-bg:#e2e8f0] text-[var(--color-text-secondary)] focus-visible:ring-[var(--color-accent)]"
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
                                    <span className="hidden md:inline-block pr-1 text-sm font-mono font-medium text-[var(--color-text-secondary)] truncate max-w-[160px]">
                                        {username}
                                    </span>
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
