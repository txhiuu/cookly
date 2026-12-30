"use client";

import {
  ArrowLeft,
  ChevronDown,
  LogOut,
  Menu,
  Shield,
  UserRound,
} from "lucide-react";
import Link from "next/link";
import { useEffect, useId, useRef, useState, type RefObject } from "react";
import { Badge } from "@/components/ui/badge";
import type { UserResponse } from "@/features/auth/types";
import { AdminBreadcrumbs } from "./AdminBreadcrumbs";
import {
  getAdminUserDisplayName,
  getAdminUserInitials,
  getPrimaryRoleBadgeLabel,
} from "./AdminSidebar";

export interface AdminTopbarProps {
  user: UserResponse;
  breadcrumbTitle: string;
  drawerOpen: boolean;
  drawerId: string;
  menuButtonRef: RefObject<HTMLButtonElement | null>;
  onOpenDrawer: () => void;
  isLoggingOut: boolean;
  onLogout: () => void;
}

export function AdminTopbar({
  user,
  breadcrumbTitle,
  drawerOpen,
  drawerId,
  menuButtonRef,
  onOpenDrawer,
  isLoggingOut,
  onLogout,
}: AdminTopbarProps) {
  const [accountMenuOpen, setAccountMenuOpen] = useState(false);
  const accountMenuRef = useRef<HTMLDivElement | null>(null);
  const accountMenuButtonRef = useRef<HTMLButtonElement | null>(null);
  const accountMenuId = useId();

  const displayName = getAdminUserDisplayName(user);
  const roleBadge = getPrimaryRoleBadgeLabel(user);
  const roleSummary =
    user.roles.length > 0
      ? user.roles.map((r) => `ROLE_${r}`).join(", ")
      : "ROLE_USER";

  useEffect(() => {
    if (!accountMenuOpen) {
      return;
    }

    const handleOutsideClick = (event: MouseEvent) => {
      if (
        accountMenuRef.current &&
        event.target instanceof Node &&
        !accountMenuRef.current.contains(event.target)
      ) {
        setAccountMenuOpen(false);
      }
    };

    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape") {
        event.preventDefault();
        setAccountMenuOpen(false);
        accountMenuButtonRef.current?.focus();
      }
    };

    document.addEventListener("mousedown", handleOutsideClick);
    window.addEventListener("keydown", handleKeyDown);
    return () => {
      document.removeEventListener("mousedown", handleOutsideClick);
      window.removeEventListener("keydown", handleKeyDown);
    };
  }, [accountMenuOpen]);

  return (
    <header className="sticky top-0 z-30 border-b border-border bg-surface/95 backdrop-blur-sm">
      <div className="flex min-h-16 flex-wrap items-center justify-between gap-3 px-4 py-2.5 sm:px-6 lg:px-8">
        <div className="flex min-w-0 items-center gap-3">
          <button
            ref={menuButtonRef}
            type="button"
            aria-label="Mở menu quản trị"
            aria-expanded={drawerOpen}
            aria-controls={drawerId}
            onClick={onOpenDrawer}
            className="inline-flex h-11 w-11 shrink-0 items-center justify-center rounded-[var(--radius-control)] border border-border bg-surface text-text-primary transition-colors hover:bg-surface-tint cursor-pointer focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta lg:hidden"
          >
            <Menu className="h-5 w-5" aria-hidden="true" />
          </button>

          <AdminBreadcrumbs currentLabel={breadcrumbTitle} />
        </div>

        <div className="flex shrink-0 items-center gap-2.5">
          <Badge
            variant="sage"
            title="Quyền quản trị được xác thực bởi Backend Spring Security @PreAuthorize hasRole('ADMIN')"
          >
            <Shield className="h-3.5 w-3.5" aria-hidden="true" />
            <span>{roleSummary}</span>
          </Badge>

          <div ref={accountMenuRef} className="relative">
            <button
              ref={accountMenuButtonRef}
              type="button"
              aria-label={`Menu tài khoản ${displayName}`}
              aria-expanded={accountMenuOpen}
              aria-controls={accountMenuId}
              aria-haspopup="menu"
              onClick={() => setAccountMenuOpen((prev) => !prev)}
              className="inline-flex min-h-11 items-center gap-2 rounded-[var(--radius-control)] border border-border bg-surface px-2.5 py-1.5 text-sm font-medium text-text-primary transition-colors hover:bg-surface-tint cursor-pointer focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta"
            >
              <span
                aria-hidden="true"
                className="flex h-7 w-7 shrink-0 items-center justify-center rounded-full border border-sage/35 bg-sage-tint text-xs font-bold text-sage-ink"
              >
                {getAdminUserInitials(user)}
              </span>
              <span className="hidden max-w-36 truncate sm:inline">
                {displayName}
              </span>
              <ChevronDown
                className="h-4 w-4 text-text-secondary"
                aria-hidden="true"
              />
            </button>

            {accountMenuOpen && (
              <div
                id={accountMenuId}
                role="menu"
                aria-label="Tài khoản quản trị"
                className="absolute right-0 mt-2 w-64 rounded-[var(--radius-card)] border border-border bg-surface p-2 shadow-elevated"
              >
                <div className="border-b border-border px-2.5 py-2">
                  <div className="flex items-center justify-between gap-2">
                    <p className="truncate text-sm font-semibold text-text-primary">
                      {displayName}
                    </p>
                    <Badge
                      variant={roleBadge.variant}
                      className="px-2 py-0.5 text-[11px]"
                    >
                      {roleBadge.label}
                    </Badge>
                  </div>
                  <p className="truncate text-xs text-text-muted">
                    {user.email}
                  </p>
                </div>

                <div className="mt-1 space-y-0.5">
                  <Link
                    href="/profile"
                    role="menuitem"
                    onClick={() => setAccountMenuOpen(false)}
                    className="flex min-h-11 items-center gap-2 rounded-[var(--radius-control)] px-2.5 py-2 text-sm text-text-primary transition-colors hover:bg-surface-tint"
                  >
                    <UserRound className="h-4 w-4" aria-hidden="true" />
                    <span>Hồ sơ cá nhân</span>
                  </Link>
                  <Link
                    href="/"
                    role="menuitem"
                    onClick={() => setAccountMenuOpen(false)}
                    className="flex min-h-11 items-center gap-2 rounded-[var(--radius-control)] px-2.5 py-2 text-sm text-text-primary transition-colors hover:bg-surface-tint"
                  >
                    <ArrowLeft className="h-4 w-4" aria-hidden="true" />
                    <span>Quay lại Cookly</span>
                  </Link>
                  <button
                    type="button"
                    role="menuitem"
                    disabled={isLoggingOut}
                    onClick={() => {
                      setAccountMenuOpen(false);
                      onLogout();
                    }}
                    className="flex min-h-11 w-full items-center gap-2 rounded-[var(--radius-control)] px-2.5 py-2 text-left text-sm font-medium text-danger-ink transition-colors hover:bg-danger-tint cursor-pointer disabled:opacity-55"
                  >
                    <LogOut className="h-4 w-4" aria-hidden="true" />
                    <span>{isLoggingOut ? "Đang thoát..." : "Đăng xuất"}</span>
                  </button>
                </div>
              </div>
            )}
          </div>
        </div>
      </div>
    </header>
  );
}
