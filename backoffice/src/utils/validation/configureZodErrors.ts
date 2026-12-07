import zod from "zod";
import { getCurrentLocale, MESSAGES, type AppLocale } from "@/i18n";

let zodConfigured = false;

function getValidationDict(locale: AppLocale = getCurrentLocale()) {
    return MESSAGES[locale].validation;
}

export function configureZodErrors(): void {
    if (zodConfigured) return;
    zodConfigured = true;

    zod.config({
        customError: (issue) => {
            const v = getValidationDict();

            if (issue.code === "invalid_type") {
                if (
                    issue.input === undefined ||
                    issue.input === null ||
                    (typeof issue.input === "number" && Number.isNaN(issue.input))
                ) {
                    return v.required;
                }
                if (issue.expected === "number" || issue.expected === "int") {
                    return v.validNumber;
                }
            }

            if (issue.code === "too_small") {
                if (issue.origin === "string") {
                    if (Number(issue.minimum) <= 1 || issue.input === "") {
                        return v.required;
                    }
                    return v.minChars.replace("{min}", String(issue.minimum));
                }
                if (issue.origin === "array") {
                    return Number(issue.minimum) <= 1
                        ? v.minItemsOne
                        : v.minItems.replace("{min}", String(issue.minimum));
                }
                if (issue.origin === "number" || issue.origin === "int") {
                    return v.minNumber.replace("{min}", String(issue.minimum));
                }
            }

            if (issue.code === "too_big") {
                if (issue.origin === "string") {
                    return v.maxChars.replace("{max}", String(issue.maximum));
                }
                if (issue.origin === "number" || issue.origin === "int") {
                    return v.maxNumber.replace("{max}", String(issue.maximum));
                }
            }

            if (issue.code === "invalid_format") {
                if (issue.format === "uuid") {
                    return issue.input === "" || issue.input == null
                        ? v.selectOption
                        : v.selectValidOption;
                }
                if (issue.format === "email") {
                    return v.validEmail;
                }
                if (issue.format === "url") {
                    return v.validUrl;
                }
                if (issue.format === "datetime") {
                    return v.validDateTime;
                }
            }

            if (issue.code === "invalid_value") {
                return issue.input === "" || issue.input == null
                    ? v.selectOption
                    : v.selectValidOption;
            }

            return undefined;
        },
    });
}
