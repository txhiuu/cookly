import { Heart, Menu, Search, Share2, X } from "lucide-react";
import { forwardRef, type ButtonHTMLAttributes, type ReactNode } from "react";
import { cn } from "@/lib/cn";

export type IconButtonPreset =
  | "search"
  | "favorite"
  | "share"
  | "menu"
  | "close";

export type IconButtonVariant = "surface" | "ghost" | "primary" | "secondary";
export type IconButtonSize = "sm" | "md" | "lg";

const VARIANT_CLASSES: Record<IconButtonVariant, string> = {
  surface:
    "border border-border bg-surface text-text-primary shadow-soft hover:bg-surface-tint",
  ghost:
    "border border-transparent bg-transparent text-text-primary hover:bg-surface-tint",
  primary:
    "border border-sage-hover/40 bg-action-primary text-on-action-primary hover:bg-action-primary-hover",
  secondary:
    "border border-terracotta-hover/40 bg-action-secondary text-on-action-secondary hover:bg-action-secondary-hover",
};

const SIZE_CLASSES: Record<IconButtonSize, string> = {
  sm: "h-9 w-9",
  md: "h-10.5 w-10.5",
  lg: "h-11.5 w-11.5",
};

function renderPresetIcon(
  preset: IconButtonPreset | undefined,
  active: boolean,
): ReactNode {
  switch (preset) {
    case "search":
      return <Search className="h-4.5 w-4.5" aria-hidden="true" />;
    case "favorite":
      return (
        <Heart
          className={cn(
            "h-4.5 w-4.5 transition-colors",
            active && "fill-danger text-danger",
          )}
          aria-hidden="true"
        />
      );
    case "share":
      return <Share2 className="h-4.5 w-4.5" aria-hidden="true" />;
    case "menu":
      return <Menu className="h-5 w-5" aria-hidden="true" />;
    case "close":
      return <X className="h-4.5 w-4.5" aria-hidden="true" />;
    default:
      return null;
  }
}

export interface IconButtonProps
  extends Omit<ButtonHTMLAttributes<HTMLButtonElement>, "aria-label"> {
  "aria-label": string;
  preset?: IconButtonPreset;
  variant?: IconButtonVariant;
  size?: IconButtonSize;
  active?: boolean;
  children?: ReactNode;
}

export const IconButton = forwardRef<HTMLButtonElement, IconButtonProps>(
  function IconButton(
    {
      preset,
      variant = "surface",
      size = "md",
      active = false,
      type = "button",
      className,
      children,
      ...props
    },
    ref,
  ) {
    return (
      <button
        ref={ref}
        type={type}
        aria-pressed={preset === "favorite" || active ? active : undefined}
        className={cn(
          "inline-flex shrink-0 items-center justify-center rounded-full transition-colors cursor-pointer",
          "focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta",
          "disabled:cursor-not-allowed disabled:opacity-50",
          VARIANT_CLASSES[variant],
          SIZE_CLASSES[size],
          active && variant === "surface" && "border-terracotta/50 bg-terracotta-tint",
          className,
        )}
        {...props}
      >
        {children ?? renderPresetIcon(preset, active)}
      </button>
    );
  },
);
