import { ArrowUp, ChevronDown, Monitor } from "lucide-react";
import { cn } from "@/lib";
import { GuideInlineLink } from "./GuideRouteLinks";

export interface ResolvedGuideTocItem {
    readonly id: string;
    readonly label: string;
    readonly level: 2 | 3;
}

export interface ResolvedRelatedRoute {
    readonly href: string;
    readonly label: string;
}

interface GuideTocRailProps {
    sidebarAria: string;
    navAria: string;
    title: string;
    tocItems: readonly ResolvedGuideTocItem[];
    activeAnchorId: string;
    onSelectAnchor: (anchorId: string) => void;
    relatedRoutes: readonly ResolvedRelatedRoute[];
    authenticated: boolean;
    backToTopLabel: string;
    onBackToTop: () => void;
}

export function GuideTocRail({
    sidebarAria,
    navAria,
    title,
    tocItems,
    activeAnchorId,
    onSelectAnchor,
    relatedRoutes,
    authenticated,
    backToTopLabel,
    onBackToTop,
}: GuideTocRailProps) {
    return (
        <aside
            aria-label={sidebarAria}
            data-guide-right-sidebar="true"
            className="hidden xl:block w-[240px] shrink-0 sticky top-14 max-h-[calc(100vh-3.5rem)] overflow-y-auto utm-scroll py-8 pr-6"
        >
            <p className="text-[13px] font-sans font-bold text-[var(--color-text-primary)] mb-3">
                {title}
            </p>

            <nav aria-label={navAria}>
                <ul className="border-l border-[var(--color-border-default)] space-y-0.5">
                    {tocItems.map((item) => {
                        const isActive = activeAnchorId === item.id;
                        return (
                            <li key={item.id}>
                                <a
                                    href={`#${item.id}`}
                                    aria-current={isActive ? "location" : undefined}
                                    onClick={(event) => {
                                        event.preventDefault();
                                        onSelectAnchor(item.id);
                                    }}
                                    className={cn(
                                        "block py-1.5 leading-snug no-underline transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]",
                                        item.level === 2 ? "pl-3.5 text-sm" : "pl-6 text-[13px]",
                                        isActive
                                            ? "-ml-px border-l-2 border-[var(--color-accent-active)] text-[var(--color-text-primary)] font-semibold"
                                            : "text-[var(--color-text-muted)] hover:text-[var(--color-text-primary)]"
                                    )}
                                >
                                    {item.label}
                                </a>
                            </li>
                        );
                    })}
                </ul>
            </nav>

            <hr className="my-4 border-[var(--color-border-subtle)]" />

            <div className="space-y-1">
                {relatedRoutes.map((route) => (
                    <div key={route.href}>
                        <GuideInlineLink
                            href={route.href}
                            authenticated={authenticated}
                            variant="utility"
                        >
                            <Monitor className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />
                            <span>{route.label}</span>
                        </GuideInlineLink>
                    </div>
                ))}

                <button
                    type="button"
                    onClick={onBackToTop}
                    className="w-full py-1.5 px-1.5 -mx-1.5 inline-flex items-center gap-1.5 text-left text-[13px] font-sans text-[var(--color-text-muted)] hover:text-[var(--color-text-primary)] hover:bg-[var(--color-surface-card)]/70 active:bg-slate-200/75 transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded-[3px]"
                >
                    <ArrowUp className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />
                    <span>{backToTopLabel}</span>
                </button>
            </div>
        </aside>
    );
}

interface GuideMobileTocProps {
    toggleLabel: string;
    navAria: string;
    isOpen: boolean;
    onToggle: () => void;
    tocItems: readonly ResolvedGuideTocItem[];
    activeAnchorId: string;
    onSelectAnchor: (anchorId: string) => void;
    relatedRoutes?: readonly ResolvedRelatedRoute[];
    authenticated?: boolean;
}

export function GuideMobileToc({
    toggleLabel,
    navAria,
    isOpen,
    onToggle,
    tocItems,
    activeAnchorId,
    onSelectAnchor,
    relatedRoutes,
    authenticated = false,
}: GuideMobileTocProps) {
    const activeItem = tocItems.find((item) => item.id === activeAnchorId) ?? tocItems[0];

    return (
        <div className="xl:hidden mb-6 border border-[var(--color-border-control)] rounded-[4px] bg-[var(--color-surface-base)]/60">
            <button
                type="button"
                aria-expanded={isOpen}
                aria-controls="guide-mobile-toc-panel"
                onClick={onToggle}
                className="w-full min-h-11 px-3.5 py-2 flex items-center justify-between gap-3 text-left hover:bg-[var(--color-surface-card)] active:bg-slate-200/75 transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]"
            >
                <div className="min-w-0">
                    <span className="block text-xs font-sans font-semibold text-[var(--color-text-muted)]">
                        {toggleLabel}
                    </span>
                    {activeItem && (
                        <span className="block text-sm font-sans font-semibold text-[var(--color-text-primary)] truncate">
                            {activeItem.label}
                        </span>
                    )}
                </div>
                <ChevronDown
                    className={cn(
                        "w-4 h-4 text-[var(--color-text-secondary)] shrink-0 transition-transform duration-150 motion-reduce:transition-none",
                        isOpen && "rotate-180"
                    )}
                    aria-hidden="true"
                />
            </button>

            {isOpen && (
                <nav
                    id="guide-mobile-toc-panel"
                    aria-label={navAria}
                    className="border-t border-[var(--color-border-default)] bg-[var(--color-surface-panel)] px-3 py-2"
                >
                    <ul className="border-l border-[var(--color-border-default)] space-y-0.5">
                        {tocItems.map((item) => {
                            const isActive = activeAnchorId === item.id;
                            return (
                                <li key={item.id}>
                                    <a
                                        href={`#${item.id}`}
                                        aria-current={isActive ? "location" : undefined}
                                        onClick={(event) => {
                                            event.preventDefault();
                                            onSelectAnchor(item.id);
                                        }}
                                        className={cn(
                                            "min-h-11 lg:min-h-0 flex items-center py-1.5 no-underline transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]",
                                            item.level === 2
                                                ? "pl-3.5 text-sm"
                                                : "pl-6 text-[13px]",
                                            isActive
                                                ? "-ml-px border-l-2 border-[var(--color-accent-active)] text-[var(--color-text-primary)] font-semibold"
                                                : "text-[var(--color-text-secondary)] hover:text-[var(--color-text-primary)]"
                                        )}
                                    >
                                        <span>{item.label}</span>
                                    </a>
                                </li>
                            );
                        })}
                    </ul>

                    {relatedRoutes && relatedRoutes.length > 0 && (
                        <>
                            <hr className="my-2 border-[var(--color-border-subtle)]" />
                            <div className="space-y-0.5 px-1.5">
                                {relatedRoutes.map((route) => (
                                    <div key={route.href}>
                                        <GuideInlineLink
                                            href={route.href}
                                            authenticated={authenticated}
                                            variant="utility"
                                        >
                                            <Monitor
                                                className="w-3.5 h-3.5 shrink-0"
                                                aria-hidden="true"
                                            />
                                            <span>{route.label}</span>
                                        </GuideInlineLink>
                                    </div>
                                ))}
                            </div>
                        </>
                    )}
                </nav>
            )}
        </div>
    );
}
