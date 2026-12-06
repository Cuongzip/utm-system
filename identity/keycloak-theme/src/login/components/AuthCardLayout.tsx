import { useEffect, useRef, useState, type ReactNode } from "react";
import { kcSanitize } from "keycloakify/lib/kcSanitize";
import {
  AlertCircle,
  AlertTriangle,
  CheckCircle2,
  Info,
} from "lucide-react";

interface CornerDecorationsProps {
  color?: string;
  scale?: number;
}

export function UtmCornerDecorationsTopLeft({
  color = "var(--utm-primary, #334155)",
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
  color = "var(--utm-primary, #334155)",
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
  type: "error" | "success" | "warning" | "info";
  html: string;
}

export function AuthAlertBanner({ type, html }: AuthAlertBannerProps) {
  const isError = type === "error";
  const isSuccess = type === "success";
  const isWarning = type === "warning";

  return (
    <div
      className={`flex items-start gap-2.5 p-3 rounded text-[13px] leading-snug border ${
        isError
          ? "bg-red-50 text-red-700 border-red-200"
          : isSuccess
          ? "bg-emerald-50 text-emerald-700 border-emerald-200"
          : isWarning
          ? "bg-amber-50 text-amber-700 border-amber-200"
          : "bg-blue-50 text-blue-700 border-blue-200"
      }`}
      role="alert"
    >
      {isError ? (
        <AlertCircle
          className="w-4 h-4 shrink-0 mt-0.5 text-red-600"
          strokeWidth={1.75}
        />
      ) : isSuccess ? (
        <CheckCircle2
          className="w-4 h-4 shrink-0 mt-0.5 text-emerald-600"
          strokeWidth={1.75}
        />
      ) : isWarning ? (
        <AlertTriangle
          className="w-4 h-4 shrink-0 mt-0.5 text-amber-600"
          strokeWidth={1.75}
        />
      ) : (
        <Info
          className="w-4 h-4 shrink-0 mt-0.5 text-blue-600"
          strokeWidth={1.75}
        />
      )}
      <span
        dangerouslySetInnerHTML={{
          __html: kcSanitize(html),
        }}
      />
    </div>
  );
}

interface AuthCardLayoutProps {
  resourcesPath: string;
  title: string;
  subtitle?: string;
  maxWidthClass?: string;
  alert?: AuthAlertBannerProps;
  children: ReactNode;
  footer?: ReactNode;
}

export function AuthCardLayout({
  resourcesPath,
  title,
  subtitle,
  maxWidthClass = "max-w-[480px]",
  alert,
  children,
  footer,
}: AuthCardLayoutProps) {
  const cardRef = useRef<HTMLDivElement>(null);
  const [scale, setScale] = useState(0.72);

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
    <main className="relative min-h-screen w-full flex flex-col items-center justify-center px-4 py-10 sm:py-12 bg-[#f8fafc] overflow-x-hidden">
      <div className="absolute inset-0 pointer-events-none bg-[radial-gradient(ellipse_at_center,_var(--tw-gradient-stops))] from-slate-200/50 via-slate-100/20 to-transparent" />

      <div className="relative z-10 w-full flex items-center justify-center">
        <div ref={cardRef} className={`relative w-full ${maxWidthClass}`}>
          <UtmCornerDecorationsTopLeft scale={scale} />
          <UtmCornerDecorationsBottomRight scale={scale} />

          <div
            className="relative w-full bg-[#d1d5db] p-[1.5px] drop-shadow-[0px_8px_25px_rgba(0,0,0,0.06)]"
            style={{ clipPath: outerClipPath }}
          >
            <div
              className="relative w-full bg-white px-6 py-8 sm:px-10 sm:py-10 flex flex-col gap-6 sm:gap-7"
              style={{ clipPath: innerClipPath }}
            >
              <div className="flex items-center justify-start gap-3">
                <img
                  src={`${resourcesPath}/dist/images/utm-logo.webp`}
                  alt="UTM System"
                  className="w-10 h-10 object-contain shrink-0 select-none pointer-events-none"
                />
                <div className="flex flex-col">
                  <span className="text-[14px] font-bold tracking-[2.24px] uppercase text-[#111827] leading-tight">
                    UTM SYSTEM
                  </span>
                  <span className="text-[11px] font-medium tracking-[-0.275px] text-[#4b5563] leading-tight">
                    Unmanned Traffic Management
                  </span>
                </div>
              </div>

              <div className="flex flex-col pt-0.5">
                <h1 className="text-[26px] font-bold tracking-[-0.65px] text-[#111827] leading-tight">
                  {title}
                </h1>
                {subtitle && (
                  <p className="text-[13px] text-[#4b5563] mt-1 leading-snug">
                    {subtitle}
                  </p>
                )}
              </div>

              {alert && (
                <AuthAlertBanner type={alert.type} html={alert.html} />
              )}

              {children}

              {footer && (
                <div className="border-t border-[#e5e7eb] pt-5 text-center text-[13px] text-[#4b5563]">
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
