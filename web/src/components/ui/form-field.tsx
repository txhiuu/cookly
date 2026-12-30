import type { ReactNode } from "react";
import { cn } from "@/lib/cn";

export interface FormFieldProps {
  label: string;
  htmlFor: string;
  required?: boolean;
  hint?: string;
  error?: string;
  className?: string;
  children: ReactNode;
}

export function getFormFieldDescribedBy(
  htmlFor: string,
  options: { hasError?: boolean; hasHint?: boolean; extraIds?: readonly (string | null | undefined)[] },
): string | undefined {
  const ids: string[] = [];
  if (options.hasError) {
    ids.push(`${htmlFor}-error`);
  } else if (options.hasHint) {
    ids.push(`${htmlFor}-hint`);
  }
  if (options.extraIds) {
    for (const extra of options.extraIds) {
      if (extra && extra.trim()) {
        ids.push(extra.trim());
      }
    }
  }
  return ids.length > 0 ? ids.join(" ") : undefined;
}

export function FormField({
  label,
  htmlFor,
  required = false,
  hint,
  error,
  className,
  children,
}: FormFieldProps) {
  const hintId = hint ? `${htmlFor}-hint` : undefined;
  const errorId = error ? `${htmlFor}-error` : undefined;

  return (
    <div className={cn("flex flex-col gap-1.5", className)}>
      <label
        htmlFor={htmlFor}
        className="text-sm font-semibold text-text-primary"
      >
        {label}
        {required && (
          <span className="ml-1 text-danger" aria-hidden="true">
            *
          </span>
        )}
      </label>

      {children}

      {hint && !error && (
        <p id={hintId} className="text-xs leading-relaxed text-text-muted">
          {hint}
        </p>
      )}

      {error && (
        <p
          id={errorId}
          role="alert"
          className="text-xs font-medium leading-relaxed text-danger"
        >
          {error}
        </p>
      )}
    </div>
  );
}
