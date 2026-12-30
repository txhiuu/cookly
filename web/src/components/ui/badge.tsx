import type { HTMLAttributes, ReactNode } from "react";
import { cn } from "@/lib/cn";

export type BadgeVariant =
  | "neutral"
  | "sage"
  | "terracotta"
  | "butter"
  | "danger"
  | "outline";

const BADGE_CLASSES: Record<BadgeVariant, string> = {
  neutral: "border border-border bg-surface-tint text-text-primary",
  sage: "border border-sage/35 bg-sage-tint text-sage-ink",
  terracotta:
    "border border-terracotta/35 bg-terracotta-tint text-terracotta-ink",
  butter: "border border-butter/70 bg-butter-tint text-on-butter",
  danger: "border border-danger/30 bg-danger-tint text-danger-ink",
  outline: "border border-border bg-surface text-text-primary",
};

export interface BadgeProps extends HTMLAttributes<HTMLSpanElement> {
  variant?: BadgeVariant;
  tabularNums?: boolean;
  children: ReactNode;
}

export function Badge({
  variant = "neutral",
  tabularNums = false,
  className,
  children,
  ...props
}: BadgeProps) {
  return (
    <span
      className={cn(
        "inline-flex items-center gap-1.5 rounded-full px-3 py-1 text-xs font-semibold leading-tight",
        BADGE_CLASSES[variant],
        tabularNums && "tabular-nums",
        className,
      )}
      {...props}
    >
      {children}
    </span>
  );
}

export type StatusKind =
  | "PUBLISHED"
  | "PENDING_REVIEW"
  | "DRAFT"
  | "REJECTED"
  | "ARCHIVED"
  | "ACTIVE"
  | "LOCKED"
  | "DISABLED"
  | "EASY"
  | "MEDIUM"
  | "HARD"
  | "SUCCESS"
  | "WARNING"
  | "ERROR"
  | "INFO"
  | "PREVIEWED"
  | "PREVIEW_FAILED"
  | "CONFIRMING"
  | "COMPLETED"
  | "FAILED"
  | "CANCELLED"
  | "EXPIRED"
  | "VALID"
  | "INVALID"
  | "APPLIED";

const STATUS_META: Record<StatusKind, { variant: BadgeVariant; label: string }> =
  {
    PUBLISHED: { variant: "sage", label: "Đã xuất bản" },
    PENDING_REVIEW: { variant: "butter", label: "Chờ duyệt" },
    DRAFT: { variant: "neutral", label: "Bản nháp" },
    REJECTED: { variant: "danger", label: "Từ chối" },
    ARCHIVED: { variant: "outline", label: "Đã lưu trữ" },
    ACTIVE: { variant: "sage", label: "Hoạt động" },
    LOCKED: { variant: "butter", label: "Đã khóa" },
    DISABLED: { variant: "danger", label: "Vô hiệu hóa" },
    EASY: { variant: "sage", label: "Dễ" },
    MEDIUM: { variant: "butter", label: "Trung bình" },
    HARD: { variant: "terracotta", label: "Nâng cao" },
    SUCCESS: { variant: "sage", label: "Thành công" },
    WARNING: { variant: "butter", label: "Lưu ý" },
    ERROR: { variant: "danger", label: "Lỗi" },
    INFO: { variant: "outline", label: "Thông tin" },
    PREVIEWED: { variant: "butter", label: "Đã kiểm tra" },
    PREVIEW_FAILED: { variant: "danger", label: "Lỗi kiểm tra" },
    CONFIRMING: { variant: "terracotta", label: "Đang import" },
    COMPLETED: { variant: "sage", label: "Hoàn tất" },
    FAILED: { variant: "danger", label: "Thất bại" },
    CANCELLED: { variant: "outline", label: "Đã hủy" },
    EXPIRED: { variant: "neutral", label: "Hết hạn" },
    VALID: { variant: "sage", label: "Hợp lệ" },
    INVALID: { variant: "danger", label: "Có lỗi" },
    APPLIED: { variant: "sage", label: "Đã áp dụng" },
  };

export interface StatusBadgeProps
  extends Omit<HTMLAttributes<HTMLSpanElement>, "children"> {
  status: StatusKind;
  label?: string;
}

export function StatusBadge({
  status,
  label,
  className,
  ...props
}: StatusBadgeProps) {
  const meta = STATUS_META[status];
  return (
    <Badge variant={meta.variant} className={className} {...props}>
      <span
        className="h-1.5 w-1.5 shrink-0 rounded-full bg-current opacity-80"
        aria-hidden="true"
      />
      <span>{label ?? meta.label}</span>
    </Badge>
  );
}
