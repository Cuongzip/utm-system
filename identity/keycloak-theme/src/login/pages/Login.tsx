import { useEffect, useRef, useState, type FormEvent } from "react";
import type { PageProps } from "keycloakify/login/pages/PageProps";
import type { KcContext } from "../KcContext";
import type { I18n } from "../i18n";
import { ArrowRight } from "lucide-react";
import {
  AuthCardLayout,
  UtmCornerDecorationsTopLeft,
  UtmCornerDecorationsBottomRight,
  type AuthAlertBannerProps,
} from "../components/AuthCardLayout";
import { AuthFormField } from "../components/AuthFormField";
import { useAuthLocale } from "../utils/authLocale";
import {
  getAuthMessages,
  isCombinedCredentialError,
  translateServerMessage,
} from "../utils/authMessages";

export { UtmCornerDecorationsTopLeft, UtmCornerDecorationsBottomRight };

export default function Login(
  props: PageProps<Extract<KcContext, { pageId: "login.ftl" }>, I18n>
) {
  const { kcContext, i18n } = props;
  const {
    realm,
    url,
    usernameHidden,
    login,
    auth,
    messagesPerField,
    message,
    registrationDisabled,
    enableWebAuthnConditionalUI,
  } = kcContext;

  const locale = useAuthLocale(kcContext, i18n);
  const m = getAuthMessages(locale);

  const [username, setUsername] = useState(login.username ?? "");
  const [password, setPassword] = useState("");
  const [showPassword, setShowPassword] = useState(false);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [clientRequired, setClientRequired] = useState<{
    username: boolean;
    password: boolean;
  }>({ username: false, password: false });
  const [serverDirty, setServerDirty] = useState<{
    username: boolean;
    password: boolean;
  }>({ username: false, password: false });

  const usernameRef = useRef<HTMLInputElement>(null);
  const passwordRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    document.title = m.login.docTitle;
  }, [m.login.docTitle]);

  const serverHasUsernameOrPassword = messagesPerField.existsError(
    "username",
    "password"
  );
  const serverUsernameRaw = messagesPerField.existsError("username")
    ? messagesPerField.get("username")
    : "";
  const serverPasswordRaw = messagesPerField.existsError("password")
    ? messagesPerField.get("password")
    : "";
  const firstServerFieldErr = serverHasUsernameOrPassword
    ? messagesPerField.getFirstError("username", "password")
    : "";

  const isCombinedServerError =
    serverHasUsernameOrPassword &&
    ((Boolean(serverUsernameRaw) &&
      Boolean(serverPasswordRaw) &&
      serverUsernameRaw === serverPasswordRaw) ||
      isCombinedCredentialError(firstServerFieldErr));

  const usernameServerError =
    !isCombinedServerError && !serverDirty.username && serverUsernameRaw
      ? translateServerMessage(serverUsernameRaw, locale)
      : undefined;

  const passwordServerError =
    !isCombinedServerError && !serverDirty.password
      ? serverPasswordRaw
        ? translateServerMessage(serverPasswordRaw, locale)
        : usernameHidden && serverUsernameRaw
          ? translateServerMessage(serverUsernameRaw, locale)
          : undefined
      : undefined;

  const usernameErrors = clientRequired.username
    ? [m.validation.required]
    : usernameServerError
      ? [usernameServerError]
      : [];

  const passwordErrors = clientRequired.password
    ? [m.validation.required]
    : passwordServerError
      ? [passwordServerError]
      : [];

  let alertBanner: AuthAlertBannerProps | undefined;
  if (isCombinedServerError) {
    const rawCombined = firstServerFieldErr || message?.summary || "";
    if (rawCombined) {
      const translated = translateServerMessage(rawCombined, locale);
      alertBanner = {
        id: "kc-auth-alert",
        type: "error",
        text: translated.text,
        isHtml: translated.isHtml,
      };
    }
  } else if (!serverHasUsernameOrPassword && message?.summary) {
    const translated = translateServerMessage(message.summary, locale);
    alertBanner = {
      id: "kc-auth-alert",
      type: message.type ?? "info",
      text: translated.text,
      isHtml: translated.isHtml,
    };
  }

  const usernameInvalid =
    clientRequired.username ||
    Boolean(usernameServerError) ||
    (isCombinedServerError && !serverDirty.username && !usernameHidden);

  const passwordInvalid =
    clientRequired.password ||
    Boolean(passwordServerError) ||
    (isCombinedServerError && !serverDirty.password);

  const usernameLabel = !realm.loginWithEmailAllowed
    ? m.login.usernameLabel
    : !realm.registrationEmailAsUsername
      ? m.login.usernameOrEmailLabel
      : m.login.emailLabel;

  const usernamePlaceholder = !realm.loginWithEmailAllowed
    ? m.login.usernamePlaceholder
    : !realm.registrationEmailAsUsername
      ? m.login.usernameOrEmailPlaceholder
      : m.login.emailPlaceholder;

  function handleSubmit(e: FormEvent<HTMLFormElement>) {
    const missingUsername = !usernameHidden && username.trim().length === 0;
    const missingPassword = password.length === 0;

    if (missingUsername || missingPassword) {
      e.preventDefault();
      setClientRequired({
        username: missingUsername,
        password: missingPassword,
      });
      if (missingUsername) {
        usernameRef.current?.focus();
      } else {
        passwordRef.current?.focus();
      }
      return;
    }

    setIsSubmitting(true);
  }

  const footer =
    realm.registrationAllowed && !registrationDisabled ? (
      <p>
        {m.login.noAccount}{" "}
        <a
          href={url.registrationUrl}
          className="font-semibold text-[var(--color-accent)] hover:text-[var(--color-accent-hover)] underline underline-offset-2 transition-colors rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]"
        >
          {m.login.createAccount}
        </a>
      </p>
    ) : undefined;

  return (
    <AuthCardLayout
      resourcesPath={url.resourcesPath}
      locale={locale}
      title={m.login.title}
      subtitle={m.login.subtitle}
      maxWidthClass="max-w-[480px]"
      alert={alertBanner}
      footer={footer}
    >
      <form
        id="kc-form-login"
        action={url.loginAction}
        method="post"
        onSubmit={handleSubmit}
        noValidate
        className="flex flex-col gap-4"
      >
        {auth?.selectedCredential && (
          <input
            type="hidden"
            name="credentialId"
            value={auth.selectedCredential}
          />
        )}

        {!usernameHidden && (
          <AuthFormField
            inputRef={usernameRef}
            id="username"
            name="username"
            type="text"
            label={usernameLabel}
            value={username}
            placeholder={usernamePlaceholder}
            autoFocus
            autoComplete={enableWebAuthnConditionalUI ? "username webauthn" : "username"}
            required
            invalid={usernameInvalid}
            errors={usernameErrors}
            externalDescribedBy={
              isCombinedServerError && !serverDirty.username ? "kc-auth-alert" : undefined
            }
            onChange={(e) => {
              setUsername(e.target.value);
              if (clientRequired.username && e.target.value.trim().length > 0) {
                setClientRequired((prev) => ({ ...prev, username: false }));
              }
              if (!serverDirty.username) {
                setServerDirty((prev) => ({ ...prev, username: true }));
              }
            }}
          />
        )}

        <AuthFormField
          inputRef={passwordRef}
          id="password"
          name="password"
          type={showPassword ? "text" : "password"}
          label={m.login.passwordLabel}
          value={password}
          placeholder={m.login.passwordPlaceholder}
          autoComplete="current-password"
          required
          invalid={passwordInvalid}
          errors={passwordErrors}
          externalDescribedBy={
            isCombinedServerError && !serverDirty.password ? "kc-auth-alert" : undefined
          }
          showPasswordToggle
          isPasswordRevealed={showPassword}
          onTogglePassword={() => setShowPassword((prev) => !prev)}
          showPasswordLabel={m.login.showPassword}
          hidePasswordLabel={m.login.hidePassword}
          labelRight={
            realm.resetPasswordAllowed ? (
              <a
                href={url.loginResetCredentialsUrl}
                className="text-xs font-medium text-[var(--color-accent)] hover:text-[var(--color-accent-hover)] transition-colors leading-none rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]"
              >
                {m.login.forgotPassword}
              </a>
            ) : undefined
          }
          onChange={(e) => {
            setPassword(e.target.value);
            if (clientRequired.password && e.target.value.length > 0) {
              setClientRequired((prev) => ({ ...prev, password: false }));
            }
            if (!serverDirty.password) {
              setServerDirty((prev) => ({ ...prev, password: true }));
            }
          }}
        />

        {realm.rememberMe && !usernameHidden && (
          <div className="flex items-center gap-2 pt-0.5">
            <input
              id="rememberMe"
              name="rememberMe"
              type="checkbox"
              defaultChecked={!!login.rememberMe}
              className="form-checkbox"
            />
            <label
              htmlFor="rememberMe"
              className="text-[13px] font-medium text-[var(--color-text-secondary)] cursor-pointer select-none"
            >
              {m.login.rememberMe}
            </label>
          </div>
        )}

        <div className="pt-2">
          <button
            type="submit"
            name="login"
            id="kc-login"
            disabled={isSubmitting}
            className="group relative w-full h-[44px] bg-[var(--utm-primary)] hover:bg-[var(--utm-primary-hover)] active:bg-[var(--utm-primary-active)] text-white flex items-center justify-center gap-2 font-semibold text-[14px] tracking-[0.35px] transition-colors cursor-pointer disabled:opacity-75 disabled:cursor-not-allowed shadow-[0px_1px_3px_0px_rgba(0,0,0,0.1),0px_1px_2px_-1px_rgba(0,0,0,0.1)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-white focus-visible:bg-[var(--utm-primary-hover)]"
            style={{
              clipPath:
                "polygon(0 0, calc(100% - 12px) 0, 100% 12px, 100% 100%, 12px 100%, 0 calc(100% - 12px))",
            }}
          >
            <span>{isSubmitting ? m.login.submitting : m.login.submit}</span>
            {!isSubmitting && (
              <ArrowRight
                className="w-4 h-4 transition-transform group-hover:translate-x-0.5"
                strokeWidth={2}
                aria-hidden="true"
              />
            )}
          </button>
        </div>
      </form>
    </AuthCardLayout>
  );
}
