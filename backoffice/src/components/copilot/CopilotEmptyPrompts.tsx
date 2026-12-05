"use client";

import { useTranslations } from "next-intl";
import { Headset } from "lucide-react";

interface CopilotEmptyPromptsProps {
    quickPrompts: string[];
    onSelectPrompt: (prompt: string) => void;
}

export function CopilotEmptyPrompts({ quickPrompts, onSelectPrompt }: CopilotEmptyPromptsProps) {
    const t = useTranslations("copilot");

    return (
        <div className="my-auto flex flex-col gap-3 px-1">
            <div className="flex flex-col items-center gap-2 text-center">
                <div className="w-9 h-9 p-[1px] chamfer-xs bg-[var(--color-border-control)]">
                    <div className="w-full h-full chamfer-xs bg-white flex items-center justify-center text-[var(--color-accent)]">
                        <Headset className="w-4 h-4" aria-hidden="true" />
                    </div>
                </div>
                <p className="px-2 text-xs font-medium text-[var(--color-text-secondary)] leading-relaxed">
                    {t("emptyHeading")}
                </p>
            </div>
            <div className="flex flex-col gap-1.5">
                {quickPrompts.map((prompt) => (
                    <button
                        key={prompt}
                        type="button"
                        onClick={() => onSelectPrompt(prompt)}
                        className="text-left px-3 min-h-11 lg:min-h-0 py-2.5 chamfer-border-xs [--chamfer-bg:#ffffff] hover:[--chamfer-border:var(--color-border-dark)] hover:[--chamfer-bg:var(--color-surface-card)] text-xs text-[var(--color-text-secondary)] hover:text-[var(--color-text-primary)] transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]"
                    >
                        <span className="leading-snug block">{prompt}</span>
                    </button>
                ))}
            </div>
        </div>
    );
}
