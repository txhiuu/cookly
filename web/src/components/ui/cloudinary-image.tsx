"use client";

import { UtensilsCrossed } from "lucide-react";
import Image, { type ImageProps } from "next/image";
import { useState } from "react";
import { cn } from "@/lib/cn";

export type ImageAspectRatio = "16/9" | "4/3" | "3/2" | "1/1" | "auto";

const ASPECT_CLASSES: Record<ImageAspectRatio, string> = {
  "16/9": "aspect-video",
  "4/3": "aspect-4/3",
  "3/2": "aspect-3/2",
  "1/1": "aspect-square",
  auto: "",
};

const ALLOWED_CLOUDINARY_HOSTS = new Set(["res.cloudinary.com"]);

function isSafeImageSource(src: string | null | undefined): src is string {
  if (!src || typeof src !== "string") {
    return false;
  }
  const trimmed = src.trim();
  if (!trimmed) {
    return false;
  }
  if (trimmed.startsWith("/") && !trimmed.startsWith("//")) {
    return true;
  }
  if (trimmed.startsWith("data:image/svg+xml")) {
    return true;
  }
  try {
    const parsed = new URL(trimmed);
    return (
      parsed.protocol === "https:" && ALLOWED_CLOUDINARY_HOSTS.has(parsed.hostname)
    );
  } catch {
    return false;
  }
}

export interface CloudinaryImageProps
  extends Omit<ImageProps, "src" | "alt" | "fill" | "onError"> {
  src?: string | null;
  alt: string;
  aspectRatio?: ImageAspectRatio;
  fallbackLabel?: string;
  containerClassName?: string;
}

export function CloudinaryImage({
  src,
  alt,
  aspectRatio = "4/3",
  fallbackLabel = "Ảnh món ăn đang cập nhật",
  sizes = "(max-width: 640px) 100vw, (max-width: 1024px) 50vw, 33vw",
  width,
  height,
  className,
  containerClassName,
  priority,
  ...props
}: CloudinaryImageProps) {
  const [failedSrc, setFailedSrc] = useState<string | null>(null);
  const safeSrc = isSafeImageSource(src) ? src.trim() : null;
  const showFallback = !safeSrc || failedSrc === safeSrc;
  const useFill = aspectRatio !== "auto" || (!width && !height);
  const isInlineSvg = safeSrc?.startsWith("data:image/svg+xml") ?? false;

  return (
    <div
      className={cn(
        "relative overflow-hidden rounded-[var(--radius-control)] border border-border bg-surface-tint",
        ASPECT_CLASSES[aspectRatio],
        containerClassName,
      )}
    >
      {showFallback ? (
        <div
          role="img"
          aria-label={alt}
          className="flex h-full min-h-36 w-full flex-col items-center justify-center gap-2 bg-surface-tint px-4 py-6 text-center text-text-secondary"
        >
          <span
            className="flex h-11 w-11 items-center justify-center rounded-full bg-butter-tint text-text-primary"
            aria-hidden="true"
          >
            <UtensilsCrossed className="h-5 w-5" />
          </span>
          <span className="max-w-[20ch] text-xs font-medium text-text-muted">
            {fallbackLabel}
          </span>
        </div>
      ) : useFill ? (
        <Image
          src={safeSrc}
          alt={alt}
          fill
          sizes={sizes}
          priority={priority}
          unoptimized={isInlineSvg}
          onError={() => setFailedSrc(safeSrc)}
          className={cn("object-cover", className)}
          {...props}
        />
      ) : (
        <Image
          src={safeSrc}
          alt={alt}
          width={width}
          height={height}
          sizes={sizes}
          priority={priority}
          unoptimized={isInlineSvg}
          onError={() => setFailedSrc(safeSrc)}
          className={cn("h-auto w-full object-cover", className)}
          {...props}
        />
      )}
    </div>
  );
}
