import { forwardRef, type TextareaHTMLAttributes } from "react";
import { cn } from "@/lib/cn";

export interface TextareaProps
  extends TextareaHTMLAttributes<HTMLTextAreaElement> {
  invalid?: boolean;
}

export const Textarea = forwardRef<HTMLTextAreaElement, TextareaProps>(
  function Textarea({ invalid = false, rows = 4, className, ...props }, ref) {
    return (
      <textarea
        ref={ref}
        rows={rows}
        aria-invalid={invalid || undefined}
        className={cn(
          "w-full resize-y rounded-[var(--radius-control)] border bg-surface px-3.5 py-2.5 text-sm leading-relaxed text-text-primary transition-colors",
          "placeholder:text-text-secondary/85",
          "focus-visible:outline-2 focus-visible:outline-offset-0 focus-visible:outline-terracotta",
          "disabled:cursor-not-allowed disabled:bg-surface-tint disabled:text-text-muted disabled:opacity-80",
          invalid
            ? "border-danger focus-visible:outline-danger"
            : "border-border hover:border-text-secondary/55",
          className,
        )}
        {...props}
      />
    );
  },
);
