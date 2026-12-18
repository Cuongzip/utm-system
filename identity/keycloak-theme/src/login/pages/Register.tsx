import { useEffect, useLayoutEffect, useState, type FormEvent } from "react";
import type { PageProps } from "keycloakify/login/pages/PageProps";
import {
  useUserProfileForm,
  type FormFieldState,
} from "keycloakify/login/lib/useUserProfileForm";
import type { KcContext } from "../KcContext";
import type { I18n } from "../i18n";
import { ArrowRight } from "lucide-react";
import {
  AuthCardLayout,
  type AuthAlertBannerProps,
} from "../components/AuthCardLayout";
import { AuthFormField } from "../components/AuthFormField";
import { useAuthLocale, type AuthLocale } from "../utils/authLocale";
import {
  formatUserProfileFieldError,
  getAuthMessages,
  getRegisterFieldMeta,
  translateServerMessage,
} from "../utils/authMessages";

type RegisterKcContext = Extract<KcContext, { pageId: "register.ftl" }>;

function getFieldAutocomplete(attribute: FormFieldState["attribute"]): string {
  if (attribute.autocomplete) return attribute.autocomplete;
  switch (attribute.name) {
    case "firstName":
      return "given-name";
    case "lastName":
      return "family-name";
    case "username":
      return "username";
    case "email":
      return "email";
    case "password":
    case "password-confirm":
      return "new-password";
    default:
      return "off";
  }
}

function getFieldDisplayErrors(
  field: FormFieldState,
  locale: AuthLocale,
  passwordPolicies: RegisterKcContext["passwordPolicies"]
): string[] {
  const { attribute, displayableErrors, valueOrValues } = field;
  const value = Array.isArray(valueOrValues)
    ? valueOrValues[0] ?? ""
    : valueOrValues;

  const hasRequiredError = displayableErrors.some(
    (err) => err.source.type === "other" && err.source.rule === "requiredField"
  );

  const effectiveErrors =
    hasRequiredError && value === ""
      ? displayableErrors.filter(
          (err) =>
            err.source.type !== "passwordPolicy" &&
            !(
              err.source.type === "other" &&
              err.source.rule === "passwordConfirmMatchesPassword"
            )
        )
      : displayableErrors;

  const translatedErrors: string[] = [];
  for (const err of effectiveErrors) {
    const text = formatUserProfileFieldError(
      err,
      attribute,
      locale,
      passwordPolicies
    );
    if (!translatedErrors.includes(text)) {
      translatedErrors.push(text);
    }
  }
  return translatedErrors;
}

export default function Register(
  props: PageProps<RegisterKcContext, I18n>
) {
  const { kcContext, i18n } = props;
  const {
    url,
    messagesPerField,
    message,
    passwordPolicies,
    recaptchaRequired,
    recaptchaVisible,
    recaptchaSiteKey,
    recaptchaAction,
    termsAcceptanceRequired,
  } = kcContext;

  const locale = useAuthLocale(kcContext, i18n);
  const m = getAuthMessages(locale);

  const {
    formState: { formFieldStates, isFormSubmittable },
    dispatchFormAction,
  } = useUserProfileForm({
    kcContext,
    doMakeUserConfirmPassword: true,
    i18n,
  });

  const [showPassword, setShowPassword] = useState(false);
  const [showConfirmPassword, setShowConfirmPassword] = useState(false);
  const [areTermsAccepted, setAreTermsAccepted] = useState(false);
  const [termsTouched, setTermsTouched] = useState(false);
  const [isSubmitting, setIsSubmitting] = useState(false);

  useEffect(() => {
    document.title = m.register.docTitle;
  }, [m.register.docTitle]);

  useLayoutEffect(() => {
    if (!recaptchaRequired) return;
    const win = window as unknown as Record<string, unknown>;
    win["onSubmitRecaptcha"] = () => {
      const form = document.getElementById(
        "kc-register-form"
      ) as HTMLFormElement | null;
      form?.requestSubmit();
    };
    return () => {
      delete win["onSubmitRecaptcha"];
    };
  }, [recaptchaRequired]);

  const hiddenFields = formFieldStates.filter(
    (f) => f.attribute.annotations.inputType === "hidden"
  );
  const visibleFields = formFieldStates.filter(
    (f) => f.attribute.annotations.inputType !== "hidden"
  );

  const firstNameField = visibleFields.find(
    (f) => f.attribute.name === "firstName"
  );
  const lastNameField = visibleFields.find(
    (f) => f.attribute.name === "lastName"
  );
  const middleFields = visibleFields.filter(
    (f) =>
      f.attribute.name !== "firstName" &&
      f.attribute.name !== "lastName" &&
      f.attribute.name !== "password" &&
      f.attribute.name !== "password-confirm"
  );
  const passwordFields = visibleFields.filter(
    (f) =>
      f.attribute.name === "password" ||
      f.attribute.name === "password-confirm"
  );

  const termsServerErrorRaw = messagesPerField.existsError("termsAccepted")
    ? messagesPerField.get("termsAccepted")
    : undefined;
  const showTermsError =
    Boolean(termsServerErrorRaw) ||
    (termsTouched && Boolean(termsAcceptanceRequired) && !areTermsAccepted);

  const hasFieldErrors =
    formFieldStates.some((f) => f.displayableErrors.length > 0) ||
    Boolean(termsServerErrorRaw);

  const allInlineErrors = formFieldStates.flatMap((f) =>
    getFieldDisplayErrors(f, locale, passwordPolicies)
  );

  const translatedGlobalBanner = message?.summary
    ? translateServerMessage(message.summary, locale)
    : undefined;

  const isBannerDuplicatedInline = Boolean(
    translatedGlobalBanner &&
      !translatedGlobalBanner.isHtml &&
      allInlineErrors.includes(translatedGlobalBanner.text)
  );

  const showGlobalAlert = Boolean(
    translatedGlobalBanner &&
      (messagesPerField.exists("global") ||
        (!hasFieldErrors && !isBannerDuplicatedInline))
  );

  const alertBanner: AuthAlertBannerProps | undefined =
    showGlobalAlert && translatedGlobalBanner
      ? {
          id: "kc-auth-alert",
          type: message?.type ?? "info",
          text: translatedGlobalBanner.text,
          isHtml: translatedGlobalBanner.isHtml,
        }
      : undefined;

  function handleSubmit(e: FormEvent<HTMLFormElement>) {
    if (!isFormSubmittable || (termsAcceptanceRequired && !areTermsAccepted)) {
      e.preventDefault();
      setTermsTouched(true);
      for (const field of formFieldStates) {
        dispatchFormAction({
          action: "focus lost",
          name: field.attribute.name,
          fieldIndex: undefined,
        });
      }
      requestAnimationFrame(() => {
        const firstInvalid = document.querySelector<HTMLElement>(
          '#kc-register-form input[aria-invalid="true"], #kc-register-form select[aria-invalid="true"]'
        );
        firstInvalid?.focus();
      });
      return;
    }
    setIsSubmitting(true);
  }

  function renderField(field: FormFieldState) {
    const { attribute, valueOrValues } = field;
    const value = Array.isArray(valueOrValues)
      ? valueOrValues[0] ?? ""
      : valueOrValues;

    const translatedErrors = getFieldDisplayErrors(
      field,
      locale,
      passwordPolicies
    );

    const isPassword = attribute.name === "password";
    const isConfirmPassword = attribute.name === "password-confirm";
    const isPasswordField = isPassword || isConfirmPassword;
    const isRevealed = isPassword ? showPassword : showConfirmPassword;

    const inputType = isPasswordField
      ? isRevealed
        ? "text"
        : "password"
      : attribute.name === "email"
        ? "email"
        : "text";

    const selectOptions = attribute.validators.options?.options;
    const isSelect =
      attribute.annotations.inputType === "select" &&
      Array.isArray(selectOptions);

    const { label, placeholder } = getRegisterFieldMeta(attribute, locale, i18n);

    return (
      <AuthFormField
        key={attribute.name}
        id={attribute.name}
        name={attribute.name}
        kind={isSelect ? "select" : "input"}
        type={inputType}
        label={label}
        required={Boolean(attribute.required)}
        optionalLabel={
          attribute.name === "pilotLicense" && !attribute.required
            ? m.register.optionalTag
            : undefined
        }
        value={value}
        readOnly={Boolean(attribute.readOnly)}
        placeholder={isSelect ? m.register.selectPlaceholder : placeholder}
        autoComplete={getFieldAutocomplete(attribute)}
        errors={translatedErrors}
        showPasswordToggle={isPasswordField}
        isPasswordRevealed={isRevealed}
        onTogglePassword={() =>
          isPassword
            ? setShowPassword((prev) => !prev)
            : setShowConfirmPassword((prev) => !prev)
        }
        showPasswordLabel={m.login.showPassword}
        hidePasswordLabel={m.login.hidePassword}
        options={
          isSelect
            ? selectOptions.map((opt) => ({
                value: opt,
                label: attribute.annotations.inputOptionLabels?.[opt]
                  ? i18n.advancedMsgStr(
                      attribute.annotations.inputOptionLabels[opt]!
                    )
                  : opt,
              }))
            : undefined
        }
        onChange={(e) =>
          dispatchFormAction({
            action: "update",
            name: attribute.name,
            valueOrValues: e.target.value,
          })
        }
        onBlur={() =>
          dispatchFormAction({
            action: "focus lost",
            name: attribute.name,
            fieldIndex: undefined,
          })
        }
      />
    );
  }

  const termsErrorText = termsServerErrorRaw
    ? translateServerMessage(termsServerErrorRaw, locale).text
    : m.register.termsRequired;

  const submitButtonClipStyle = {
    clipPath:
      "polygon(0 0, calc(100% - 12px) 0, 100% 12px, 100% 100%, 12px 100%, 0 calc(100% - 12px))",
  };

  const submitButtonContent = (
    <>
      <span>
        {isSubmitting ? m.register.submitting : m.register.submit}
      </span>
      {!isSubmitting && (
        <ArrowRight
          className="w-4 h-4 transition-transform group-hover:translate-x-0.5"
          strokeWidth={2}
          aria-hidden="true"
        />
      )}
    </>
  );

  const submitButtonClass =
    "group relative w-full h-[44px] bg-[var(--utm-primary)] hover:bg-[var(--utm-primary-hover)] active:bg-[var(--utm-primary-active)] text-white flex items-center justify-center gap-2 font-semibold text-[14px] tracking-[0.35px] transition-colors cursor-pointer disabled:opacity-75 disabled:cursor-not-allowed shadow-[0px_1px_3px_0px_rgba(0,0,0,0.1),0px_1px_2px_-1px_rgba(0,0,0,0.1)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-white focus-visible:bg-[var(--utm-primary-hover)]";

  return (
    <AuthCardLayout
      resourcesPath={url.resourcesPath}
      locale={locale}
      title={m.register.title}
      subtitle={m.register.subtitle}
      maxWidthClass="max-w-[520px]"
      alert={alertBanner}
      footer={
        <p>
          {m.register.alreadyHaveAccount}{" "}
          <a
            href={url.loginUrl}
            className="font-semibold text-[var(--color-accent)] hover:text-[var(--color-accent-hover)] underline underline-offset-2 transition-colors rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]"
          >
            {m.register.signIn}
          </a>
        </p>
      }
    >
      <form
        id="kc-register-form"
        action={url.registrationAction}
        method="post"
        onSubmit={handleSubmit}
        noValidate
        className="flex flex-col gap-4"
      >
        {hiddenFields.map((field) => {
          const val = Array.isArray(field.valueOrValues)
            ? field.valueOrValues[0] ?? ""
            : field.valueOrValues;
          return (
            <input
              key={field.attribute.name}
              type="hidden"
              name={field.attribute.name}
              value={val}
            />
          );
        })}

        {(firstNameField || lastNameField) && (
          <div className="form-row-2">
            {firstNameField && renderField(firstNameField)}
            {lastNameField && renderField(lastNameField)}
          </div>
        )}

        {middleFields.map(renderField)}
        {passwordFields.map(renderField)}

        {termsAcceptanceRequired && (
          <div className="flex flex-col gap-2 pt-1">
            <div className="p-3 bg-[var(--color-surface-subtle)] border border-[var(--color-border-default)] rounded-[6px] text-xs text-[var(--color-text-secondary)]">
              <p className="font-semibold text-[var(--color-text-primary)] mb-1">
                {m.register.termsTitle}
              </p>
              <div id="kc-registration-terms-text">{i18n.msg("termsText")}</div>
            </div>
            <label
              htmlFor="termsAccepted"
              className="flex items-center gap-2 text-[13px] font-medium text-[var(--color-text-secondary)] cursor-pointer select-none"
            >
              <input
                type="checkbox"
                id="termsAccepted"
                name="termsAccepted"
                checked={areTermsAccepted}
                onChange={(e) => {
                  setAreTermsAccepted(e.target.checked);
                  setTermsTouched(true);
                }}
                aria-invalid={showTermsError}
                aria-describedby={
                  showTermsError ? "input-error-terms-accepted" : undefined
                }
                className="form-checkbox"
              />
              <span>{m.register.termsAccept}</span>
            </label>
            {showTermsError && (
              <p
                id="input-error-terms-accepted"
                role="alert"
                aria-live="polite"
                className="form-error-msg"
              >
                {termsErrorText}
              </p>
            )}
          </div>
        )}

        {recaptchaRequired &&
          (recaptchaVisible || recaptchaAction === undefined) && (
            <div className="pt-1">
              <div
                className="g-recaptcha"
                data-size="compact"
                data-sitekey={recaptchaSiteKey}
                data-action={recaptchaAction}
              />
            </div>
          )}

        <div className="pt-2">
          {recaptchaRequired &&
          !recaptchaVisible &&
          recaptchaAction !== undefined ? (
            <button
              type="submit"
              disabled={isSubmitting}
              data-sitekey={recaptchaSiteKey}
              data-callback="onSubmitRecaptcha"
              data-action={recaptchaAction}
              className={`g-recaptcha ${submitButtonClass}`}
              style={submitButtonClipStyle}
            >
              {submitButtonContent}
            </button>
          ) : (
            <button
              type="submit"
              id="kc-register"
              disabled={isSubmitting}
              className={submitButtonClass}
              style={submitButtonClipStyle}
            >
              {submitButtonContent}
            </button>
          )}
        </div>
      </form>
    </AuthCardLayout>
  );
}
