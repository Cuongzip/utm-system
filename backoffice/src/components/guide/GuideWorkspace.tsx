"use client";

import { useCallback, useMemo, useState, useSyncExternalStore } from "react";
import { useTranslations } from "next-intl";
import { ChevronLeft, ChevronRight } from "lucide-react";
import { ChamferButton } from "@/components/ui/ChamferButton";
import { StatusBadge } from "@/components/ui/StatusBadge";
import { UnderlineTabs } from "@/components/ui/UnderlineTabs";
import { useAuthSession } from "@/hooks";
import { translateRoleLabel, useAppLocale } from "@/i18n";
import { GuideTopBar } from "./GuideTopBar";
import {
    GUIDE_SECTIONS,
    parseGuideSectionFromLocation,
    type GuideSectionId,
} from "./helpRouteResolver";
import { QuickstartSection } from "./sections/QuickstartSection";
import { RolesMatrixSection } from "./sections/RolesMatrixSection";
import { TacticalMapSection } from "./sections/TacticalMapSection";
import { SafetySimulationSection } from "./sections/SafetySimulationSection";

const SECTION_CHANGE_EVENT = "utm-guide-section-change";

function getClientSectionSnapshot(): GuideSectionId {
    if (typeof window === "undefined") {
        return "quickstart";
    }
    return (
        parseGuideSectionFromLocation(window.location.hash, window.location.search) ?? "quickstart"
    );
}

function getServerSectionSnapshot(): GuideSectionId {
    return "quickstart";
}

function subscribeSectionLocation(callback: () => void): () => void {
    if (typeof window === "undefined") {
        return () => {};
    }
    window.addEventListener("hashchange", callback);
    window.addEventListener("popstate", callback);
    window.addEventListener(SECTION_CHANGE_EVENT, callback);
    return () => {
        window.removeEventListener("hashchange", callback);
        window.removeEventListener("popstate", callback);
        window.removeEventListener(SECTION_CHANGE_EVENT, callback);
    };
}

export function GuideWorkspace() {
    const locale = useAppLocale();
    const t = useTranslations("guide");
    const { isLoading, authenticated, user, roles } = useAuthSession();
    const [manualSection, setManualSection] = useState<GuideSectionId | null>(null);

    const urlSection = useSyncExternalStore(
        subscribeSectionLocation,
        getClientSectionSnapshot,
        getServerSectionSnapshot
    );
    const activeSection = manualSection ?? urlSection;

    const handleSelectSection = useCallback((nextSection: GuideSectionId) => {
        setManualSection(nextSection);
        if (typeof window !== "undefined") {
            try {
                window.history.replaceState(
                    null,
                    "",
                    `/guide?section=${nextSection}#${nextSection}`
                );
            } catch {
                // Ignore restricted history environments in isolated tests
            }
            window.dispatchEvent(new Event(SECTION_CHANGE_EVENT));
        }
    }, []);

    const tabs = useMemo(
        () =>
            GUIDE_SECTIONS.map((id) => ({
                id,
                label: t(`sections.${id}`),
            })),
        [t]
    );

    const currentIndex = GUIDE_SECTIONS.indexOf(activeSection);
    const prevSectionId = currentIndex > 0 ? GUIDE_SECTIONS[currentIndex - 1] : null;
    const nextSectionId =
        currentIndex < GUIDE_SECTIONS.length - 1 ? GUIDE_SECTIONS[currentIndex + 1] : null;

    const formattedRoleNames = roles
        .map((role) => translateRoleLabel(role.replace(/_/g, " ").toUpperCase(), locale))
        .join(", ");

    return (
        <div className="min-h-screen flex flex-col bg-[var(--color-surface-base)] text-[var(--color-text-primary)] font-sans antialiased">
            <a href="#guide-main-content" className="skip-link">
                {t("topBar.skipToContent")}
            </a>

            <GuideTopBar
                locale={locale}
                isLoadingAuth={isLoading}
                authenticated={authenticated}
                username={user?.username ?? null}
                primaryRole={roles[0] ?? null}
            />

            <div className="bg-white border-b border-[var(--color-border-default)]">
                <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 pt-6 pb-0 space-y-4">
                    <div className="flex flex-col lg:flex-row lg:items-end lg:justify-between gap-4">
                        <div className="space-y-1.5 max-w-3xl">
                            <h1 className="text-2xl sm:text-3xl font-bold tracking-tight text-[var(--color-text-primary)]">
                                {t("masthead.title")}
                            </h1>
                            <p className="text-sm text-[var(--color-text-secondary)] leading-relaxed">
                                {t("masthead.subtitle")}
                            </p>
                        </div>

                        <div className="chamfer-border-xs [--chamfer-border:var(--color-border-default)] [--chamfer-bg:var(--color-surface-card)] px-3 py-2 shrink-0 max-w-md">
                            {authenticated && user?.username ? (
                                <div className="flex flex-wrap items-center gap-2">
                                    <StatusBadge
                                        status="online"
                                        label={t("rolesSection.activeRoleTag")}
                                    />
                                    <span className="font-mono text-xs font-semibold text-[var(--color-text-primary)]">
                                        {t("masthead.activeSessionBanner", {
                                            username: user.username,
                                            roles: formattedRoleNames || "-",
                                        })}
                                    </span>
                                </div>
                            ) : (
                                <p className="text-xs font-sans text-[var(--color-text-secondary)] leading-snug">
                                    {t("masthead.guestBanner")}
                                </p>
                            )}
                        </div>
                    </div>

                    <UnderlineTabs
                        tabs={tabs}
                        activeTab={activeSection}
                        onTabChange={handleSelectSection}
                        ariaLabel={t("masthead.sectionNavAria")}
                    />
                </div>
            </div>

            <main
                id="guide-main-content"
                tabIndex={-1}
                className="flex-1 max-w-7xl w-full mx-auto px-4 sm:px-6 lg:px-8 py-6 sm:py-8 focus:outline-none space-y-8"
            >
                {activeSection === "quickstart" && (
                    <QuickstartSection
                        authenticated={authenticated}
                        activeRoles={roles}
                        locale={locale}
                    />
                )}
                {activeSection === "roles" && (
                    <RolesMatrixSection
                        authenticated={authenticated}
                        activeRoles={roles}
                        locale={locale}
                    />
                )}
                {activeSection === "tacticalMap" && (
                    <TacticalMapSection authenticated={authenticated} />
                )}
                {activeSection === "safetySimulation" && (
                    <SafetySimulationSection authenticated={authenticated} />
                )}

                <nav
                    aria-label={t("masthead.sectionNavAria")}
                    className="pt-4 border-t border-[var(--color-border-default)] flex flex-col sm:flex-row items-stretch sm:items-center justify-between gap-3"
                >
                    <div>
                        {prevSectionId && (
                            <ChamferButton
                                type="button"
                                variant="outline"
                                size="sm"
                                className="w-full sm:w-auto min-h-11 lg:min-h-0"
                                onClick={() => handleSelectSection(prevSectionId)}
                            >
                                <ChevronLeft className="w-4 h-4 shrink-0" aria-hidden="true" />
                                <span>
                                    {t("masthead.prevSection")}: {t(`sections.${prevSectionId}`)}
                                </span>
                            </ChamferButton>
                        )}
                    </div>
                    <div>
                        {nextSectionId && (
                            <ChamferButton
                                type="button"
                                variant="dark"
                                size="sm"
                                className="w-full sm:w-auto min-h-11 lg:min-h-0"
                                onClick={() => handleSelectSection(nextSectionId)}
                            >
                                <span>
                                    {t("masthead.nextSection")}: {t(`sections.${nextSectionId}`)}
                                </span>
                                <ChevronRight className="w-4 h-4 shrink-0" aria-hidden="true" />
                            </ChamferButton>
                        )}
                    </div>
                </nav>
            </main>
        </div>
    );
}
