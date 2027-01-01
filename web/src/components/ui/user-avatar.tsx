import { CloudinaryImage } from "@/components/ui/cloudinary-image";
import { cn } from "@/lib/cn";

export function getUserInitials(fullName: string | null | undefined): string {
  const trimmed = (fullName ?? "").trim();
  if (!trimmed) {
    return "CK";
  }
  const parts = trimmed.split(/\s+/).filter(Boolean);
  if (parts.length === 1) {
    return parts[0].slice(0, 2).toUpperCase();
  }
  return `${parts[0][0]}${parts[parts.length - 1][0]}`.toUpperCase();
}

const SIZE_CLASSES = {
  sm: { box: "h-8 w-8 text-xs", px: 32 },
  md: { box: "h-9 w-9 text-xs", px: 36 },
  lg: { box: "h-11 w-11 text-sm", px: 44 },
} as const;

export interface UserAvatarProps {
  fullName?: string | null;
  avatarUrl?: string | null;
  size?: keyof typeof SIZE_CLASSES;
  className?: string;
}

export function UserAvatar({
  fullName,
  avatarUrl,
  size = "md",
  className,
}: UserAvatarProps) {
  const cfg = SIZE_CLASSES[size];
  const label = fullName?.trim() || "Thành viên Cookly";

  if (avatarUrl) {
    return (
      <CloudinaryImage
        src={avatarUrl}
        alt={`Ảnh đại diện của ${label}`}
        aspectRatio="1/1"
        width={cfg.px}
        height={cfg.px}
        containerClassName={cn(
          cfg.box,
          "shrink-0 rounded-full border border-border",
          className,
        )}
      />
    );
  }

  return (
    <span
      aria-hidden="true"
      className={cn(
        "flex shrink-0 items-center justify-center rounded-full border border-sage/35 bg-sage-tint font-semibold text-sage-ink",
        cfg.box,
        className,
      )}
    >
      {getUserInitials(label)}
    </span>
  );
}
