import { useEffect, useRef, useState, type ReactNode } from "react";
import { kcSanitize } from "keycloakify/lib/kcSanitize";
import {
  AlertCircle,
  AlertTriangle,
  CheckCircle2,
  Info,
} from "lucide-react";
import type { AuthLocale } from "../utils/authLocale";
import { getAuthMessages } from "../utils/authMessages";

interface CornerDecorationsProps {
  color?: string;
  scale?: number;
}

export function UtmCornerDecorationsTopLeft({
  color = "var(--color-accent, #334155)",
  scale = 1,
}: CornerDecorationsProps) {
  const width = 185 * scale;
  const height = 145 * scale;
  const top = -7.5 * scale;
  const left = -25 * scale;

  return (
    <svg
      className="absolute pointer-events-none select-none z-20"
      style={{
        width: `${width}px`,
        height: `${height}px`,
        top: `${top}px`,
        left: `${left}px`,
      }}
      viewBox="25 7.5 185 145"
      fill="none"
      xmlns="http://www.w3.org/2000/svg"
      aria-hidden="true"
    >
      <g stroke={color} strokeLinejoin="miter">
        <path d="M 25,67.5 L 70,7.5" strokeWidth="1.5" strokeLinecap="butt" />
        <path d="M 50,90 L 106.25,15" strokeWidth="3.5" strokeLinecap="butt" />
        <path d="M 104.5,15 L 210,15" strokeWidth="1.5" strokeLinecap="butt" />
        <path
          d="M 80,152.5 L 80,97.5 L 125,37.5 L 197.5,37.5"
          strokeWidth="1.2"
          strokeLinecap="butt"
        />
      </g>
    </svg>
  );
}

export function UtmCornerDecorationsBottomRight({
  color = "var(--color-accent, #334155)",
  scale = 1,
}: CornerDecorationsProps) {
  const width = 185 * scale;
  const height = 145 * scale;
  const bottom = -7.5 * scale;
  const right = -25 * scale;

  return (
    <svg
      className="absolute pointer-events-none select-none z-20"
      style={{
        width: `${width}px`,
        height: `${height}px`,
        bottom: `${bottom}px`,
        right: `${right}px`,
      }}
      viewBox="990 647.5 185 145"
      fill="none"
      xmlns="http://www.w3.org/2000/svg"
      aria-hidden="true"
    >
      <g stroke={color} strokeLinejoin="miter">
        <path
          d="M 1175,732.5 L 1130,792.5"
          strokeWidth="1.5"
          strokeLinecap="butt"
        />
        <path
          d="M 1150,710 L 1093.75,785"
          strokeWidth="3.5"
          strokeLinecap="butt"
        />
        <path
          d="M 1095.5,785 L 990,785"
          strokeWidth="1.5"
          strokeLinecap="butt"
        />
        <path
          d="M 1120,647.5 L 1120,702.5 L 1075,762.5 L 1002.5,762.5"
          strokeWidth="1.2"
          strokeLinecap="butt"
        />
      </g>
    </svg>
  );
}

export interface AuthAlertBannerProps {
  id?: string;
  type: "error" | "success" | "warning" | "info";
  text: string;
  isHtml?: boolean;
}

const ALERT_TONE_CLASSES: Record<AuthAlertBannerProps["type"], string> = {
  error:
    "bg-[var(--color-status-alert-bg)] text-[var(--color-status-alert-text)] border-[var(--color-status-alert-border)]",
  warning:
    "bg-[var(--color-status-connecting-bg)] text-[var(--color-status-connecting-text)] border-[var(--color-status-connecting-border)]",
  success:
    "bg-[var(--color-status-online-bg)] text-[var(--color-status-online-text)] border-[var(--color-status-online-border)]",
  info: "bg-[var(--color-status-offline-bg)] text-[var(--color-status-offline-text)] border-[var(--color-status-offline-border)]",
};

export function AuthAlertBanner({
  id,
  type,
  text,
  isHtml = false,
}: AuthAlertBannerProps) {
  const isError = type === "error";
  const isWarning = type === "warning";
  const isSuccess = type === "success";

  return (
    <div
      id={id}
      className={`flex items-start gap-2.5 px-3.5 py-2.5 rounded-[6px] border text-xs font-medium leading-relaxed ${ALERT_TONE_CLASSES[type]}`}
      role={isError || isWarning ? "alert" : "status"}
      aria-live={isError ? "assertive" : "polite"}
    >
      {isError ? (
        <AlertCircle
          className="w-4 h-4 shrink-0 mt-0.5"
          strokeWidth={1.75}
          aria-hidden="true"
        />
      ) : isSuccess ? (
        <CheckCircle2
          className="w-4 h-4 shrink-0 mt-0.5"
          strokeWidth={1.75}
          aria-hidden="true"
        />
      ) : isWarning ? (
        <AlertTriangle
          className="w-4 h-4 shrink-0 mt-0.5"
          strokeWidth={1.75}
          aria-hidden="true"
        />
      ) : (
        <Info
          className="w-4 h-4 shrink-0 mt-0.5"
          strokeWidth={1.75}
          aria-hidden="true"
        />
      )}
      {isHtml ? (
        <span
          className="min-w-0 flex-1"
          dangerouslySetInnerHTML={{
            __html: kcSanitize(text),
          }}
        />
      ) : (
        <span className="min-w-0 flex-1">{text}</span>
      )}
    </div>
  );
}

interface AuthCardLayoutProps {
  resourcesPath: string;
  locale: AuthLocale;
  onLocaleChange: (next: AuthLocale) => void;
  title: string;
  subtitle?: string;
  maxWidthClass?: string;
  alert?: AuthAlertBannerProps;
  children: ReactNode;
  footer?: ReactNode;
}

export function AuthCardLayout({
  resourcesPath,
  locale,
  onLocaleChange,
  title,
  subtitle,
  maxWidthClass = "max-w-[480px]",
  alert,
  children,
  footer,
}: AuthCardLayoutProps) {
  const cardRef = useRef<HTMLDivElement>(null);
  const [scale, setScale] = useState(0.72);
  const m = getAuthMessages(locale);

  useEffect(() => {
    if (!cardRef.current) return;
    const observer = new ResizeObserver((entries) => {
      for (const entry of entries) {
        const width = entry.contentRect.width;
        if (width > 0) {
          const calculatedScale = Math.min(
            0.85,
            Math.max(0.48, (width / 480) * 0.72)
          );
          setScale(calculatedScale);
        }
      }
    });

    observer.observe(cardRef.current);
    return () => observer.disconnect();
  }, []);

  const cutX = Number((56.25 * scale).toFixed(2));
  const cutY = Number((75 * scale).toFixed(2));
  const innerCutX = Number((cutX - 1).toFixed(2));
  const innerCutY = Number((cutY - 1).toFixed(2));

  const outerClipPath = `polygon(${cutX}px 0, calc(100% - ${cutX}px) 0, 100% ${cutY}px, 100% calc(100% - ${cutY}px), calc(100% - ${cutX}px) 100%, ${cutX}px 100%, 0 calc(100% - ${cutY}px), 0 ${cutY}px)`;
  const innerClipPath = `polygon(${innerCutX}px 0, calc(100% - ${innerCutX}px) 0, 100% ${innerCutY}px, 100% calc(100% - ${innerCutY}px), calc(100% - ${innerCutX}px) 100%, ${innerCutX}px 100%, 0 calc(100% - ${innerCutY}px), 0 ${innerCutY}px)`;

  return (
    <main className="relative min-h-screen w-full flex flex-col items-center justify-center px-4 py-10 sm:py-12 bg-[var(--color-surface-base)] overflow-x-hidden">
      <div className="relative z-10 w-full flex items-center justify-center">
        <div ref={cardRef} className={`relative w-full ${maxWidthClass}`}>
          <UtmCornerDecorationsTopLeft scale={scale} />
          <UtmCornerDecorationsBottomRight scale={scale} />

          <div
            className="relative w-full bg-[var(--color-border-strong)] p-[1.5px]"
            style={{ clipPath: outerClipPath }}
          >
            <div
              className="relative w-full bg-[var(--color-surface-panel)] px-6 py-8 sm:px-9 sm:py-9 flex flex-col gap-5 sm:gap-6"
              style={{ clipPath: innerClipPath }}
            >
              <div className="flex items-center justify-between gap-3">
                <div className="flex items-center gap-3 min-w-0">
                  <img
                    src={`${resourcesPath}/dist/images/utm-logo.webp`}
                    alt="UTM System"
                    className="w-10 h-10 object-contain shrink-0 select-none pointer-events-none"
                  />
                  <div className="flex flex-col min-w-0">
                    <span className="text-[14px] font-bold tracking-[2.24px] uppercase text-[var(--color-text-primary)] leading-tight truncate">
                      {m.brand.title}
                    </span>
                    <span className="text-[11px] font-medium text-[var(--color-text-muted)] leading-tight truncate">
                      {m.brand.subtitle}
                    </span>
                  </div>
                </div>

                <div
                  role="group"
                  aria-label={m.brand.languageSwitchAria}
                  className="inline-flex items-center gap-1 shrink-0"
                >
                  {(["en", "vi"] as const).map((lang) => {
                    const active = locale === lang;
                    return (
                      <button
                        key={lang}
                        type="button"
                        aria-pressed={active}
                        onClick={() => onLocaleChange(lang)}
                        className={`min-h-11 min-w-11 lg:min-h-0 lg:min-w-0 lg:h-8 px-2.5 font-mono text-xs font-semibold transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset ${
                          active
                            ? "chamfer-xs bg-[var(--color-accent)] hover:bg-[var(--color-accent-hover)] text-white focus-visible:ring-white"
                            : "chamfer-border-xs [--chamfer-border:var(--color-border-control)] [--chamfer-bg:#ffffff] hover:[--chamfer-bg:var(--color-surface-card)] hover:[--chamfer-border:var(--color-border-dark)] text-[var(--color-text-secondary)] focus-visible:ring-[var(--color-accent)]"
                        }`}
                      >
                        {lang === "en" ? m.brand.langEn : m.brand.langVi}
                      </button>
                    );
                  })}
                </div>
              </div>

              <div className="flex flex-col pt-0.5">
                <h1 className="text-[24px] font-bold tracking-[-0.02em] text-[var(--color-text-primary)] leading-tight">
                  {title}
                </h1>
                {subtitle && (
                  <p className="text-[13px] text-[var(--color-text-secondary)] mt-1 leading-snug">
                    {subtitle}
                  </p>
                )}
              </div>

              {alert && (
                <AuthAlertBanner
                  id={alert.id}
                  type={alert.type}
                  text={alert.text}
                  isHtml={alert.isHtml}
                />
              )}

              {children}

              {footer && (
                <div className="border-t border-[var(--color-border-subtle)] pt-5 text-center text-[13px] text-[var(--color-text-secondary)]">
                  {footer}
                </div>
              )}
            </div>
          </div>
        </div>
      </div>
    </main>
  );
}
