"use client";

import React, { forwardRef } from "react";
import { cn } from "@/lib";

export interface FormInputProps extends React.InputHTMLAttributes<HTMLInputElement> {
    id: string;
    label?: string;
    labelRight?: React.ReactNode;
    error?: string;
    hint?: string;
    required?: boolean;
}

export const FormInput = forwardRef<HTMLInputElement, FormInputProps>(
    ({ id, label, labelRight, error, hint, required = false, className, ...props }, ref) => {
        return (
            <div className="form-group">
                {label && (
                    <div className="flex items-center justify-between">
                        <label className="form-label" htmlFor={id}>
                            {label}
                            {required && <span className="text-red-500 ml-1">*</span>}
                        </label>
                        {labelRight}
                    </div>
                )}
                <input
                    ref={ref}
                    id={id}
                    className={cn("form-input", error && "form-input-error", className)}
                    {...props}
                />
                {error && <span className="form-error-msg">{error}</span>}
                {!error && hint && <span className="form-error-msg tabular-nums">{hint}</span>}
            </div>
        );
    }
);

FormInput.displayName = "FormInput";
