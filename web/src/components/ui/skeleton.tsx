import type { HTMLAttributes } from "react";
import { cn } from "@/lib/cn";

export interface SkeletonProps extends HTMLAttributes<HTMLDivElement> {
  rounded?: "sm" | "md" | "lg" | "full";
}

const ROUNDED_CLASSES = {
  sm: "rounded-[8px]",
  md: "rounded-[var(--radius-control)]",
  lg: "rounded-[var(--radius-card)]",
  full: "rounded-full",
} as const;

export function Skeleton({
  rounded = "md",
  className,
  ...props
}: SkeletonProps) {
  return (
    <div
      aria-hidden="true"
      className={cn(
        "animate-pulse bg-border/65",
        ROUNDED_CLASSES[rounded],
        className,
      )}
      {...props}
    />
  );
}

export function RecipeCardSkeleton() {
  return (
    <div
      aria-hidden="true"
      className="overflow-hidden rounded-[var(--radius-card)] border border-border bg-surface p-4"
    >
      <Skeleton rounded="md" className="aspect-16/10 w-full" />
      <div className="mt-4 space-y-2.5">
        <Skeleton rounded="full" className="h-5 w-24" />
        <Skeleton className="h-6 w-4/5" />
        <Skeleton className="h-4 w-full" />
        <Skeleton className="h-4 w-2/3" />
      </div>
    </div>
  );
}
