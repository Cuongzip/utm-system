"use client";

import { useCallback, useMemo, useRef, useState, type ReactNode } from "react";
import { usePathname } from "next/navigation";
import { useTranslations } from "next-intl";
import { useAuthSession } from "@/hooks";
import { useAppLocale } from "@/i18n";
import { isGuideTopicSlug, type GuideTopicSlug } from "./guideCatalog";
import { GuideLeftSidebar } from "./GuideLeftSidebar";
import { GuideTopBar } from "./GuideTopBar";

function resolveSlugFromPathname(pathname: string | null): GuideTopicSlug {
    if (!pathname || pathname === "/guide" || pathname === "/guide/") {
        return "quickstart";
    }
    const stripped = pathname.replace(/^\/guide\/?/, "").split(/[/?#]/, 1)[0];
    return isGuideTopicSlug(stripped) ? stripped : "quickstart";
}

interface GuideDocsShellProps {
    children: ReactNode;
}

export function GuideDocsShell({ children }: GuideDocsShellProps) {
    const pathname = usePathname();
    const locale = useAppLocale();
    const t = useTranslations("guide");
    const { isLoading, authenticated, user } = useAuthSession();
    const [mobileNavOpen, setMobileNavOpen] = useState(false);
    const menuTriggerRef = useRef<HTMLButtonElement>(null);

    const activeSlug = useMemo(() => resolveSlugFromPathname(pathname), [pathname]);

    const handleOpenMobile = useCallback(() => {
        setMobileNavOpen(true);
    }, []);

    const handleCloseMobile = useCallback((restoreFocus = false) => {
        setMobileNavOpen(false);
        if (restoreFocus) {
            requestAnimationFrame(() => menuTriggerRef.current?.focus());
        }
    }, []);

    return (
        <div className="min-h-screen flex flex-col bg-[var(--color-surface-panel)] text-[var(--color-text-primary)] font-sans antialiased">
            <a href="#guide-main-content" className="skip-link">
                {t("topBar.skipToContent")}
            </a>

            <GuideTopBar
                locale={locale}
                isLoadingAuth={isLoading}
                authenticated={authenticated}
                username={user?.username ?? null}
                mobileNavOpen={mobileNavOpen}
                onOpenMobileNav={handleOpenMobile}
                menuTriggerRef={menuTriggerRef}
            />

            <div className="flex-1 max-w-[1440px] w-full mx-auto lg:flex lg:items-start">
                <GuideLeftSidebar
                    activeSlug={activeSlug}
                    mobileOpen={mobileNavOpen}
                    onCloseMobile={handleCloseMobile}
                />

                <div className="flex-1 min-w-0">{children}</div>
            </div>
        </div>
    );
}
