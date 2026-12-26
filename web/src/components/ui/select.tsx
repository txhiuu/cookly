import { ChevronDown } from "lucide-react";
import { forwardRef, type ReactNode, type SelectHTMLAttributes } from "react";
import { cn } from "@/lib/cn";

export interface SelectOption {
  label: string;
  value: string;
  disabled?: boolean;
}

export interface SelectProps extends SelectHTMLAttributes<HTMLSelectElement> {
  invalid?: boolean;
  options?: readonly SelectOption[];
  placeholder?: string;
  children?: ReactNode;
}

export const Select = forwardRef<HTMLSelectElement, SelectProps>(
  function Select(
    {
      invalid = false,
      options,
      placeholder,
      children,
      className,
      style,
      ...props
    },
    ref,
  ) {
    return (
      <div className="relative w-full">
        <select
          ref={ref}
          aria-invalid={invalid || undefined}
          style={{
            appearance: "none",
            WebkitAppearance: "none",
            MozAppearance: "none",
            ...style,
          }}
          className={cn(
            "min-h-11 w-full appearance-none rounded-[var(--radius-control)] border bg-surface py-2.5 pl-3.5 pr-10 text-sm text-text-primary transition-colors cursor-pointer",
            "focus-visible:outline-2 focus-visible:outline-offset-0 focus-visible:outline-terracotta",
            "disabled:cursor-not-allowed disabled:bg-surface-tint disabled:text-text-muted disabled:opacity-80",
            invalid
              ? "border-danger focus-visible:outline-danger"
              : "border-border hover:border-text-secondary/55",
            className,
          )}
          {...props}
        >
          {placeholder && (
            <option value="" disabled>
              {placeholder}
            </option>
          )}
          {options
            ? options.map((option) => (
                <option
                  key={option.value}
                  value={option.value}
                  disabled={option.disabled}
                >
                  {option.label}
                </option>
              ))
            : children}
        </select>

        <ChevronDown
          className="pointer-events-none absolute right-3.5 top-1/2 h-4 w-4 -translate-y-1/2 text-text-secondary"
          aria-hidden="true"
        />
      </div>
    );
  },
);
