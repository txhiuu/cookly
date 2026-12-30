import { Loader2 } from "lucide-react";
import { forwardRef, type ButtonHTMLAttributes, type ReactNode } from "react";
import { cn } from "@/lib/cn";

export type ButtonVariant =
  | "primary"
  | "secondary"
  | "outline"
  | "ghost"
  | "danger";

export type ButtonSize = "sm" | "md" | "lg";

const VARIANT_CLASSES: Record<ButtonVariant, string> = {
  primary:
    "border border-sage-hover/40 bg-action-primary text-on-action-primary shadow-soft hover:bg-action-primary-hover active:bg-action-primary-hover",
  secondary:
    "border border-terracotta-hover/40 bg-action-secondary text-on-action-secondary shadow-soft hover:bg-action-secondary-hover active:bg-action-secondary-hover",
  outline:
    "border border-border bg-surface text-text-primary hover:bg-surface-tint active:bg-surface-tint",
  ghost:
    "border border-transparent bg-transparent text-text-primary hover:bg-surface-tint active:bg-surface-tint",
  danger:
    "border border-danger-hover bg-danger text-on-danger shadow-soft hover:bg-danger-hover active:bg-danger-hover",
};

const SIZE_CLASSES: Record<ButtonSize, string> = {
  sm: "min-h-9 px-3.5 py-2 text-sm rounded-[var(--radius-control)] gap-1.5",
  md: "min-h-10.5 px-5 py-2.5 text-sm rounded-[var(--radius-control)] gap-2",
  lg: "min-h-12 px-6 py-3 text-base rounded-[var(--radius-control)] gap-2.5",
};

export function buttonVariants({
  variant = "primary",
  size = "md",
  fullWidth = false,
  className,
}: {
  variant?: ButtonVariant;
  size?: ButtonSize;
  fullWidth?: boolean;
  className?: string;
} = {}): string {
  return cn(
    "inline-flex items-center justify-center font-semibold tracking-tight transition-colors cursor-pointer select-none",
    "focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta",
    "disabled:cursor-not-allowed disabled:opacity-55",
    VARIANT_CLASSES[variant],
    SIZE_CLASSES[size],
    fullWidth && "w-full",
    className,
  );
}

export interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: ButtonVariant;
  size?: ButtonSize;
  isLoading?: boolean;
  loadingLabel?: string;
  fullWidth?: boolean;
  leftIcon?: ReactNode;
  rightIcon?: ReactNode;
}

export const Button = forwardRef<HTMLButtonElement, ButtonProps>(
  function Button(
    {
      variant = "primary",
      size = "md",
      isLoading = false,
      loadingLabel,
      fullWidth = false,
      leftIcon,
      rightIcon,
      disabled,
      type = "button",
      className,
      children,
      ...props
    },
    ref,
  ) {
    const isDisabled = Boolean(disabled || isLoading);

    return (
      <button
        ref={ref}
        type={type}
        disabled={isDisabled}
        aria-busy={isLoading || undefined}
        className={buttonVariants({ variant, size, fullWidth, className })}
        {...props}
      >
        {isLoading ? (
          <Loader2 className="h-4 w-4 shrink-0 animate-spin" aria-hidden="true" />
        ) : (
          leftIcon && (
            <span className="inline-flex shrink-0 items-center" aria-hidden="true">
              {leftIcon}
            </span>
          )
        )}
        <span>{isLoading && loadingLabel ? loadingLabel : children}</span>
        {!isLoading && rightIcon && (
          <span className="inline-flex shrink-0 items-center" aria-hidden="true">
            {rightIcon}
          </span>
        )}
      </button>
    );
  },
);
