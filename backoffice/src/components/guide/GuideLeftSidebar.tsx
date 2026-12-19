import { useCallback, useEffect, useRef, useState } from "react";
import Link from "next/link";
import { useTranslations } from "next-intl";
import { ChevronDown, X } from "lucide-react";
import { cn } from "@/lib";
import {
    GUIDE_GROUPS,
    GUIDE_GROUP_IDS,
    getGuideTopicHref,
    type GuideGroupId,
    type GuideTopicSlug,
} from "./guideCatalog";

const FOCUSABLE_SEL = 'a[href], button:not([disabled]), [tabindex]:not([tabindex="-1"])';

interface GuideLeftSidebarProps {
    activeSlug: GuideTopicSlug;
    mobileOpen: boolean;
    onCloseMobile: (restoreFocus?: boolean) => void;
}

export function GuideLeftSidebar({ activeSlug, mobileOpen, onCloseMobile }: GuideLeftSidebarProps) {
    const t = useTranslations("guide");
    const navRef = useRef<HTMLElement>(null);
    const activeGroup = GUIDE_GROUPS.find((group) => group.topics.includes(activeSlug))?.id;
    const [collapsedGroups, setCollapsedGroups] = useState<Partial<Record<GuideGroupId, boolean>>>(
        {}
    );
    const [lastActiveGroup, setLastActiveGroup] = useState<GuideGroupId | undefined>(activeGroup);

    if (activeGroup && activeGroup !== lastActiveGroup) {
        setLastActiveGroup(activeGroup);
        if (collapsedGroups[activeGroup]) {
            setCollapsedGroups((prev) => ({ ...prev, [activeGroup]: false }));
        }
    }

    const toggleGroup = useCallback((groupId: GuideGroupId) => {
        setCollapsedGroups((prev) => ({
            ...prev,
            [groupId]: !prev[groupId],
        }));
    }, []);

    useEffect(() => {
        if (!mobileOpen) return;
        const navEl = navRef.current;
        requestAnimationFrame(() => navEl?.querySelector<HTMLElement>(FOCUSABLE_SEL)?.focus());

        const handleKeyDown = (event: KeyboardEvent) => {
            if (event.key === "Escape") {
                onCloseMobile(true);
                return;
            }
            if (event.key !== "Tab" || !navEl) return;
            const els = Array.from(navEl.querySelectorAll<HTMLElement>(FOCUSABLE_SEL));
            if (els.length === 0) return;
            if (event.shiftKey && document.activeElement === els[0]) {
                event.preventDefault();
                els[els.length - 1].focus();
            } else if (!event.shiftKey && document.activeElement === els[els.length - 1]) {
                event.preventDefault();
                els[0].focus();
            }
        };

        document.addEventListener("keydown", handleKeyDown);
        return () => document.removeEventListener("keydown", handleKeyDown);
    }, [mobileOpen, onCloseMobile]);

    const treeBody = (
        <div className="px-4 py-5 space-y-3">
            {GUIDE_GROUP_IDS.map((groupId) => {
                const group = GUIDE_GROUPS.find((item) => item.id === groupId);
                if (!group) return null;
                const isExpanded = !collapsedGroups[groupId];

                return (
                    <div key={groupId} className="space-y-1">
                        <button
                            type="button"
                            aria-expanded={isExpanded}
                            onClick={() => toggleGroup(groupId)}
                            className="w-full min-h-11 lg:min-h-0 px-2 py-1.5 rounded-[4px] flex items-center justify-between gap-2 text-left text-sm font-sans font-semibold text-[var(--color-text-primary)] hover:bg-[var(--color-surface-card)] active:bg-slate-200/75 transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]"
                        >
                            <span className="truncate">{t(`navGroups.${groupId}`)}</span>
                            <ChevronDown
                                className={cn(
                                    "w-3.5 h-3.5 text-[var(--color-text-muted)] shrink-0 transition-transform duration-150 motion-reduce:transition-none",
                                    !isExpanded && "-rotate-90"
                                )}
                                aria-hidden="true"
                            />
                        </button>

                        {isExpanded && (
                            <ul className="space-y-0.5 pl-2">
                                {group.topics.map((slug) => {
                                    const isActive = activeSlug === slug;
                                    return (
                                        <li key={slug}>
                                            <Link
                                                href={getGuideTopicHref(slug)}
                                                onClick={() => onCloseMobile(false)}
                                                aria-current={isActive ? "page" : undefined}
                                                className={cn(
                                                    "flex items-center min-h-11 lg:min-h-0 py-2 px-2.5 rounded-[4px] text-sm font-sans leading-snug no-underline transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]",
                                                    isActive
                                                        ? "bg-[var(--color-accent-tint)] text-[var(--color-accent-hover)] font-semibold"
                                                        : "text-[var(--color-text-secondary)] hover:text-[var(--color-text-primary)] hover:bg-[var(--color-surface-card)]/70 active:bg-slate-200/75"
                                                )}
                                            >
                                                <span className="leading-snug">
                                                    {t(`topics.${slug}.title`)}
                                                </span>
                                            </Link>
                                        </li>
                                    );
                                })}
                            </ul>
                        )}
                    </div>
                );
            })}
        </div>
    );

    return (
        <>
            {mobileOpen && (
                <div
                    className="lg:hidden fixed inset-0 z-[var(--z-map-fullscreen)] bg-[#0F172A]/45"
                    onClick={() => onCloseMobile(true)}
                    aria-hidden="true"
                />
            )}

            <nav
                ref={navRef}
                id="guide-left-sidebar"
                role={mobileOpen ? "dialog" : undefined}
                aria-modal={mobileOpen ? true : undefined}
                aria-label={t("actions.sidebarNavAria")}
                className={cn(
                    "bg-[var(--color-surface-panel)] border-r border-[var(--color-border-default)] overflow-y-auto utm-scroll",
                    "fixed inset-y-0 left-0 z-[var(--z-map-fullscreen)] w-72 transition-transform duration-200 motion-reduce:transition-none",
                    "lg:static lg:block lg:w-[256px] lg:shrink-0 lg:sticky lg:top-14 lg:h-[calc(100vh-3.5rem)] lg:translate-x-0 lg:z-10",
                    mobileOpen ? "translate-x-0 shadow-2xl" : "-translate-x-full hidden lg:block"
                )}
            >
                <div className="lg:hidden h-14 px-4 border-b border-[var(--color-border-default)] flex items-center justify-between gap-2">
                    <span className="text-sm font-sans font-bold text-[var(--color-text-primary)]">
                        {t("actions.contextManualLabel")}
                    </span>
                    <button
                        type="button"
                        onClick={() => onCloseMobile(true)}
                        aria-label={t("actions.closeMenu")}
                        className="min-h-11 min-w-11 chamfer-border-xs [--chamfer-border:var(--color-border-control)] [--chamfer-bg:#ffffff] hover:[--chamfer-bg:var(--color-surface-card)] hover:[--chamfer-border:var(--color-border-dark)] active:[--chamfer-bg:#e2e8f0] inline-flex items-center justify-center text-[var(--color-text-secondary)] hover:text-[var(--color-text-primary)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]"
                    >
                        <X className="w-4 h-4" aria-hidden="true" />
                    </button>
                </div>

                {treeBody}
            </nav>
        </>
    );
}
