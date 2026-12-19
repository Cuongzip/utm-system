import type { ReactNode } from "react";
import Link from "next/link";
import { ChamferButton } from "@/components/ui/ChamferButton";
import { cn } from "@/lib";

interface GuideRouteButtonProps {
    href: string;
    authenticated: boolean;
    variant?: "dark" | "outline";
    size?: "xs" | "sm" | "md";
    className?: string;
    children: ReactNode;
}

export function GuideRouteButton({
    href,
    authenticated,
    variant = "outline",
    size = "xs",
    className,
    children,
}: GuideRouteButtonProps) {
    // Use native anchor when unauthenticated so Next.js does not background-prefetch protected dashboard RSC routes (401).
    return (
        <ChamferButton
            href={href}
            nativeAnchor={!authenticated}
            variant={variant}
            size={size}
            clip={size === "xs" ? "xs" : "sm"}
            className={className}
        >
            {children}
        </ChamferButton>
    );
}

interface GuideInlineLinkProps {
    href: string;
    authenticated: boolean;
    variant?: "prose" | "utility";
    className?: string;
    children: ReactNode;
}

export function GuideInlineLink({
    href,
    authenticated,
    variant = "prose",
    className,
    children,
}: GuideInlineLinkProps) {
    const variantClass =
        variant === "utility"
            ? "min-h-11 xl:min-h-0 py-1.5 px-1.5 -mx-1.5 inline-flex items-center gap-1.5 text-[13px] font-sans text-[var(--color-text-muted)] hover:text-[var(--color-text-primary)] hover:bg-[var(--color-surface-card)]/70 active:bg-slate-200/75 no-underline transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded-[3px]"
            : "inline-flex items-center min-h-11 lg:min-h-0 text-sm font-sans font-semibold text-[var(--color-text-primary)] underline decoration-[var(--color-border-control)] underline-offset-4 hover:decoration-[var(--color-accent-active)] hover:text-[var(--color-accent-hover)] active:bg-[var(--color-surface-card)]/70 transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded-[3px]";

    const combinedClass = cn(variantClass, className);

    if (!authenticated) {
        return (
            <a href={href} className={combinedClass}>
                {children}
            </a>
        );
    }

    return (
        <Link href={href} prefetch={false} className={combinedClass}>
            {children}
        </Link>
    );
}
