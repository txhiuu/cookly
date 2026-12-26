import { Check } from "lucide-react";
import { forwardRef, type InputHTMLAttributes } from "react";
import { cn } from "@/lib/cn";

export interface CheckboxProps
  extends Omit<InputHTMLAttributes<HTMLInputElement>, "type"> {
  label?: string;
  description?: string;
  invalid?: boolean;
}

export const Checkbox = forwardRef<HTMLInputElement, CheckboxProps>(
  function Checkbox(
    { label, description, invalid = false, disabled, className, ...props },
    ref,
  ) {
    const control = (
      <span className="relative inline-flex h-5 w-5 shrink-0 items-center justify-center">
        <input
          ref={ref}
          type="checkbox"
          disabled={disabled}
          aria-invalid={invalid || undefined}
          className={cn(
            "peer h-5 w-5 appearance-none rounded-[6px] border bg-surface transition-colors cursor-pointer",
            "focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta",
            "checked:border-sage-hover checked:bg-action-primary",
            "disabled:cursor-not-allowed disabled:bg-surface-tint disabled:opacity-60",
            invalid ? "border-danger" : "border-border hover:border-sage",
            className,
          )}
          {...props}
        />
        <Check
          className="pointer-events-none absolute h-3.5 w-3.5 stroke-[2.75] text-on-action-primary opacity-0 transition-opacity peer-checked:opacity-100"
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
  },
);
