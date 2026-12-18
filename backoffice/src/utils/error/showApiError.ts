import { toast } from "sonner";
import { getCurrentLocale, getMessages } from "@/i18n";
import { parseApiError, type ParsedApiError } from "./parseApiError";

export function showApiError(err: unknown, defaultMessage?: string): ParsedApiError {
    const fallback = defaultMessage ?? getMessages(getCurrentLocale()).common.unexpectedError;
    const parsed = parseApiError(err, fallback);

    const hasFieldErrors = Object.keys(parsed.fieldErrors).length > 0;
    if (hasFieldErrors || parsed.errorCode === "VALIDATION_FAILED") {
        return parsed;
    }

    if (parsed.description) {
        toast.error(parsed.cleanMessage, { description: parsed.description });
    } else {
        toast.error(parsed.cleanMessage);
    }
    return parsed;
}
