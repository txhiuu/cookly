import { forwardRef, type InputHTMLAttributes, type ReactNode } from "react";
import { cn } from "@/lib/cn";

export interface RadioProps
  extends Omit<InputHTMLAttributes<HTMLInputElement>, "type"> {
  label?: string;
  description?: string;
  invalid?: boolean;
}

export const Radio = forwardRef<HTMLInputElement, RadioProps>(function Radio(
  { label, description, invalid = false, disabled, className, ...props },
  ref,
) {
  const control = (
    <span className="relative inline-flex h-5 w-5 shrink-0 items-center justify-center">
      <input
        ref={ref}
        type="radio"
        disabled={disabled}
        className={cn(
          "peer h-5 w-5 appearance-none rounded-full border bg-surface transition-colors cursor-pointer",
          "focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta",
          "checked:border-sage-hover checked:bg-action-primary",
          "disabled:cursor-not-allowed disabled:bg-surface-tint disabled:opacity-60",
          invalid ? "border-danger" : "border-border hover:border-sage",
          className,
        )}
        {...props}
      />
      <span
        className="pointer-events-none absolute h-2 w-2 rounded-full bg-on-action-primary opacity-0 transition-opacity peer-checked:opacity-100"
        aria-hidden="true"
      />
    </span>
  );

  if (!label && !description) {
    return control;
  }

  return (
    <label
      className={cn(
        "inline-flex items-start gap-3 select-none",
        disabled ? "cursor-not-allowed opacity-70" : "cursor-pointer",
      )}
    >
      <span className="pt-0.5">{control}</span>
      <span className="flex flex-col gap-0.5">
        {label && (
          <span className="text-sm font-medium leading-snug text-text-primary">
            {label}
          </span>
        )}
        {description && (
          <span className="text-xs leading-relaxed text-text-muted">
            {description}
          </span>
        )}
      </span>
    </label>
  );
});

export interface RadioGroupProps {
  legend: string;
  children: ReactNode;
  error?: string;
  className?: string;
}

export function RadioGroup({
  legend,
  children,
  error,
  className,
}: RadioGroupProps) {
  return (
    <fieldset
      aria-invalid={Boolean(error) || undefined}
      className={cn("flex flex-col gap-2.5", className)}
    >
      <legend className="mb-1 text-sm font-semibold text-text-primary">
        {legend}
      </legend>
      {children}
      {error && (
        <p role="alert" className="text-xs font-medium text-danger">
          {error}
        </p>
      )}
    </fieldset>
  );
}
