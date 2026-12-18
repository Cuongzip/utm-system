"use client";

import React from "react";
import Link from "next/link";
import { cn } from "@/lib";

type ChamferButtonVariant = "dark" | "outline" | "danger";
type ChamferButtonSize = "xs" | "sm" | "md";
type ChamferButtonClip = "xs" | "sm";

interface ChamferButtonProps extends React.ButtonHTMLAttributes<HTMLButtonElement> {
    variant?: ChamferButtonVariant;
    size?: ChamferButtonSize;
    clip?: ChamferButtonClip;
    innerClassName?: string;
    href?: string;
    external?: boolean;
    nativeAnchor?: boolean;
    children: React.ReactNode;
}

const CLIP_CLASSES: Record<ChamferButtonClip, string> = {
    xs: "chamfer-xs",
    sm: "chamfer-sm",
};

const SIZE_CLASSES: Record<ChamferButtonSize, string> = {
    xs: "min-h-11 lg:min-h-0 lg:h-7 px-3 lg:px-2.5 text-xs gap-1",
    sm: "min-h-11 lg:min-h-0 lg:h-8 px-4 text-xs gap-1.5",
    md: "min-h-11 lg:h-10 px-5 text-sm gap-2",
};

const OUTLINE_INNER_SIZE_CLASSES: Record<ChamferButtonSize, string> = {
    xs: "min-h-[42px] lg:min-h-0 lg:h-[26px] px-3 lg:px-2.5 text-xs gap-1",
    sm: "min-h-[42px] lg:min-h-0 lg:h-[30px] px-4 text-xs gap-1.5",
    md: "min-h-[42px] lg:h-[38px] px-5 text-sm gap-2",
};

const SOLID_VARIANTS: Record<Exclude<ChamferButtonVariant, "outline">, string> = {
    dark: "bg-[var(--color-accent)] text-white hover:bg-[var(--color-accent-hover)] active:bg-[var(--color-accent-active)] focus-visible:bg-[var(--color-accent-hover)]",
    danger: "bg-[var(--color-danger)] text-white hover:bg-[var(--color-danger-hover)] active:bg-[var(--color-danger-active)] focus-visible:bg-[var(--color-danger-hover)]",
};

export function ChamferButton({
    variant = "dark",
    size = "sm",
    clip,
    innerClassName,
    href,
    external = false,
    nativeAnchor = false,
    className,
    disabled,
    type = "button",
    onClick,
    children,
    ...props
}: ChamferButtonProps) {
    const resolvedClip: ChamferButtonClip = clip ?? (size === "xs" ? "xs" : "sm");
    const clipClass = CLIP_CLASSES[resolvedClip];
    const sizeClass = SIZE_CLASSES[size];
    const linkClick = onClick as unknown as React.MouseEventHandler<HTMLAnchorElement> | undefined;

    if (variant === "outline") {
        const outlineWrapperClass = cn(
            "group relative p-[1px] inline-flex items-center justify-center transition-colors border-none font-semibold no-underline focus-visible:outline-none",
            "bg-[var(--color-border-control)] hover:bg-[var(--color-border-dark)]",
            clipClass,
            disabled && "opacity-45 cursor-not-allowed pointer-events-none",
            className
        );
        const outlineInner = (
            <span
                className={cn(
                    "w-full h-full inline-flex items-center justify-center bg-white group-hover:bg-[var(--color-surface-card)] group-active:bg-slate-200/80 group-focus-visible:ring-2 group-focus-visible:ring-inset group-focus-visible:ring-[var(--color-accent)] text-[var(--color-text-primary)] transition-colors pointer-events-none",
                    clipClass,
                    OUTLINE_INNER_SIZE_CLASSES[size],
                    innerClassName
                )}
            >
                {children}
            </span>
        );

        if (href && !disabled) {
            if (external) {
                return (
                    <a
                        href={href}
                        target="_blank"
                        rel="noreferrer"
                        onClick={linkClick}
                        aria-label={props["aria-label"]}
                        title={props.title}
                        className={outlineWrapperClass}
                    >
                        {outlineInner}
                    </a>
                );
            }
            if (nativeAnchor) {
                return (
                    <a
                        href={href}
                        onClick={linkClick}
                        aria-label={props["aria-label"]}
                        title={props.title}
                        className={outlineWrapperClass}
                    >
                        {outlineInner}
                    </a>
                );
            }
            return (
                <Link
                    href={href}
                    onClick={linkClick}
                    aria-label={props["aria-label"]}
                    title={props.title}
                    className={outlineWrapperClass}
                >
                    {outlineInner}
                </Link>
            );
        }

        return (
            <button
                type={type}
                disabled={disabled}
                onClick={onClick}
                className={outlineWrapperClass}
                {...props}
            >
                {outlineInner}
            </button>
        );
    }

    const solidClass = cn(
        "inline-flex items-center justify-center transition-colors border-none font-semibold no-underline focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-white",
        clipClass,
        sizeClass,
        SOLID_VARIANTS[variant],
        disabled && "opacity-50 cursor-not-allowed pointer-events-none",
        className
    );

    if (href && !disabled) {
        if (external) {
            return (
                <a
                    href={href}
                    target="_blank"
                    rel="noreferrer"
                    onClick={linkClick}
                    aria-label={props["aria-label"]}
                    title={props.title}
                    className={solidClass}
                >
                    {children}
                </a>
            );
        }
        if (nativeAnchor) {
            return (
                <a
                    href={href}
                    onClick={linkClick}
                    aria-label={props["aria-label"]}
                    title={props.title}
                    className={solidClass}
                >
                    {children}
                </a>
            );
        }
        return (
            <Link
                href={href}
                onClick={linkClick}
                aria-label={props["aria-label"]}
                title={props.title}
                className={solidClass}
            >
                {children}
            </Link>
        );
    }

    return (
        <button type={type} disabled={disabled} onClick={onClick} className={solidClass} {...props}>
            {children}
        </button>
    );
}
