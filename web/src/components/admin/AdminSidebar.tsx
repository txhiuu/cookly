"use client";

import { ArrowLeft, LogOut, UserRound, X } from "lucide-react";
import Link from "next/link";
import { usePathname } from "next/navigation";
import { useEffect, useRef, type RefObject } from "react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { CloudinaryImage } from "@/components/ui/cloudinary-image";
import type { UserResponse } from "@/features/auth/types";
import { cn } from "@/lib/cn";
import {
  ADMIN_NAV_GROUPS,
  isAdminNavItemActive,
} from "./AdminNavConfig";

export function getAdminUserDisplayName(user: UserResponse): string {
  const fullName = user.fullName?.trim();
  if (fullName) {
    return fullName;
  }
  const username = user.username?.trim();
  if (username) {
    return username;
  }
  return user.email;
}

export function getAdminUserInitials(user: UserResponse): string {
  const displayName = getAdminUserDisplayName(user);
  const parts = displayName.trim().split(/\s+/).filter(Boolean);
  if (parts.length === 0) {
    return "AD";
  }
  if (parts.length === 1) {
    return parts[0].slice(0, 2).toUpperCase();
  }
  return `${parts[0][0]}${parts[parts.length - 1][0]}`.toUpperCase();
}

export function getPrimaryRoleBadgeLabel(user: UserResponse): {
  label: string;
  variant: "terracotta" | "neutral";
} {
  if (user.roles.includes("ADMIN")) {
    return { label: "ADMIN", variant: "terracotta" };
  }
  return { label: user.roles[0] ?? "USER", variant: "neutral" };
}

interface SidebarContentProps {
  user: UserResponse;
  isLoggingOut: boolean;
  onLogout: () => void;
  onNavigate?: () => void;
  isMobileDrawer?: boolean;
  closeButtonRef?: RefObject<HTMLButtonElement | null>;
  onCloseDrawer?: () => void;
}

function AdminSidebarContent({
  user,
  isLoggingOut,
  onLogout,
  onNavigate,
  isMobileDrawer = false,
  closeButtonRef,
  onCloseDrawer,
}: SidebarContentProps) {
  const pathname = usePathname();
  const displayName = getAdminUserDisplayName(user);
  const roleBadge = getPrimaryRoleBadgeLabel(user);

  return (
    <div className="flex h-full flex-col justify-between bg-surface">
      <div className="flex min-h-0 flex-1 flex-col">
        <div className="flex items-center justify-between gap-3 border-b border-border px-5 py-4">
          <Link
            href="/admin"
            onClick={onNavigate}
            className="flex min-h-11 flex-col justify-center gap-0.5 rounded-[var(--radius-control)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta"
          >
            <span className="font-serif text-[1.375rem] font-semibold leading-tight tracking-tight text-text-primary">
              COOKLY
            </span>
            <span className="inline-flex items-center gap-1.5 text-xs font-semibold text-sage-ink">
              <span
                className="h-1.5 w-1.5 rounded-full bg-current"
                aria-hidden="true"
              />
              Admin Studio
            </span>
          </Link>

          {isMobileDrawer && onCloseDrawer && (
            <button
              ref={closeButtonRef}
              type="button"
              aria-label="Đóng menu quản trị"
              onClick={onCloseDrawer}
              className="inline-flex h-11 w-11 shrink-0 items-center justify-center rounded-[var(--radius-control)] border border-border bg-surface text-text-primary transition-colors hover:bg-surface-tint cursor-pointer focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta"
            >
              <X className="h-5 w-5" aria-hidden="true" />
            </button>
          )}
        </div>

        <nav
          aria-label="Điều hướng quản trị Cookly"
          className="flex-1 space-y-5 overflow-y-auto px-3 py-4"
        >
          {ADMIN_NAV_GROUPS.map((group) => (
            <div key={group.id}>
              <p className="px-2.5 pb-1.5 text-[11px] font-bold tracking-wider uppercase text-text-muted">
                {group.title}
              </p>
              <ul className="space-y-1">
                {group.items.map((item) => {
                  const Icon = item.icon;
                  if (item.href) {
                    const isActive = isAdminNavItemActive(item.href, pathname);
                    return (
                      <li key={item.id}>
                        <Link
                          href={item.href}
                          onClick={onNavigate}
                          aria-current={isActive ? "page" : undefined}
                          className={cn(
                            "flex min-h-11 items-center justify-between gap-2.5 rounded-[var(--radius-control)] border px-3 py-2 text-sm font-medium transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta",
                            isActive
                              ? "border-sage/35 bg-sage-tint font-semibold text-sage-ink"
                              : "border-transparent text-text-primary hover:bg-surface-tint",
                          )}
                        >
                          <span className="flex min-w-0 items-center gap-2.5">
                            <Icon
                              className="h-4.5 w-4.5 shrink-0"
                              aria-hidden="true"
                            />
                            <span className="truncate">{item.label}</span>
                          </span>
                        </Link>
                      </li>
                    );
                  }

                  return (
                    <li key={item.id}>
                      <button
                        type="button"
                        disabled
                        aria-disabled="true"
                        aria-label={`${item.label} (${item.upcomingBadge ?? "Sắp ra mắt"})`}
                        title={item.upcomingHint ?? "Sắp triển khai"}
                        className="flex min-h-11 w-full cursor-not-allowed items-center justify-between gap-1.5 rounded-[var(--radius-control)] border border-transparent px-2.5 py-2 text-left text-[13px] font-medium text-text-secondary/80 opacity-80"
                      >
                        <span className="flex min-w-0 items-center gap-2">
                          <Icon
                            className="h-4.5 w-4.5 shrink-0"
                            aria-hidden="true"
                          />
                          <span className="truncate">{item.label}</span>
                        </span>
                        {item.upcomingBadge && (
                          <Badge
                            variant="neutral"
                            className="shrink-0 whitespace-nowrap px-2 py-0.5 text-[11px]"
                          >
                            {item.upcomingBadge}
                          </Badge>
                        )}
                      </button>
                    </li>
                  );
                })}
              </ul>
            </div>
          ))}
        </nav>
      </div>

      <div className="space-y-2.5 border-t border-border bg-surface-tint p-3.5">
        <Link
          href="/"
          onClick={onNavigate}
          className="flex min-h-11 items-center gap-2 rounded-[var(--radius-control)] border border-border bg-surface px-3 py-2 text-sm font-semibold text-text-primary transition-colors hover:bg-background focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta"
        >
          <ArrowLeft className="h-4 w-4 shrink-0" aria-hidden="true" />
          <span>Quay lại Cookly</span>
        </Link>

        <div className="space-y-2 rounded-[var(--radius-control)] border border-border bg-surface p-2.5">
          <div className="flex items-center gap-2.5">
            {user.avatarUrl ? (
              <CloudinaryImage
                src={user.avatarUrl}
                alt={`Ảnh đại diện của ${displayName}`}
                aspectRatio="1/1"
                width={36}
                height={36}
                containerClassName="h-9 w-9 shrink-0 rounded-full border border-border"
              />
            ) : (
              <span
                aria-hidden="true"
                className="flex h-9 w-9 shrink-0 items-center justify-center rounded-full border border-sage/35 bg-sage-tint text-xs font-bold text-sage-ink"
              >
                {getAdminUserInitials(user)}
              </span>
            )}
            <div className="min-w-0 flex-1">
              <p className="truncate text-sm font-semibold text-text-primary">
                {displayName}
              </p>
              <p className="truncate text-xs text-text-muted">{user.email}</p>
            </div>
            <Badge variant={roleBadge.variant} className="px-2 py-0.5 text-[11px]">
              {roleBadge.label}
            </Badge>
          </div>

          <div className="grid grid-cols-2 gap-1.5 border-t border-border pt-2">
            <Link
              href="/profile"
              onClick={onNavigate}
              className="inline-flex min-h-11 items-center justify-center gap-1.5 rounded-[var(--radius-control)] border border-border bg-surface-tint px-2.5 text-xs font-semibold text-text-primary transition-colors hover:bg-background focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta"
            >
              <UserRound className="h-3.5 w-3.5" aria-hidden="true" />
              Hồ sơ
            </Link>
            <Button
              variant="ghost"
              size="sm"
              className="min-h-11 text-xs"
              isLoading={isLoggingOut}
              loadingLabel="Đang thoát..."
              leftIcon={<LogOut className="h-3.5 w-3.5" />}
              onClick={onLogout}
            >
              Đăng xuất
            </Button>
          </div>
        </div>
      </div>
    </div>
  );
}

export interface AdminDesktopSidebarProps {
  user: UserResponse;
  isLoggingOut: boolean;
  onLogout: () => void;
}

export function AdminDesktopSidebar({
  user,
  isLoggingOut,
  onLogout,
}: AdminDesktopSidebarProps) {
  return (
    <aside
      aria-label="Thanh bên quản trị"
      className="sticky top-0 hidden h-screen w-[268px] shrink-0 flex-col border-r border-border bg-surface lg:flex"
    >
      <AdminSidebarContent
        user={user}
        isLoggingOut={isLoggingOut}
        onLogout={onLogout}
      />
    </aside>
  );
}

export interface AdminNavigationDrawerProps {
  id: string;
  isOpen: boolean;
  onClose: () => void;
  triggerRef: RefObject<HTMLButtonElement | null>;
  user: UserResponse;
  isLoggingOut: boolean;
  onLogout: () => void;
}

const FOCUSABLE_SELECTOR = [
  "button:not([disabled])",
  "a[href]",
  "input:not([disabled])",
  "select:not([disabled])",
  "textarea:not([disabled])",
  '[tabindex]:not([tabindex="-1"])',
].join(", ");

function getDrawerFocusableElements(container: HTMLElement): HTMLElement[] {
  return Array.from(
    container.querySelectorAll<HTMLElement>(FOCUSABLE_SELECTOR),
  ).filter(
    (el) =>
      el.getAttribute("aria-hidden") !== "true" &&
      !el.closest('[aria-hidden="true"]'),
  );
}

export function AdminNavigationDrawer({
  id,
  isOpen,
  onClose,
  triggerRef,
  user,
  isLoggingOut,
  onLogout,
}: AdminNavigationDrawerProps) {
  const drawerPanelRef = useRef<HTMLDivElement | null>(null);
  const closeButtonRef = useRef<HTMLButtonElement | null>(null);
  const wasOpenRef = useRef(false);

  useEffect(() => {
    if (!isOpen) {
      if (wasOpenRef.current) {
        triggerRef.current?.focus();
      }
      wasOpenRef.current = false;
      return;
    }

    wasOpenRef.current = true;
    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";

    if (closeButtonRef.current) {
      closeButtonRef.current.focus();
    } else if (drawerPanelRef.current) {
      getDrawerFocusableElements(drawerPanelRef.current)[0]?.focus();
    }

    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape") {
        event.preventDefault();
        onClose();
        return;
      }

      if (event.key === "Tab" && drawerPanelRef.current) {
        const focusables = getDrawerFocusableElements(drawerPanelRef.current);
        if (focusables.length === 0) {
          event.preventDefault();
          return;
        }
        const first = focusables[0];
        const last = focusables[focusables.length - 1];
        const active = document.activeElement;

        if (!drawerPanelRef.current.contains(active)) {
          event.preventDefault();
          (event.shiftKey ? last : first).focus();
          return;
        }

        if (event.shiftKey && active === first) {
          event.preventDefault();
          last.focus();
        } else if (!event.shiftKey && active === last) {
          event.preventDefault();
          first.focus();
        }
      }
    };

    window.addEventListener("keydown", handleKeyDown);
    return () => {
      document.body.style.overflow = previousOverflow;
      window.removeEventListener("keydown", handleKeyDown);
    };
  }, [isOpen, onClose, triggerRef]);

  if (!isOpen) {
    return null;
  }

  return (
    <div
      id={id}
      className="fixed inset-0 z-50 flex lg:hidden"
      role="presentation"
    >
      <div
        aria-hidden="true"
        onClick={onClose}
        className="fixed inset-0 bg-[#302D27]/40 backdrop-blur-[2px]"
      />
      <div
        ref={drawerPanelRef}
        role="dialog"
        aria-modal="true"
        aria-label="Menu điều hướng quản trị"
        className="relative z-10 flex h-full w-[280px] max-w-[85vw] flex-col border-r border-border bg-surface shadow-elevated"
      >
        <AdminSidebarContent
          user={user}
          isLoggingOut={isLoggingOut}
          onLogout={onLogout}
          onNavigate={onClose}
          isMobileDrawer
          closeButtonRef={closeButtonRef}
          onCloseDrawer={onClose}
        />
      </div>
    </div>
  );
}
