"use client";

import React from "react";
import { useTranslations } from "next-intl";
import * as AlertDialogPrimitive from "@radix-ui/react-alert-dialog";
import { Loader2 } from "lucide-react";
import { ChamferCard } from "./ChamferCard";
import { ChamferButton } from "./ChamferButton";

type ConfirmDialogTone = "default" | "danger";

interface ConfirmDialogProps {
    isOpen: boolean;
    onClose: () => void;
    onConfirm: () => void | Promise<void>;
    title: React.ReactNode;
    description: React.ReactNode;
    confirmText: string;
    loading?: boolean;
    tone?: ConfirmDialogTone;
    children?: React.ReactNode;
}

export function ConfirmDialog({
    isOpen,
    onClose,
    onConfirm,
    title,
    description,
    confirmText,
    loading = false,
    tone = "default",
    children,
}: ConfirmDialogProps) {
    const t = useTranslations("common");

    return (
        <AlertDialogPrimitive.Root open={isOpen} onOpenChange={(open) => !open && onClose()}>
            <AlertDialogPrimitive.Portal>
                <AlertDialogPrimitive.Overlay className="fixed inset-0 bg-[#0F172A]/50 z-[var(--z-confirm)] transition-opacity" />
                <div className="fixed inset-0 z-[var(--z-confirm)] flex items-center justify-center p-4 pointer-events-none">
                    <AlertDialogPrimitive.Content asChild>
                        <div
                            className="w-full max-w-md pointer-events-auto filter drop-shadow-xl"
                            onClick={(e) => e.stopPropagation()}
                        >
                            <ChamferCard size="lg" className="w-full">
                                <div className="p-5 flex flex-col gap-4">
                                    <div className="flex flex-col gap-1.5 text-left">
                                        <AlertDialogPrimitive.Title className="text-base font-bold text-[var(--color-text-primary)] leading-snug">
                                            {title}
                                        </AlertDialogPrimitive.Title>
                                        <AlertDialogPrimitive.Description className="text-xs text-[var(--color-text-secondary)] leading-relaxed">
                                            {description}
                                        </AlertDialogPrimitive.Description>
                                    </div>

                                    {children && (
                                        <div className="flex flex-col gap-3">{children}</div>
                                    )}

                                    <div className="flex flex-wrap items-center justify-end gap-2 pt-3 border-t border-[var(--color-border-subtle)]">
                                        <AlertDialogPrimitive.Cancel asChild>
                                            <ChamferButton
                                                variant="outline"
                                                size="sm"
                                                clip="sm"
                                                onClick={onClose}
                                                disabled={loading}
                                            >
                                                {t("cancel")}
                                            </ChamferButton>
                                        </AlertDialogPrimitive.Cancel>

                                        <AlertDialogPrimitive.Action asChild>
                                            <ChamferButton
                                                variant={tone === "danger" ? "danger" : "dark"}
                                                size="sm"
                                                clip="sm"
                                                onClick={async (e) => {
                                                    e.preventDefault();
                                                    await onConfirm();
                                                }}
                                                disabled={loading}
                                            >
                                                {loading ? (
                                                    <>
                                                        <Loader2
                                                            className="w-3.5 h-3.5 animate-spin"
                                                            aria-hidden="true"
                                                        />
                                                        <span>{t("processing")}</span>
                                                    </>
                                                ) : (
                                                    <span>{confirmText}</span>
                                                )}
                                            </ChamferButton>
                                        </AlertDialogPrimitive.Action>
                                    </div>
                                </div>
                            </ChamferCard>
                        </div>
                    </AlertDialogPrimitive.Content>
                </div>
            </AlertDialogPrimitive.Portal>
        </AlertDialogPrimitive.Root>
    );
}
