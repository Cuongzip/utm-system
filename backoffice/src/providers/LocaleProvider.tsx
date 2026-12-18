"use client";

import React, { useEffect, useRef } from "react";
import { NextIntlClientProvider } from "next-intl";
import { useQueryClient } from "@tanstack/react-query";
import { TooltipProvider } from "@/components/ui/Tooltip";
import { getMessages, markLocaleHydrated, useAppLocale } from "@/i18n";

export function LocaleProvider({ children }: { children: React.ReactNode }) {
    const locale = useAppLocale();
    const queryClient = useQueryClient();
    const prevLocaleRef = useRef(locale);

    useEffect(() => {
        markLocaleHydrated();
    }, []);

    useEffect(() => {
        document.documentElement.lang = locale;
        if (prevLocaleRef.current !== locale) {
            prevLocaleRef.current = locale;
            queryClient.invalidateQueries({
                predicate: (q) => q.queryKey[0] === "conflicts" && q.queryKey[2] === "advice",
            });
        }
    }, [locale, queryClient]);

    return (
        <NextIntlClientProvider
            locale={locale}
            messages={getMessages(locale)}
            timeZone="Asia/Ho_Chi_Minh"
        >
            <TooltipProvider>{children}</TooltipProvider>
        </NextIntlClientProvider>
    );
}
