/* eslint-disable @typescript-eslint/no-unused-vars */
import { i18nBuilder } from "keycloakify/login";
import type { ThemeName } from "../kc.gen";

/** @see: https://docs.keycloakify.dev/features/i18n */
const { useI18n, ofTypeI18n } = i18nBuilder
  .withThemeName<ThemeName>()
  .withCustomTranslations({
    en: {
      "error-user-attribute-required": "This field is required",
      "error-invalid-blank": "This field is required",
      "error-empty": "This field is required",
      "error-invalid-email": "Please enter a valid email address",
      invalidEmailMessage: "Please enter a valid email address",
      "error-invalid-length": "Must be between {1} and {2} characters",
      "error-invalid-length-too-short": "Must be at least {1} characters",
      "error-invalid-length-too-long": "Must be at most {2} characters",
      "error-pattern-no-match": "Invalid format",
      notAValidOption: "Please select a valid option",
      invalidPasswordConfirmMessage: "Passwords do not match",
      notMatchPasswordMessage: "Passwords do not match",
    },
  })
  .build();

type I18n = typeof ofTypeI18n;

export { useI18n, type I18n };
