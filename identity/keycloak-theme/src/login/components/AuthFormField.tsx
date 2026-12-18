import type { ChangeEvent, FocusEvent, ReactNode, Ref } from "react";
import { kcSanitize } from "keycloakify/lib/kcSanitize";
import { ChevronDown, Eye, EyeOff } from "lucide-react";

export type FieldErrorItem =
  | string
  | {
      text: string;
      isHtml?: boolean;
    };

export interface SelectOptionItem {
  value: string;
  label: string;
}

export interface AuthFormFieldProps {
  id: string;
  name?: string;
  label: string;
  required?: boolean;
  optionalLabel?: string;
  labelRight?: ReactNode;
  kind?: "input" | "select";
  type?: string;
  value?: string;
  defaultValue?: string;
  onChange?: (e: ChangeEvent<HTMLInputElement | HTMLSelectElement>) => void;
  onBlur?: (e: FocusEvent<HTMLInputElement | HTMLSelectElement>) => void;
  placeholder?: string;
  autoComplete?: string;
  autoFocus?: boolean;
  readOnly?: boolean;
  disabled?: boolean;
  hint?: string;
  errors?: FieldErrorItem[];
  invalid?: boolean;
  externalDescribedBy?: string;
  showPasswordToggle?: boolean;
  isPasswordRevealed?: boolean;
  onTogglePassword?: () => void;
  showPasswordLabel?: string;
  hidePasswordLabel?: string;
  options?: SelectOptionItem[];
  inputRef?: Ref<HTMLInputElement>;
  selectRef?: Ref<HTMLSelectElement>;
}

export function AuthFormField({
  id,
  name,
  label,
  required = false,
  optionalLabel,
  labelRight,
  kind = "input",
  type = "text",
  value,
  defaultValue,
  onChange,
  onBlur,
  placeholder,
  autoComplete,
  autoFocus = false,
  readOnly = false,
  disabled = false,
  hint,
  errors,
  invalid = false,
  externalDescribedBy,
  showPasswordToggle = false,
  isPasswordRevealed = false,
  onTogglePassword,
  showPasswordLabel = "Show password",
  hidePasswordLabel = "Hide password",
  options = [],
  inputRef,
  selectRef,
}: AuthFormFieldProps) {
  const normalizedErrors = (errors ?? [])
    .map((err) => (typeof err === "string" ? { text: err, isHtml: false } : err))
    .filter((err) => err.text.trim().length > 0);

  const hasInlineErrors = normalizedErrors.length > 0;
  const isInvalid = Boolean(invalid || hasInlineErrors);
  const errorId = hasInlineErrors ? `input-error-${id}` : undefined;
  const hintId = hint ? `${id}-hint` : undefined;
  const describedBy =
    [errorId, externalDescribedBy, hintId].filter(Boolean).join(" ") || undefined;

  const fieldName = name ?? id;

  return (
    <div className="form-group">
      <div className="flex items-center justify-between gap-2">
        <label htmlFor={id} className="form-label">
          <span>{label}</span>
          {required && (
            <span
              className="text-[var(--color-status-alert-text)] ml-1"
              aria-hidden="true"
            >
              *
            </span>
          )}
          {optionalLabel && (
            <span className="text-[11px] font-normal text-[var(--color-text-muted)] ml-1.5">
              {optionalLabel}
            </span>
          )}
        </label>
        {labelRight}
      </div>

      <div className="relative flex items-center">
        {kind === "select" ? (
          <>
            <select
              ref={selectRef}
              id={id}
              name={fieldName}
              value={value}
              defaultValue={defaultValue}
              onChange={onChange}
              onBlur={onBlur}
              disabled={disabled || readOnly}
              required={required}
              aria-invalid={isInvalid}
              aria-describedby={describedBy}
              className={`form-select${isInvalid ? " form-input-error" : ""}`}
            >
              <option value="">{placeholder ?? ""}</option>
              {options.map((opt) => (
                <option key={opt.value} value={opt.value}>
                  {opt.label}
                </option>
              ))}
            </select>
            <ChevronDown
              className="pointer-events-none absolute right-3 top-1/2 -translate-y-1/2 w-3.5 h-3.5 text-[var(--color-text-muted)]"
              aria-hidden="true"
            />
          </>
        ) : (
          <>
            <input
              ref={inputRef}
              id={id}
              name={fieldName}
              type={type}
              value={value}
              defaultValue={defaultValue}
              onChange={onChange}
              onBlur={onBlur}
              placeholder={placeholder}
              autoComplete={autoComplete}
              autoFocus={autoFocus}
              readOnly={readOnly}
              disabled={disabled}
              required={required}
              aria-invalid={isInvalid}
              aria-describedby={describedBy}
              className={`form-input${showPasswordToggle ? " form-input-with-toggle" : ""}${
                isInvalid ? " form-input-error" : ""
              }`}
            />
            {showPasswordToggle && onTogglePassword && (
              <button
                type="button"
                onClick={onTogglePassword}
                disabled={disabled}
                aria-label={isPasswordRevealed ? hidePasswordLabel : showPasswordLabel}
                aria-pressed={isPasswordRevealed}
                aria-controls={id}
                className="absolute right-1.5 top-1/2 -translate-y-1/2 w-8 h-8 rounded-[4px] inline-flex items-center justify-center text-[var(--color-text-muted)] hover:text-[var(--color-text-primary)] hover:bg-[var(--color-surface-card)] transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] disabled:opacity-50 disabled:cursor-not-allowed"
              >
                {isPasswordRevealed ? (
                  <EyeOff className="w-4 h-4" strokeWidth={1.75} aria-hidden="true" />
                ) : (
                  <Eye className="w-4 h-4" strokeWidth={1.75} aria-hidden="true" />
                )}
              </button>
            )}
          </>
        )}
      </div>

      {hint && (
        <p id={hintId} className="form-hint-msg">
          {hint}
        </p>
      )}

      {hasInlineErrors && (
        <p id={errorId} role="alert" aria-live="polite" className="form-error-msg">
          {normalizedErrors.map((err, idx) =>
            err.isHtml ? (
              <span
                key={idx}
                className="block"
                dangerouslySetInnerHTML={{ __html: kcSanitize(err.text) }}
              />
            ) : (
              <span key={idx} className="block">
                {err.text}
              </span>
            )
          )}
        </p>
      )}
    </div>
  );
}
