"use client";

import { Eye, EyeOff } from "lucide-react";
import { forwardRef, useState } from "react";
import { Input, type InputProps } from "@/components/ui/input";

export interface PasswordInputProps extends Omit<InputProps, "type" | "rightElement"> {
  showLabel?: string;
  hideLabel?: string;
}

export const PasswordInput = forwardRef<HTMLInputElement, PasswordInputProps>(
  function PasswordInput(
    {
      showLabel = "Hiện mật khẩu",
      hideLabel = "Ẩn mật khẩu",
      disabled,
      ...props
    },
    ref,
  ) {
    const [visible, setVisible] = useState(false);

    return (
      <Input
        ref={ref}
        type={visible ? "text" : "password"}
        disabled={disabled}
        rightElement={
          <button
            type="button"
            disabled={disabled}
            aria-label={visible ? hideLabel : showLabel}
            aria-pressed={visible}
            onClick={() => setVisible((prev) => !prev)}
            className="inline-flex h-8 w-8 items-center justify-center rounded-[var(--radius-control)] text-text-secondary transition-colors hover:bg-surface-tint hover:text-text-primary focus-visible:outline-2 focus-visible:outline-terracotta disabled:cursor-not-allowed disabled:opacity-50"
          >
            {visible ? (
              <EyeOff className="h-4 w-4" aria-hidden="true" />
            ) : (
              <Eye className="h-4 w-4" aria-hidden="true" />
            )}
          </button>
        }
        {...props}
      />
    );
  },
);
