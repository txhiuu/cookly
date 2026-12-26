import type { HTMLAttributes, ReactNode } from "react";
import { cn } from "@/lib/cn";

export type HeadingVariant = "display" | "h1" | "h2" | "h3" | "section";
export type HeadingElement = "h1" | "h2" | "h3" | "h4" | "p";

const HEADING_CLASSES: Record<HeadingVariant, string> = {
  display: "typo-display text-text-primary",
  h1: "typo-h1 text-text-primary",
  h2: "typo-h2 text-text-primary",
  h3: "typo-h3 text-text-primary",
  section: "typo-section text-text-muted",
};

export interface HeadingProps extends HTMLAttributes<HTMLHeadingElement> {
  as?: HeadingElement;
  variant?: HeadingVariant;
  children: ReactNode;
}

export function Heading({
  as,
  variant = "h2",
  children,
  className,
  ...props
}: HeadingProps) {
  const Component =
    as ??
    (variant === "display"
      ? "h1"
      : variant === "section"
        ? "h2"
        : variant);

  return (
    <Component className={cn(HEADING_CLASSES[variant], className)} {...props}>
      {children}
    </Component>
  );
}

export type TextVariant =
  | "body-lg"
  | "body"
  | "body-sm"
  | "metadata"
  | "caption";

const TEXT_CLASSES: Record<TextVariant, string> = {
  "body-lg": "typo-body-lg text-text-primary",
  body: "typo-body text-text-primary",
  "body-sm": "typo-body-sm text-text-primary",
  metadata: "typo-metadata",
  caption: "typo-caption",
};

export interface TextProps extends HTMLAttributes<HTMLElement> {
  as?: "p" | "span" | "div";
  variant?: TextVariant;
  tabularNums?: boolean;
  muted?: boolean;
  children: ReactNode;
}

export function Text({
  as: Component = "p",
  variant = "body",
  tabularNums = false,
  muted = false,
  children,
  className,
  ...props
}: TextProps) {
  return (
    <Component
      className={cn(
        TEXT_CLASSES[variant],
        muted && "text-text-secondary",
        tabularNums && "tabular-nums",
        className,
      )}
      {...props}
    >
      {children}
    </Component>
  );
}
