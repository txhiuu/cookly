import { forwardRef, type InputHTMLAttributes, type ReactNode } from "react";
import { cn } from "@/lib/cn";

export interface InputProps extends InputHTMLAttributes<HTMLInputElement> {
  invalid?: boolean;
  leftIcon?: ReactNode;
  rightElement?: ReactNode;
}

export const Input = forwardRef<HTMLInputElement, InputProps>(function Input(
  {
    invalid = false,
    leftIcon,
    rightElement,
    className,
    type = "text",
    disabled,
    ...props
  },
  ref,
) {
  const stateClasses = cn(
    "w-full rounded-[var(--radius-control)] border bg-surface text-sm text-text-primary transition-colors",
    "placeholder:text-text-secondary/85",
    "focus-visible:outline-2 focus-visible:outline-offset-0 focus-visible:outline-terracotta",
    "disabled:cursor-not-allowed disabled:bg-surface-tint disabled:text-text-muted disabled:opacity-80",
    invalid
      ? "border-danger focus-visible:outline-danger"
      : "border-border hover:border-text-secondary/55",
  );

  if (!leftIcon && !rightElement) {
    return (
      <input
        ref={ref}
        type={type}
        disabled={disabled}
        aria-invalid={invalid || undefined}
        className={cn(stateClasses, "min-h-11 px-3.5 py-2.5", className)}
        {...props}
      />
    );
  }

  return (
    <div className="relative flex w-full items-center">
      {leftIcon && (
        <span
          className="pointer-events-none absolute left-3.5 inline-flex items-center text-text-secondary"
          aria-hidden="true"
        >
          {leftIcon}
        </span>
      )}
      <input
        ref={ref}
        type={type}
        disabled={disabled}
        aria-invalid={invalid || undefined}
        className={cn(
          stateClasses,
          "min-h-11 py-2.5",
          leftIcon ? "pl-10" : "pl-3.5",
          rightElement ? "pr-11" : "pr-3.5",
          className,
        )}
        {...props}
      />
      {rightElement && (
        <span className="absolute right-2 inline-flex items-center">
          {rightElement}
        </span>
      )}
    </div>
  );
});
