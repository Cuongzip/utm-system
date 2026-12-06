import { useEffect, useState } from "react";
import type { PageProps } from "keycloakify/login/pages/PageProps";
import type { KcContext } from "../KcContext";
import type { I18n } from "../i18n";
import { Mail, Lock, Eye, EyeOff, ArrowRight } from "lucide-react";
import {
  AuthCardLayout,
  UtmCornerDecorationsTopLeft,
  UtmCornerDecorationsBottomRight,
} from "../components/AuthCardLayout";

export { UtmCornerDecorationsTopLeft, UtmCornerDecorationsBottomRight };

export default function Login(
  props: PageProps<Extract<KcContext, { pageId: "login.ftl" }>, I18n>
) {
  const { kcContext } = props;
  const {
    realm,
    url,
    usernameHidden,
    login,
    auth,
    messagesPerField,
    message,
    registrationDisabled,
  } = kcContext;

  const [showPassword, setShowPassword] = useState(false);
  const [isSubmitting, setIsSubmitting] = useState(false);

  useEffect(() => {
    document.title = "Sign In | UTM System";
  }, []);

  const hasFieldError = messagesPerField.existsError("username", "password");
  const fieldErrorMessage = hasFieldError
    ? messagesPerField.getFirstError("username", "password")
    : undefined;

  const displayMessage =
    message !== undefined && message.summary
      ? message.summary
      : fieldErrorMessage;

  const alertType: "error" | "success" | "warning" | "info" =
    (message && message.type === "error") || Boolean(fieldErrorMessage)
      ? "error"
      : message?.type ?? "info";

  const footer =
    realm.registrationAllowed && !registrationDisabled ? (
      <p>
        Don&apos;t have an account?{" "}
        <a
          href={url.registrationUrl}
          className="font-semibold text-[var(--utm-primary)] hover:text-[var(--utm-primary-hover)] underline underline-offset-2 transition-colors rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-slate-500"
        >
          Create account
        </a>
      </p>
    ) : undefined;

  return (
    <AuthCardLayout
      resourcesPath={url.resourcesPath}
      title="Welcome Back"
      maxWidthClass="max-w-[480px]"
      alert={displayMessage ? { type: alertType, html: displayMessage } : undefined}
      footer={footer}
    >
      <form
        id="kc-form-login"
        action={url.loginAction}
        method="post"
        onSubmit={() => setIsSubmitting(true)}
        className="flex flex-col gap-5"
      >
        {auth?.selectedCredential && (
          <input
            type="hidden"
            name="credentialId"
            value={auth.selectedCredential}
          />
        )}

        {!usernameHidden && (
          <div className="flex flex-col gap-1.5">
            <label
              htmlFor="username"
              className="text-[12px] font-semibold text-[#374151] leading-none"
            >
              Email or Username
            </label>
            <div className="relative flex items-center">
              <span className="absolute left-3.5 text-[#6b7280] pointer-events-none">
                <Mail className="w-4 h-4" strokeWidth={1.75} />
              </span>
              <input
                id="username"
                name="username"
                type="text"
                defaultValue={login.username ?? ""}
                placeholder="name@company.com"
                autoFocus
                autoComplete="username"
                required
                className="w-full bg-white border border-[#d1d5db] rounded-[4px] pl-10 pr-3.5 py-2.5 text-[14px] text-[#111827] placeholder-[#9ca3af] outline-none transition-all shadow-[0px_1px_2px_0px_rgba(0,0,0,0.05)] focus:border-[var(--utm-primary)] focus:ring-1 focus:ring-[var(--utm-primary)]"
              />
            </div>
          </div>
        )}

        <div className="flex flex-col gap-1.5">
          <div className="flex items-center justify-between">
            <label
              htmlFor="password"
              className="text-[12px] font-semibold text-[#374151] leading-none"
            >
              Password
            </label>
            {realm.resetPasswordAllowed && (
              <a
                href={url.loginResetCredentialsUrl}
                className="text-[12px] font-medium text-[var(--utm-primary)] hover:opacity-80 transition-opacity leading-none rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-slate-500"
              >
                Forgot password?
              </a>
            )}
          </div>
          <div className="relative flex items-center">
            <span className="absolute left-3.5 text-[#6b7280] pointer-events-none">
              <Lock className="w-4 h-4" strokeWidth={1.75} />
            </span>
            <input
              id="password"
              name="password"
              type={showPassword ? "text" : "password"}
              placeholder="Enter your password"
              autoComplete="current-password"
              required
              className="w-full bg-white border border-[#d1d5db] rounded-[4px] pl-10 pr-10 py-2.5 text-[14px] text-[#111827] placeholder-[#9ca3af] outline-none transition-all shadow-[0px_1px_2px_0px_rgba(0,0,0,0.05)] focus:border-[var(--utm-primary)] focus:ring-1 focus:ring-[var(--utm-primary)]"
            />
            <button
              type="button"
              onClick={() => setShowPassword(!showPassword)}
              className="absolute right-2 w-8 h-8 rounded flex items-center justify-center text-[#6b7280] hover:text-[var(--utm-primary)] transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-slate-500"
              aria-label={showPassword ? "Hide password" : "Show password"}
            >
              {showPassword ? (
                <EyeOff className="w-4 h-4" strokeWidth={1.75} />
              ) : (
                <Eye className="w-4 h-4" strokeWidth={1.75} />
              )}
            </button>
          </div>
        </div>

        {realm.rememberMe && !usernameHidden && (
          <div className="flex items-center gap-2">
            <input
              id="rememberMe"
              name="rememberMe"
              type="checkbox"
              defaultChecked={!!login.rememberMe}
              className="w-4 h-4 rounded border-gray-300 text-[var(--utm-primary)] focus:ring-[var(--utm-primary)]"
            />
            <label
              htmlFor="rememberMe"
              className="text-[12px] font-medium text-[#4b5563] cursor-pointer"
            >
              Remember me
            </label>
          </div>
        )}

        <div className="pt-2">
          <button
            type="submit"
            name="login"
            id="kc-login"
            disabled={isSubmitting}
            className="group relative w-full h-[44px] bg-[var(--utm-primary)] hover:bg-[var(--utm-primary-hover)] active:bg-[var(--utm-primary-active)] text-white flex items-center justify-center gap-2 font-semibold text-[14px] tracking-[0.35px] transition-colors cursor-pointer disabled:opacity-75 disabled:cursor-not-allowed shadow-[0px_1px_3px_0px_rgba(0,0,0,0.1),0px_1px_2px_-1px_rgba(0,0,0,0.1)]"
            style={{
              clipPath:
                "polygon(0 0, calc(100% - 12px) 0, 100% 12px, 100% 100%, 12px 100%, 0 calc(100% - 12px))",
            }}
          >
            <span>{isSubmitting ? "Signing In..." : "Sign In"}</span>
            {!isSubmitting && (
              <ArrowRight
                className="w-4 h-4 transition-transform group-hover:translate-x-0.5"
                strokeWidth={2}
              />
            )}
          </button>
        </div>
      </form>
    </AuthCardLayout>
  );
}
