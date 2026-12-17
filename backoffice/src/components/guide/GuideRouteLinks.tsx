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
    className?: string;
    children: ReactNode;
}

export function GuideInlineLink({
    href,
    authenticated,
    className,
    children,
}: GuideInlineLinkProps) {
    const sharedClass = cn(
        "min-h-11 lg:min-h-0 lg:h-7 px-2.5 chamfer-border-xs [--chamfer-border:var(--color-border-control)] [--chamfer-bg:#ffffff] hover:[--chamfer-bg:var(--color-surface-card)] hover:[--chamfer-border:var(--color-border-dark)] text-xs font-sans font-semibold text-[var(--color-text-secondary)] hover:text-[var(--color-text-primary)] inline-flex items-center justify-center no-underline transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]",
        className
    );

    if (!authenticated) {
        return (
            <a href={href} className={sharedClass}>
                {children}
            </a>
        );
    }

    return (
        <Link href={href} prefetch={false} className={sharedClass}>
            {children}
        </Link>
    );
}
