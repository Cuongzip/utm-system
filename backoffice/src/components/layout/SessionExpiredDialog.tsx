"use client";

import { useEffect, useState } from "react";
import { useTranslations } from "next-intl";
import { LogIn } from "lucide-react";
import { ChamferButton, Modal } from "@/components/ui";
import {
    resetSessionExpiredNotice,
    SESSION_EXPIRED_EVENT,
    type SessionExpiredDetail,
} from "@/services/apiClient";

export function SessionExpiredDialog() {
    const t = useTranslations("common");
    const [detail, setDetail] = useState<SessionExpiredDetail | null>(null);

    useEffect(() => {
        const handleExpired = (event: Event) => {
            const customEvent = event as CustomEvent<SessionExpiredDetail>;
            setDetail(
                customEvent.detail ?? {
                    redirectUrl: "/",
                    message: t("sessionExpiredDesc"),
                }
            );
        };
        window.addEventListener(SESSION_EXPIRED_EVENT, handleExpired);
        return () => window.removeEventListener(SESSION_EXPIRED_EVENT, handleExpired);
    }, [t]);

    if (!detail) return null;

    const handleClose = () => {
        setDetail(null);
        resetSessionExpiredNotice();
    };

    const handleSignIn = () => {
        window.location.href = detail.redirectUrl || "/";
    };

    return (
        <Modal
            isOpen
            onClose={handleClose}
            title={t("sessionExpiredTitle")}
            maxWidth="440px"
            zIndexClass="z-[var(--z-emergency-modal)]"
            footer={
                <>
                    <ChamferButton variant="outline" size="sm" clip="sm" onClick={handleClose}>
                        {t("stayOnPage")}
                    </ChamferButton>
                    <ChamferButton variant="dark" size="sm" clip="sm" onClick={handleSignIn}>
                        <LogIn className="w-3.5 h-3.5" aria-hidden="true" />
                        <span>{t("signInAgain")}</span>
                    </ChamferButton>
                </>
            }
        >
            <p className="text-[13px] font-sans font-medium text-[var(--color-text-primary)] leading-relaxed">
                {t("sessionExpiredDesc")}
            </p>
        </Modal>
    );
}
