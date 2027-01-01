"use client";

import { Bookmark, LogOut, Search } from "lucide-react";
import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { useCallback, useEffect, useId, useRef, useState } from "react";
import { NotificationBell } from "@/components/notifications/NotificationBell";
import { useAuth } from "@/components/providers/AuthProvider";
import { Badge } from "@/components/ui/badge";
import { Button, buttonVariants } from "@/components/ui/button";
import { CloudinaryImage } from "@/components/ui/cloudinary-image";
import { IconButton } from "@/components/ui/icon-button";
import { Skeleton } from "@/components/ui/skeleton";
import { cn } from "@/lib/cn";

interface HeaderNavItem {
  id: string;
  label: string;
  href: string | null;
  upcomingHint?: string;
}

const HEADER_NAV_ITEMS: readonly HeaderNavItem[] = [
  { id: "home", label: "Trang chủ", href: "/" },
  {
    id: "explore",
    label: "Khám phá",
    href: "/explore",
  },
  {
    id: "community",
    label: "Cộng đồng",
    href: "/community",
  },
  {
    id: "categories",
    label: "Danh mục món ăn",
    href: null,
    upcomingHint: "Tính năng sắp ra mắt",
  },
  {
    id: "meal-planner",
    label: "Thực đơn",
    href: "/meal-planner",
  },
  {
    id: "shopping-lists",
    label: "Đi chợ",
    href: "/shopping-lists",
  },
  {
    id: "share-recipe",
    label: "Chia sẻ công thức",
    href: "/recipes/new",
  },
];

function getInitials(fullName: string): string {
  const parts = fullName.trim().split(/\s+/).filter(Boolean);
  if (parts.length === 0) {
    return "CK";
  }
  if (parts.length === 1) {
    return parts[0].slice(0, 2).toUpperCase();
  }
  return `${parts[0][0]}${parts[parts.length - 1][0]}`.toUpperCase();
}

export function SiteHeaderClient() {
  const pathname = usePathname();
  const router = useRouter();
  const { user, isAuthenticated, isHydrating, logout } = useAuth();
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false);
  const [isLoggingOut, setIsLoggingOut] = useState(false);

  const mobileNavId = useId();
  const toggleButtonRef = useRef<HTMLButtonElement | null>(null);
  const firstDrawerLinkRef = useRef<HTMLAnchorElement | null>(null);
  const wasOpenRef = useRef(false);

  const closeMobileMenu = useCallback(() => {
    setMobileMenuOpen(false);
  }, []);

  useEffect(() => {
    if (!mobileMenuOpen) {
      if (wasOpenRef.current) {
        toggleButtonRef.current?.focus();
      }
      wasOpenRef.current = false;
      return;
    }

    wasOpenRef.current = true;
    firstDrawerLinkRef.current?.focus();

    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape") {
        event.preventDefault();
        setMobileMenuOpen(false);
      }
    };

    window.addEventListener("keydown", handleKeyDown);
    return () => {
      window.removeEventListener("keydown", handleKeyDown);
    };
  }, [mobileMenuOpen]);

  const handleSearchTrigger = useCallback(() => {
    setMobileMenuOpen(false);
    const searchInput =
      document.getElementById("hero-search-input") ??
      document.getElementById("directory-search-input");
    if (searchInput instanceof HTMLElement) {
      if (typeof searchInput.scrollIntoView === "function") {
        searchInput.scrollIntoView({ behavior: "smooth", block: "center" });
      }
      searchInput.focus({ preventScroll: true });
      return;
    }
    router.push("/search");
  }, [router]);

  const handleLogout = useCallback(async () => {
    if (isLoggingOut) {
      return;
    }
    setIsLoggingOut(true);
    try {
      await logout();
      setMobileMenuOpen(false);
    } finally {
      setIsLoggingOut(false);
    }
  }, [isLoggingOut, logout]);

  const renderAuthControl = (compact = false) => {
    if (isHydrating) {
      return (
        <Skeleton
          rounded="md"
          className={compact ? "h-9.5 w-full" : "h-9.5 w-40"}
        />
      );
    }

    if (isAuthenticated && user) {
      const isProfileActive = pathname === "/profile";
      const isFavoritesActive = pathname === "/favorites";
      return (
        <div
          className={cn(
            "flex items-center gap-1.5 whitespace-nowrap",
            compact &&
              "w-full flex-wrap justify-between rounded-[var(--radius-control)] border border-border bg-surface-tint px-3 py-2",
          )}
        >
          <Link
            href="/favorites"
            onClick={compact ? closeMobileMenu : undefined}
            aria-current={isFavoritesActive ? "page" : undefined}
            aria-label="Công thức đã lưu"
            className={cn(
              "inline-flex min-h-11 min-w-11 items-center justify-center gap-1.5 rounded-[var(--radius-control)] px-2 py-1.5 text-sm font-medium whitespace-nowrap transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta",
              isFavoritesActive
                ? "bg-sage-tint text-sage-ink"
                : "text-text-muted hover:bg-surface-tint hover:text-text-primary",
            )}
          >
            <Bookmark className="h-4 w-4 shrink-0 text-sage-ink" aria-hidden="true" />
            <span className={compact ? undefined : "hidden 2xl:inline"}>
              Đã lưu
            </span>
          </Link>

          <Link
            href="/profile"
            onClick={compact ? closeMobileMenu : undefined}
            aria-current={isProfileActive ? "page" : undefined}
            aria-label={`Hồ sơ cá nhân của ${user.fullName}`}
            className={cn(
              "flex min-h-11 min-w-0 items-center gap-2 rounded-[var(--radius-control)] px-1.5 py-1 transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta",
              isProfileActive ? "bg-sage-tint/70" : "hover:bg-surface-tint",
            )}
          >
            {user.avatarUrl ? (
              <CloudinaryImage
                src={user.avatarUrl}
                alt={`Ảnh đại diện của ${user.fullName}`}
                aspectRatio="1/1"
                width={32}
                height={32}
                containerClassName="h-8 w-8 shrink-0 rounded-full border border-border"
              />
            ) : (
              <span
                aria-hidden="true"
                className="flex h-8 w-8 shrink-0 items-center justify-center rounded-full border border-sage/35 bg-sage-tint text-xs font-semibold text-sage-ink"
              >
                {getInitials(user.fullName)}
              </span>
            )}
            <span
              className={cn(
                "truncate text-sm font-medium text-text-primary",
                compact ? "max-w-40" : "hidden max-w-24 xl:inline",
              )}
            >
              {user.fullName}
            </span>
          </Link>

          <Button
            variant="ghost"
            size="sm"
            className="min-h-11 whitespace-nowrap"
            onClick={() => void handleLogout()}
            isLoading={isLoggingOut}
            loadingLabel="Đang thoát..."
            leftIcon={<LogOut className="h-3.5 w-3.5" />}
          >
            Đăng xuất
          </Button>
        </div>
      );
    }

    return (
      <div
        className={cn(
          "flex items-center gap-2",
          compact && "grid w-full grid-cols-2 gap-2",
        )}
      >
        <Link
          href="/login"
          onClick={compact ? closeMobileMenu : undefined}
          className={buttonVariants({
            variant: "outline",
            size: "sm",
            fullWidth: compact,
            className: "min-h-11 whitespace-nowrap",
          })}
        >
          Đăng nhập
        </Link>
        <Link
          href="/register"
          onClick={compact ? closeMobileMenu : undefined}
          className={buttonVariants({
            variant: "primary",
            size: "sm",
            fullWidth: compact,
            className: "min-h-11 whitespace-nowrap",
          })}
        >
          Đăng ký
        </Link>
      </div>
    );
  };

  return (
    <>
      {/* Desktop Single-Row Navigation (lg+ / 1440px target) */}
      <nav
        aria-label="Điều hướng chính"
        className="hidden min-w-0 lg:flex lg:items-center lg:gap-0.5"
      >
        {HEADER_NAV_ITEMS.map((item) => {
          if (item.href) {
            const isActive =
              item.href === "/"
                ? pathname === "/"
                : pathname === item.href || pathname.startsWith(`${item.href}/`);
            return (
              <Link
                key={item.id}
                href={item.href}
                aria-current={isActive ? "page" : undefined}
                className={cn(
                  "rounded-[var(--radius-control)] px-1.5 py-2 text-[13px] font-medium whitespace-nowrap transition-colors xl:px-2 xl:text-[13px] 2xl:px-2.5 2xl:text-sm",
                  isActive
                    ? "bg-sage-tint text-sage-ink"
                    : "text-text-primary hover:bg-surface-tint",
                )}
              >
                {item.label}
              </Link>
            );
          }

          return (
            <button
              key={item.id}
              type="button"
              disabled
              aria-disabled="true"
              aria-label={`${item.label} (Sắp ra mắt)`}
              title={item.upcomingHint ?? "Tính năng sắp ra mắt"}
              className="inline-flex cursor-not-allowed items-center gap-1 rounded-[var(--radius-control)] px-1.5 py-2 text-[13px] font-medium whitespace-nowrap text-text-muted/85 xl:px-2 xl:text-[13px] 2xl:px-2.5 2xl:text-sm"
            >
              <span>{item.label}</span>
            </button>
          );
        })}
      </nav>

      {/* Right Action Cluster */}
      <div className="flex shrink-0 items-center gap-1.5">
        <IconButton
          preset="search"
          size="md"
          variant="surface"
          aria-label="Chuyển tới thanh tìm kiếm công thức"
          className="h-11 w-11"
          onClick={handleSearchTrigger}
        />

        {isAuthenticated && user && (
          <NotificationBell onBeforeNavigate={closeMobileMenu} />
        )}

        <div className="hidden min-h-11 items-center lg:flex">
          {renderAuthControl(false)}
        </div>

        <IconButton
          ref={toggleButtonRef}
          preset={mobileMenuOpen ? "close" : "menu"}
          size="md"
          variant="surface"
          aria-label={
            mobileMenuOpen ? "Đóng menu điều hướng" : "Mở menu điều hướng"
          }
          aria-expanded={mobileMenuOpen}
          aria-controls={mobileNavId}
          className="h-11 w-11 lg:hidden"
          onClick={() => setMobileMenuOpen((prev) => !prev)}
        />
      </div>

      {/* Tablet & Mobile Collapsible Navigation Drawer */}
      {mobileMenuOpen && (
        <div
          id={mobileNavId}
          role="region"
          aria-label="Menu điều hướng di động"
          className="basis-full border-t border-border pt-3 pb-1 lg:hidden"
        >
          <p className="typo-section mb-2 text-text-muted">Điều hướng</p>

          <nav aria-label="Liên kết chính" className="flex flex-col gap-1">
            {HEADER_NAV_ITEMS.map((item, idx) => {
              if (item.href) {
                const isActive =
                  item.href === "/"
                    ? pathname === "/"
                    : pathname === item.href ||
                      pathname.startsWith(`${item.href}/`);
                return (
                  <Link
                    key={item.id}
                    ref={idx === 0 ? firstDrawerLinkRef : undefined}
                    href={item.href}
                    aria-current={isActive ? "page" : undefined}
                    onClick={closeMobileMenu}
                    className={cn(
                      "flex min-h-11 items-center justify-between rounded-[var(--radius-control)] px-3 py-2 text-sm font-medium transition-colors",
                      isActive
                        ? "bg-sage-tint text-sage-ink"
                        : "text-text-primary hover:bg-surface-tint",
                    )}
                  >
                    <span>{item.label}</span>
                  </Link>
                );
              }

              return (
                <button
                  key={item.id}
                  type="button"
                  disabled
                  aria-disabled="true"
                  aria-label={`${item.label} (Sắp ra mắt)`}
                  className="flex min-h-11 cursor-not-allowed items-center justify-between rounded-[var(--radius-control)] px-3 py-2 text-left text-sm font-medium text-text-muted/85"
                >
                  <span>{item.label}</span>
                  <Badge variant="neutral">Sắp ra mắt</Badge>
                </button>
              );
            })}
          </nav>

          <div className="mt-3 flex flex-col gap-2 border-t border-border pt-3">
            {isAuthenticated && user && (
              <Link
                href="/notifications"
                onClick={closeMobileMenu}
                aria-current={pathname === "/notifications" ? "page" : undefined}
                className={cn(
                  "flex min-h-11 items-center justify-between rounded-[var(--radius-control)] px-3 py-2 text-sm font-medium transition-colors",
                  pathname === "/notifications"
                    ? "bg-sage-tint text-sage-ink"
                    : "text-text-primary hover:bg-surface-tint",
                )}
              >
                <span>Trung tâm thông báo</span>
              </Link>
            )}
            <Button
              variant="outline"
              size="sm"
              fullWidth
              className="min-h-11"
              leftIcon={<Search className="h-4 w-4" />}
              onClick={handleSearchTrigger}
            >
              Tìm kiếm công thức
            </Button>
            {renderAuthControl(true)}
          </div>
        </div>
      )}
    </>
  );
}
