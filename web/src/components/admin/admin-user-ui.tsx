"use client";

import { ShieldCheck, UserCheck } from "lucide-react";
import { Badge, type StatusKind, StatusBadge } from "@/components/ui/badge";
import { CloudinaryImage } from "@/components/ui/cloudinary-image";
import {
  formatAdminRecipeDateParts,
  formatAdminRecipeDateTime,
} from "@/components/admin/admin-recipe-ui";
import { USER_STATUS_META } from "@/features/admin/admin-users-api";
import type { AdminUserResponse } from "@/features/admin/types";
import type { RoleName, UserStatus } from "@/features/auth/types";

export const formatAdminUserDateParts = formatAdminRecipeDateParts;
export const formatAdminUserDateTime = formatAdminRecipeDateTime;

export function formatAdminUserDisplayName(
  user: Pick<AdminUserResponse, "fullName" | "username" | "email">,
): string {
  const fullName = user.fullName.trim();
  if (fullName) {
    return fullName;
  }
  const username = user.username?.trim();
  if (username) {
    return username;
  }
  return user.email;
}

export function getAdminUserInitialsFromRecord(
  user: Pick<AdminUserResponse, "fullName" | "username" | "email">,
): string {
  const display = formatAdminUserDisplayName(user);
  const parts = display.trim().split(/\s+/).filter(Boolean);
  if (parts.length === 0) {
    return "ND";
  }
  if (parts.length === 1) {
    return parts[0].slice(0, 2).toUpperCase();
  }
  return `${parts[0][0]}${parts[parts.length - 1][0]}`.toUpperCase();
}

export function formatUserStatusLabel(status: UserStatus): string {
  return USER_STATUS_META[status]?.label ?? status;
}

export function formatRolesListLabel(roles: readonly RoleName[]): string {
  if (!roles.length) {
    return "—";
  }
  return roles.join(", ");
}

export function AdminUserStatusBadge({ status }: { status: UserStatus }) {
  return (
    <StatusBadge
      status={status as StatusKind}
      label={formatUserStatusLabel(status)}
    />
  );
}

export function AdminUserRoleBadges({
  roles,
}: {
  roles: readonly RoleName[];
}) {
  const orderedRoles: RoleName[] = [
    ...(roles.includes("ADMIN") ? (["ADMIN"] as const) : []),
    ...(roles.includes("USER") ? (["USER"] as const) : []),
  ];
  const renderList = orderedRoles.length > 0 ? orderedRoles : roles;

  return (
    <span className="inline-flex flex-wrap items-center gap-1.5">
      {renderList.map((role) => (
        <Badge
          key={role}
          variant={role === "ADMIN" ? "terracotta" : "outline"}
        >
          <span
            className="h-1.5 w-1.5 shrink-0 rounded-full bg-current opacity-80"
            aria-hidden="true"
          />
          <span>{role}</span>
        </Badge>
      ))}
    </span>
  );
}

export function AdminUserVerifiedBadge({
  verified,
}: {
  verified: boolean;
}) {
  return (
    <Badge variant={verified ? "sage" : "butter"}>
      <span
        className="h-1.5 w-1.5 shrink-0 rounded-full bg-current opacity-80"
        aria-hidden="true"
      />
      <span>{verified ? "Đã xác minh" : "Chưa xác minh"}</span>
    </Badge>
  );
}

export function AdminUserSelfBadge() {
  return (
    <Badge variant="sage" className="gap-1">
      <UserCheck className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />
      <span>Bạn (Đang đăng nhập)</span>
    </Badge>
  );
}

export function AdminUserVersionBadge({
  adminVersion,
}: {
  adminVersion: number;
}) {
  return (
    <Badge
      variant="neutral"
      tabularNums
      title="adminVersion — phiên bản kiểm soát đồng thời quản trị từ Backend"
      className="font-mono text-[11px]"
    >
      <ShieldCheck className="h-3 w-3 shrink-0 text-sage-ink" aria-hidden="true" />
      <span>adminVersion v{adminVersion}</span>
    </Badge>
  );
}

export function AdminUserAvatar({
  user,
  size = "md",
}: {
  user: Pick<AdminUserResponse, "avatarUrl" | "fullName" | "username" | "email">;
  size?: "sm" | "md" | "lg";
}) {
  const dimension =
    size === "lg" ? 64 : size === "sm" ? 40 : 44;
  const sizeClass =
    size === "lg"
      ? "h-16 w-16 text-base"
      : size === "sm"
        ? "h-10 w-10 text-xs"
        : "h-11 w-11 text-xs";
  const displayName = formatAdminUserDisplayName(user);

  if (user.avatarUrl) {
    return (
      <CloudinaryImage
        src={user.avatarUrl}
        alt={`Ảnh đại diện của ${displayName}`}
        width={dimension}
        height={dimension}
        className={`${sizeClass} shrink-0 rounded-full border border-border object-cover`}
      />
    );
  }

  return (
    <span
      aria-hidden="true"
      className={`${sizeClass} inline-flex shrink-0 items-center justify-center rounded-full border border-border bg-sage-tint font-bold text-sage-ink`}
    >
      {getAdminUserInitialsFromRecord(user)}
    </span>
  );
}
