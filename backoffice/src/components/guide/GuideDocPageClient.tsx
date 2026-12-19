"use client";

import { useEffect, useMemo } from "react";
import { useRouter } from "next/navigation";
import { useTranslations } from "next-intl";
import { useAuthSession } from "@/hooks";
import { useAppLocale } from "@/i18n";
import { GuideArticleHeader } from "./GuideArticleHeader";
import {
    GUIDE_TOPICS,
    getAdjacentGuideTopics,
    getGuideTopicHref,
    resolveLegacyGuideLocation,
    type GuideTopicSlug,
} from "./guideCatalog";
import { GuidePrevNextNav } from "./GuideProseBlocks";
import { GuideMobileToc, GuideTocRail } from "./GuideTocRail";
import { useGuideScrollSpy } from "./useGuideScrollSpy";
import { AirspaceDocView } from "./views/AirspaceDocView";
import { ControlCenterView } from "./views/ControlCenterView";
import { MapControlsView } from "./views/MapControlsView";
import { ModuleDocView, type StandardModuleSlug } from "./views/ModuleDocView";
import { QuickstartView } from "./views/QuickstartView";
import { RolesMatrixView } from "./views/RolesMatrixView";
import { SimulationDocView } from "./views/SimulationDocView";

interface GuideDocPageClientProps {
    slug: GuideTopicSlug;
    enableLegacyRedirect?: boolean;
}

function renderTopicBody(
    slug: GuideTopicSlug,
    authenticated: boolean,
    roles: ReturnType<typeof useAuthSession>["roles"],
    locale: ReturnType<typeof useAppLocale>
) {
    switch (slug) {
        case "quickstart":
            return (
                <QuickstartView authenticated={authenticated} activeRoles={roles} locale={locale} />
            );
        case "roles":
            return (
                <RolesMatrixView
                    authenticated={authenticated}
                    activeRoles={roles}
                    locale={locale}
                />
            );
        case "map-controls":
            return <MapControlsView />;
        case "airspace":
            return <AirspaceDocView />;
        case "control-center":
            return <ControlCenterView />;
        case "simulation":
            return <SimulationDocView />;
        default:
            return <ModuleDocView slug={slug as StandardModuleSlug} locale={locale} />;
    }
}

export function GuideDocPageClient({
    slug,
    enableLegacyRedirect = false,
}: GuideDocPageClientProps) {
    const router = useRouter();
    const locale = useAppLocale();
    const t = useTranslations("guide");
    const { authenticated, roles } = useAuthSession();

    useEffect(() => {
        if (!enableLegacyRedirect || typeof window === "undefined") return;
        const legacy = resolveLegacyGuideLocation(window.location.search, window.location.hash);
        if (!legacy) return;
        const hasSectionQuery = new URLSearchParams(window.location.search).has("section");
        if (legacy.slug !== slug || hasSectionQuery) {
            const baseHref = getGuideTopicHref(legacy.slug);
            const targetHref = legacy.anchor ? `${baseHref}#${legacy.anchor}` : baseHref;
            router.replace(targetHref);
        }
    }, [enableLegacyRedirect, slug, router]);

    const topic = GUIDE_TOPICS[slug];
    const headerAnchorId =
        slug !== "quickstart" && slug !== "roles" ? topic.tocItems[0]?.id : undefined;

    const {
        activeAnchorId,
        isMobileTocOpen,
        toggleMobileToc,
        handleSelectAnchor,
        handleBackToTop,
    } = useGuideScrollSpy(slug, topic.tocItems);

    const tocItems = useMemo(
        () =>
            topic.tocItems.map((item) => ({
                id: item.id,
                label: t(`toc.items.${item.itemKey}`),
                level: item.level,
            })),
        [topic.tocItems, t]
    );

    const relatedRoutes = useMemo(
        () =>
            topic.relatedRoutes.map((route) => ({
                href: route.href,
                label: t(`toc.routes.${route.routeKey}`),
            })),
        [topic.relatedRoutes, t]
    );

    const adjacent = useMemo(() => getAdjacentGuideTopics(slug), [slug]);
    const prevTopic = adjacent.prev
        ? { slug: adjacent.prev, title: t(`topics.${adjacent.prev}.title`) }
        : null;
    const nextTopic = adjacent.next
        ? { slug: adjacent.next, title: t(`topics.${adjacent.next}.title`) }
        : null;

    return (
        <div className="xl:flex xl:items-start">
            <main
                id="guide-main-content"
                tabIndex={-1}
                className="flex-1 min-w-0 px-4 sm:px-8 lg:px-12 py-8 focus:outline-none"
            >
                <article className="max-w-[780px] mx-auto">
                    <GuideMobileToc
                        toggleLabel={t("toc.mobileToggleLabel")}
                        navAria={t("toc.navAria")}
                        isOpen={isMobileTocOpen}
                        onToggle={toggleMobileToc}
                        tocItems={tocItems}
                        activeAnchorId={activeAnchorId}
                        onSelectAnchor={handleSelectAnchor}
                        relatedRoutes={relatedRoutes}
                        authenticated={authenticated}
                    />

                    <GuideArticleHeader
                        anchorId={headerAnchorId}
                        title={t(`topics.${slug}.title`)}
                        roles={topic.roles}
                        activeRoles={roles}
                        authenticated={authenticated}
                        locale={locale}
                    />

                    {renderTopicBody(slug, authenticated, roles, locale)}

                    <GuidePrevNextNav
                        ariaLabel={t("actions.paginationAria")}
                        prevLabel={t("actions.prevPage")}
                        nextLabel={t("actions.nextPage")}
                        prevTopic={prevTopic}
                        nextTopic={nextTopic}
                    />
                </article>
            </main>

            <GuideTocRail
                sidebarAria={t("toc.sidebarAria")}
                navAria={t("toc.navAria")}
                title={t("toc.title")}
                tocItems={tocItems}
                activeAnchorId={activeAnchorId}
                onSelectAnchor={handleSelectAnchor}
                relatedRoutes={relatedRoutes}
                authenticated={authenticated}
                backToTopLabel={t("toc.backToTop")}
                onBackToTop={handleBackToTop}
            />
        </div>
    );
}
