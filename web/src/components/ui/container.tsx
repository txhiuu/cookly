import type { HTMLAttributes, ReactNode } from "react";
import { cn } from "@/lib/cn";

export interface ContainerProps extends HTMLAttributes<HTMLDivElement> {
  children: ReactNode;
  size?: "editorial" | "narrow" | "wide";
}

const CONTAINER_SIZES = {
  narrow: "max-w-3xl",
  editorial: "max-w-[82.5rem]",
  wide: "max-w-[85rem]",
} as const;

export function Container({
  children,
  size = "editorial",
  className,
  ...props
}: ContainerProps) {
  return (
    <div
      className={cn(
        "mx-auto w-full px-4 sm:px-6 lg:px-8",
        CONTAINER_SIZES[size],
        className,
      )}
      {...props}
    >
      {children}
    </div>
  );
}
