import { useEffect, useLayoutEffect, useState, type FormEvent } from "react";
import type { PageProps } from "keycloakify/login/pages/PageProps";
import {
  useUserProfileForm,
  type FormFieldState,
} from "keycloakify/login/lib/useUserProfileForm";
import { kcSanitize } from "keycloakify/lib/kcSanitize";
import type { KcContext } from "../KcContext";
import type { I18n } from "../i18n";
import {
  User,
  Mail,
  Lock,
  BadgeCheck,
  FileText,
  Eye,
  EyeOff,
  ArrowRight,
} from "lucide-react";
import { AuthCardLayout } from "../components/AuthCardLayout";

type RegisterKcContext = Extract<KcContext, { pageId: "register.ftl" }>;
type FieldAttribute = FormFieldState["attribute"];

function getFieldLabel(attribute: FieldAttribute, i18n: I18n): string {
  switch (attribute.name) {
    case "firstName":
      return "First Name";
    case "lastName":
      return "Last Name";
    case "username":
      return "Username";
    case "email":
      return "Email";
    case "pilotLicense":
      return "Pilot License";
    case "password":
      return "Password";
    case "password-confirm":
      return "Confirm Password";
    default:
      return attribute.displayName
        ? i18n.advancedMsgStr(attribute.displayName)
        : attribute.name;
  }
}

function getFieldPlaceholder(attribute: FieldAttribute): string {
  switch (attribute.name) {
    case "firstName":
      return "Given name";
    case "lastName":
      return "Family name";
    case "username":
      return "pilot_username";
    case "email":
      return "name@company.com";
    case "pilotLicense":
      return "e.g. VN-RPAS-00123";
    case "password":
      return "Create a strong password";
    case "password-confirm":
      return "Re-enter your password";
    default:
      return "";
  }
}

function getFieldAutocomplete(attribute: FieldAttribute): string {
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

function renderFieldIcon(name: string) {
  switch (name) {
    case "firstName":
    case "lastName":
    case "username":
      return <User className="w-4 h-4" strokeWidth={1.75} />;
    case "email":
      return <Mail className="w-4 h-4" strokeWidth={1.75} />;
    case "pilotLicense":
      return <BadgeCheck className="w-4 h-4" strokeWidth={1.75} />;
    case "password":
    case "password-confirm":
      return <Lock className="w-4 h-4" strokeWidth={1.75} />;
    default:
      return <FileText className="w-4 h-4" strokeWidth={1.75} />;
  }
}

function formatPasswordPolicyHint(
  policies?: RegisterKcContext["passwordPolicies"]
): string | undefined {
  if (!policies) return undefined;

  const requirements: string[] = [];
  if (policies.upperCase) requirements.push("uppercase");
  if (policies.lowerCase) requirements.push("lowercase");
  if (policies.digits) requirements.push("number");
  if (policies.specialChars) requirements.push("symbol");

  if (!policies.length && requirements.length === 0) return undefined;

  const lengthPart = policies.length
    ? `Minimum ${policies.length} characters`
    : "Password requirements";

  if (requirements.length === 0) return `${lengthPart}.`;
  if (requirements.length === 1) {
    return `${lengthPart}, including ${requirements[0]}.`;
  }

  const head = requirements.slice(0, -1).join(", ");
  const tail = requirements[requirements.length - 1];
  return `${lengthPart}, including ${head}, and ${tail}.`;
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
    document.title = "Create Account | UTM System";
  }, []);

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

  const hasFieldErrors = formFieldStates.some(
    (f) => f.displayableErrors.length > 0
  );
  const showGlobalAlert = Boolean(
    message?.summary && (messagesPerField.exists("global") || !hasFieldErrors)
  );

  const passwordPolicyHint = formatPasswordPolicyHint(passwordPolicies);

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
      return;
    }
    setIsSubmitting(true);
  }

  function renderField(field: FormFieldState) {
    const { attribute, displayableErrors, valueOrValues } = field;
    const value = Array.isArray(valueOrValues)
      ? valueOrValues[0] ?? ""
      : valueOrValues;
    const hasError = displayableErrors.length > 0;
    const errorId = `input-error-${attribute.name}`;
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

    return (
      <div key={attribute.name} className="flex flex-col gap-1.5">
        <label
          htmlFor={attribute.name}
          className="text-[12px] font-semibold text-[#374151] leading-none"
        >
          {getFieldLabel(attribute, i18n)}
          {attribute.required && (
            <span className="text-red-600 ml-0.5" aria-hidden="true">
              *
            </span>
          )}
          {attribute.name === "pilotLicense" && !attribute.required && (
            <span className="text-[#6b7280] font-normal ml-1">(Optional)</span>
          )}
        </label>

        <div className="relative flex items-center">
          <span className="absolute left-3.5 text-[#6b7280] pointer-events-none">
            {renderFieldIcon(attribute.name)}
          </span>

          {isSelect ? (
            <select
              id={attribute.name}
              name={attribute.name}
              value={value}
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
              aria-invalid={hasError}
              aria-describedby={hasError ? errorId : undefined}
              className={`w-full bg-white border rounded-[4px] pl-10 pr-3.5 py-2.5 text-[14px] text-[#111827] outline-none transition-all shadow-[0px_1px_2px_0px_rgba(0,0,0,0.05)] ${
                hasError
                  ? "border-red-500 focus:border-red-600 focus:ring-1 focus:ring-red-600"
                  : "border-[#d1d5db] focus:border-[var(--utm-primary)] focus:ring-1 focus:ring-[var(--utm-primary)]"
              }`}
            >
              <option value=""></option>
              {selectOptions.map((opt) => (
                <option key={opt} value={opt}>
                  {attribute.annotations.inputOptionLabels?.[opt]
                    ? i18n.advancedMsgStr(
                        attribute.annotations.inputOptionLabels[opt]!
                      )
                    : opt}
                </option>
              ))}
            </select>
          ) : (
            <input
              id={attribute.name}
              name={attribute.name}
              type={inputType}
              value={value}
              readOnly={attribute.readOnly}
              placeholder={getFieldPlaceholder(attribute)}
              autoComplete={getFieldAutocomplete(attribute)}
              aria-invalid={hasError}
              aria-describedby={
                hasError
                  ? errorId
                  : isPassword && passwordPolicyHint
                  ? "password-policy-hint"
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
              className={`w-full border rounded-[4px] pl-10 ${
                isPasswordField ? "pr-10" : "pr-3.5"
              } py-2.5 text-[14px] text-[#111827] placeholder-[#9ca3af] outline-none transition-all shadow-[0px_1px_2px_0px_rgba(0,0,0,0.05)] ${
                attribute.readOnly ? "bg-slate-50" : "bg-white"
              } ${
                hasError
                  ? "border-red-500 focus:border-red-600 focus:ring-1 focus:ring-red-600"
                  : "border-[#d1d5db] focus:border-[var(--utm-primary)] focus:ring-1 focus:ring-[var(--utm-primary)]"
              }`}
            />
          )}

          {isPasswordField && (
            <button
              type="button"
              onClick={() =>
                isPassword
                  ? setShowPassword((prev) => !prev)
                  : setShowConfirmPassword((prev) => !prev)
              }
              className="absolute right-2 w-8 h-8 rounded flex items-center justify-center text-[#6b7280] hover:text-[var(--utm-primary)] transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-slate-500"
              aria-label={isRevealed ? "Hide password" : "Show password"}
              aria-controls={attribute.name}
            >
              {isRevealed ? (
                <EyeOff className="w-4 h-4" strokeWidth={1.75} />
              ) : (
                <Eye className="w-4 h-4" strokeWidth={1.75} />
              )}
            </button>
          )}
        </div>

        {isPassword && passwordPolicyHint && (
          <p
            id="password-policy-hint"
            className="text-[11px] text-[#6b7280] leading-snug"
          >
            {passwordPolicyHint}
          </p>
        )}

        {hasError && (
          <p
            id={errorId}
            role="alert"
            aria-live="polite"
            className="text-[12px] text-red-600 leading-snug"
          >
            {displayableErrors.map((err, idx) => (
              <span key={idx} className="block">
                {err.errorMessage}
              </span>
            ))}
          </p>
        )}
      </div>
    );
  }

  const termsServerError = messagesPerField.existsError("termsAccepted")
    ? messagesPerField.get("termsAccepted")
    : undefined;
  const showTermsError =
    Boolean(termsServerError) || (termsTouched && termsAcceptanceRequired && !areTermsAccepted);

  return (
    <AuthCardLayout
      resourcesPath={url.resourcesPath}
      title="Create Account"
      subtitle="Register an operator account for UTM airspace access"
      maxWidthClass="max-w-[520px]"
      alert={
        showGlobalAlert && message?.summary
          ? { type: message.type ?? "info", html: message.summary }
          : undefined
      }
      footer={
        <p>
          Already have an account?{" "}
          <a
            href={url.loginUrl}
            className="font-semibold text-[var(--utm-primary)] hover:text-[var(--utm-primary-hover)] underline underline-offset-2 transition-colors rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-slate-500"
          >
            Sign in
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
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
            {firstNameField && renderField(firstNameField)}
            {lastNameField && renderField(lastNameField)}
          </div>
        )}

        {middleFields.map(renderField)}
        {passwordFields.map(renderField)}

        {termsAcceptanceRequired && (
          <div className="flex flex-col gap-2 pt-1">
            <div className="p-3 bg-slate-50 border border-[#e5e7eb] rounded-[4px] text-[12px] text-[#4b5563]">
              <p className="font-semibold text-[#374151] mb-1">
                {i18n.msg("termsTitle")}
              </p>
              <div id="kc-registration-terms-text">{i18n.msg("termsText")}</div>
            </div>
            <label
              htmlFor="termsAccepted"
              className="flex items-center gap-2 text-[12px] font-medium text-[#4b5563] cursor-pointer"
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
                className="w-4 h-4 rounded border-gray-300 text-[var(--utm-primary)] focus:ring-[var(--utm-primary)]"
              />
              <span>{i18n.msg("acceptTerms")}</span>
            </label>
            {showTermsError && (
              <p
                id="input-error-terms-accepted"
                role="alert"
                aria-live="polite"
                className="text-[12px] text-red-600 leading-snug"
              >
                {termsServerError ? (
                  <span
                    dangerouslySetInnerHTML={{
                      __html: kcSanitize(termsServerError),
                    }}
                  />
                ) : (
                  "Please accept the terms and conditions."
                )}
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
              className="g-recaptcha group relative w-full h-[44px] bg-[var(--utm-primary)] hover:bg-[var(--utm-primary-hover)] active:bg-[var(--utm-primary-active)] text-white flex items-center justify-center gap-2 font-semibold text-[14px] tracking-[0.35px] transition-colors cursor-pointer disabled:opacity-75 disabled:cursor-not-allowed shadow-[0px_1px_3px_0px_rgba(0,0,0,0.1),0px_1px_2px_-1px_rgba(0,0,0,0.1)]"
              style={{
                clipPath:
                  "polygon(0 0, calc(100% - 12px) 0, 100% 12px, 100% 100%, 12px 100%, 0 calc(100% - 12px))",
              }}
            >
              <span>
                {isSubmitting ? "Creating Account..." : "Create Account"}
              </span>
              {!isSubmitting && (
                <ArrowRight
                  className="w-4 h-4 transition-transform group-hover:translate-x-0.5"
                  strokeWidth={2}
                />
              )}
            </button>
          ) : (
            <button
              type="submit"
              id="kc-register"
              disabled={isSubmitting}
              className="group relative w-full h-[44px] bg-[var(--utm-primary)] hover:bg-[var(--utm-primary-hover)] active:bg-[var(--utm-primary-active)] text-white flex items-center justify-center gap-2 font-semibold text-[14px] tracking-[0.35px] transition-colors cursor-pointer disabled:opacity-75 disabled:cursor-not-allowed shadow-[0px_1px_3px_0px_rgba(0,0,0,0.1),0px_1px_2px_-1px_rgba(0,0,0,0.1)]"
              style={{
                clipPath:
                  "polygon(0 0, calc(100% - 12px) 0, 100% 12px, 100% 100%, 12px 100%, 0 calc(100% - 12px))",
              }}
            >
              <span>
                {isSubmitting ? "Creating Account..." : "Create Account"}
              </span>
              {!isSubmitting && (
                <ArrowRight
                  className="w-4 h-4 transition-transform group-hover:translate-x-0.5"
                  strokeWidth={2}
                />
              )}
            </button>
          )}
        </div>
      </form>
    </AuthCardLayout>
  );
}
