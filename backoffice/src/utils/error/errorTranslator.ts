import { createTranslator } from "next-intl";
import { enErrors } from "@/i18n/messages/en/errors";
import { viErrors } from "@/i18n/messages/vi/errors";
import { getCurrentLocale, type AppLocale } from "@/i18n";

type ErrorMessages = {
    errors: typeof enErrors.errors;
};

const translators: Record<AppLocale, ReturnType<typeof createTranslator<ErrorMessages>>> = {
    en: createTranslator({
        locale: "en",
        messages: { errors: enErrors.errors },
    }),
    vi: createTranslator({
        locale: "vi",
        messages: { errors: viErrors.errors },
    }),
};

type ErrorKey = `errors.${keyof ErrorMessages["errors"]}`;

export function translateError(
    errorCode: string,
    params: Record<string, unknown> = {},
    locale: AppLocale = getCurrentLocale()
): string | undefined {
    if (!(errorCode in enErrors.errors)) {
        return undefined;
    }

    const key = `errors.${errorCode as keyof ErrorMessages["errors"]}` as ErrorKey;

    const sanitizedParams: Record<string, string | number | Date> = {};
    for (const [k, v] of Object.entries(params)) {
        if (v !== undefined && v !== null) {
            sanitizedParams[k] =
                typeof v === "string" || typeof v === "number" || v instanceof Date ? v : String(v);
        }
    }

    try {
        return translators[locale](key, sanitizedParams);
    } catch {
        return undefined;
    }
}
