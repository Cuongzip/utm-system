import { createTranslator } from "next-intl";
import { enErrors } from "@/i18n/messages/en/errors";
import { getCurrentLocale, isLocaleMessagesLoaded, MESSAGES, type AppLocale } from "@/i18n";

type ErrorMessages = {
    errors: typeof enErrors.errors;
};

type ErrorTranslator = ReturnType<typeof createTranslator<ErrorMessages>>;

const enTranslator: ErrorTranslator = createTranslator({
    locale: "en",
    messages: { errors: enErrors.errors },
});

let viTranslator: ErrorTranslator | null = null;

function getErrorTranslator(locale: AppLocale): ErrorTranslator {
    if (locale === "vi" && isLocaleMessagesLoaded("vi")) {
        if (!viTranslator) {
            viTranslator = createTranslator({
                locale: "vi",
                messages: { errors: MESSAGES.vi.errors },
            });
        }
        return viTranslator;
    }
    return enTranslator;
}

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
        return getErrorTranslator(locale)(key, sanitizedParams);
    } catch {
        return undefined;
    }
}
