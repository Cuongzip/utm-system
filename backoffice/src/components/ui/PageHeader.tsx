"use client";

import React from "react";
import Link from "next/link";
import { ArrowLeft } from "lucide-react";
import { cn } from "@/lib";
import { ContextualHelpTrigger } from "@/components/guide/ContextualHelpTrigger";
import { useContextualHelpOptional } from "@/providers/ContextualHelpProvider";
import { Tooltip } from "./Tooltip";

export interface PageHeaderBackAction {
    href?: string;
    onClick?: () => void;
    label: string;
    disabled?: boolean;
}

interface PageHeaderProps {
    title: string | React.ReactNode;
    badges?: React.ReactNode;
    backAction?: PageHeaderBackAction;
    children?: React.ReactNode;
}

const BACK_BTN_CLASS =
    "-ml-1.5 min-h-11 min-w-11 lg:min-h-0 lg:min-w-0 lg:w-8 lg:h-8 inline-flex items-center justify-center shrink-0 chamfer-xs bg-transparent hover:bg-slate-200/75 active:bg-slate-300/80 text-[var(--color-text-secondary)] hover:text-[var(--color-text-primary)] transition-colors cursor-pointer no-underline focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]";

export function PageHeader({ title, badges, backAction, children }: PageHeaderProps) {
    const helpContext = useContextualHelpOptional();
    const showRightActions = Boolean(children) || Boolean(helpContext);

    return (
        <div className="flex flex-wrap items-center justify-between gap-3 w-full">
            <div className="flex flex-wrap items-center gap-2.5 sm:gap-3 min-w-0">
                {backAction && (
                    <Tooltip content={backAction.label} side="bottom">
                        {backAction.href && !backAction.disabled ? (
                            <Link
                                href={backAction.href}
                                aria-label={backAction.label}
                                className={BACK_BTN_CLASS}
                            >
                                <ArrowLeft className="w-[18px] h-[18px]" aria-hidden="true" />
                            </Link>
                        ) : (
                            <button
                                type="button"
                                onClick={backAction.onClick}
                                disabled={backAction.disabled}
                                aria-label={backAction.label}
                                className={cn(
                                    BACK_BTN_CLASS,
                                    "disabled:opacity-45 disabled:cursor-not-allowed"
                                )}
                            >
                                <ArrowLeft className="w-[18px] h-[18px]" aria-hidden="true" />
                            </button>
                        )}
                    </Tooltip>
                )}
                <h1 className="text-xl sm:text-2xl font-sans font-bold text-[var(--color-text-primary)] tracking-tight leading-snug break-words">
                    {title}
                </h1>
                {badges && (
                    <div className="flex items-center gap-2 flex-wrap translate-y-[1px] sm:translate-y-[1.5px]">
                        {badges}
                    </div>
                )}
            </div>

            {showRightActions && (
                <div className="flex flex-wrap items-center gap-2 sm:gap-3">
                    {children}
                    <ContextualHelpTrigger className="hidden lg:inline-flex" />
                </div>
            )}
        </div>
    );
}
