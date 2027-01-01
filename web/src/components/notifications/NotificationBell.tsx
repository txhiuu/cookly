"use client";

import { QueryClientContext } from "@tanstack/react-query";
import { Bell, CheckCheck, ExternalLink, RefreshCw } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import {
  useCallback,
  useContext,
  useEffect,
  useId,
  useRef,
  useState,
} from "react";
import { useAuth } from "@/components/providers/AuthProvider";
import { Badge } from "@/components/ui/badge";
import { Button, buttonVariants } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { useOptionalToast } from "@/components/ui/toast";
import { sanitizeInternalActionUrl } from "@/features/notifications/notifications-api";
import type { NotificationResponse } from "@/features/notifications/types";
import {
  useMarkAllNotificationsReadMutation,
  useMarkNotificationReadMutation,
  useNotificationsListQuery,
  useUnreadNotificationsCountQuery,
} from "@/features/notifications/use-notifications-query";
import { cn } from "@/lib/cn";
import { getUserFriendlyErrorMessage } from "@/lib/errors";

export interface NotificationBellProps {
  onBeforeNavigate?: () => void;
}

function formatNotificationTimeVi(isoTimestamp: string): string {
  if (!isoTimestamp) {
    return "";
  }
  const parsed = new Date(isoTimestamp);
  if (Number.isNaN(parsed.getTime())) {
    return "";
  }
  return new Intl.DateTimeFormat("vi-VN", {
    day: "2-digit",
    month: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    timeZone: "Asia/Ho_Chi_Minh",
  }).format(parsed);
}

function NotificationBellInteractive({
  onBeforeNavigate,
}: NotificationBellProps) {
  const router = useRouter();
  const toast = useOptionalToast();
  const { user, isAuthenticated } = useAuth();
  const activeUserId = isAuthenticated && user?.id ? user.id : null;

  const [open, setOpen] = useState(false);
  const [actionError, setActionError] = useState<string | null>(null);
  const popoverId = useId();
  const wrapperRef = useRef<HTMLDivElement | null>(null);
  const triggerRef = useRef<HTMLButtonElement | null>(null);

  const countQuery = useUnreadNotificationsCountQuery();
  const listQuery = useNotificationsListQuery(
    { unreadOnly: false, page: 0, size: 5 },
    open,
  );
  const markReadMutation = useMarkNotificationReadMutation();
  const markAllMutation = useMarkAllNotificationsReadMutation();

  const closeAndRestoreFocus = useCallback((restoreFocus: boolean) => {
    setOpen(false);
    if (restoreFocus) {
      triggerRef.current?.focus();
    }
  }, []);

  useEffect(() => {
    if (!open) {
      return;
    }

    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape") {
        event.preventDefault();
        closeAndRestoreFocus(true);
      }
    };

    const handlePointerDown = (event: MouseEvent | TouchEvent) => {
      const target = event.target;
      if (
        wrapperRef.current &&
        target instanceof Node &&
        !wrapperRef.current.contains(target)
      ) {
        closeAndRestoreFocus(false);
      }
    };

    window.addEventListener("keydown", handleKeyDown);
    document.addEventListener("mousedown", handlePointerDown);
    document.addEventListener("touchstart", handlePointerDown);

    return () => {
      window.removeEventListener("keydown", handleKeyDown);
      document.removeEventListener("mousedown", handlePointerDown);
      document.removeEventListener("touchstart", handlePointerDown);
    };
  }, [open, closeAndRestoreFocus]);

  if (!activeUserId) {
    return null;
  }

  const unreadCount =
    listQuery.data?.unreadCount ?? countQuery.data?.unreadCount ?? 0;
  const displayBadgeCount = unreadCount > 99 ? "99+" : String(unreadCount);
  const items = listQuery.data?.items ?? [];

  const handleOpenNotification = async (item: NotificationResponse) => {
    setActionError(null);
    const safeUrl = sanitizeInternalActionUrl(item.actionUrl);
    if (!item.isRead) {
      try {
        await markReadMutation.mutateAsync(item.id);
      } catch (err) {
        const msg = getUserFriendlyErrorMessage(err);
        setActionError(msg);
        toast?.pushToast({
          tone: "error",
          title: "Không thể cập nhật thông báo",
          message: msg,
        });
        return;
      }
    }
    setOpen(false);
    if (safeUrl) {
      onBeforeNavigate?.();
      router.push(safeUrl);
    }
  };

  const handleMarkAllRead = async () => {
    setActionError(null);
    try {
      await markAllMutation.mutateAsync();
    } catch (err) {
      const msg = getUserFriendlyErrorMessage(err);
      setActionError(msg);
      toast?.pushToast({
        tone: "error",
        title: "Chưa đánh dấu được tất cả",
        message: msg,
      });
    }
  };

  return (
    <div ref={wrapperRef} className="relative">
      <button
        ref={triggerRef}
        id="notification-bell-btn"
        type="button"
        aria-label={
          unreadCount > 0
            ? `Thông báo (${unreadCount} chưa đọc)`
            : "Thông báo (0 chưa đọc)"
        }
        aria-expanded={open}
        aria-controls={popoverId}
        aria-haspopup="dialog"
        onClick={() => {
          setActionError(null);
          setOpen((prev) => !prev);
        }}
        className={cn(
          "relative inline-flex h-11 min-w-11 cursor-pointer items-center justify-center rounded-[var(--radius-control)] border border-border bg-surface px-2.5 text-text-primary transition-colors",
          "hover:bg-surface-tint focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta",
          open && "border-sage bg-sage-tint/50",
        )}
      >
        <Bell className="h-4.5 w-4.5 text-text-primary" aria-hidden="true" />
        {unreadCount > 0 && (
          <span
            data-testid="notification-unread-badge"
            className="absolute -right-1 -top-1 inline-flex min-w-5 items-center justify-center rounded-full bg-terracotta px-1.5 py-0.5 text-[11px] font-bold leading-none text-white tabular-nums shadow-xs"
          >
            {displayBadgeCount}
          </span>
        )}
      </button>

      {open && (
        <div
          id={popoverId}
          role="dialog"
          aria-label="Thông báo gần đây"
          className="fixed inset-x-3 top-[4.5rem] z-50 rounded-[var(--radius-panel)] border border-border bg-surface p-4 shadow-elevated sm:inset-x-auto sm:absolute sm:right-0 sm:top-full sm:mt-2 sm:w-96"
        >
          <div className="flex flex-wrap items-center justify-between gap-2 border-b border-border pb-3">
            <div className="flex items-center gap-2">
              <strong className="text-sm font-semibold text-text-primary">
                Thông báo
              </strong>
              <Badge variant="sage" className="text-[11px]">
                Cập nhật 30s
              </Badge>
            </div>

            {unreadCount > 0 && (
              <Button
                type="button"
                variant="ghost"
                size="sm"
                className="min-h-9 px-2 text-xs"
                isLoading={markAllMutation.isPending}
                leftIcon={<CheckCheck className="h-3.5 w-3.5" />}
                onClick={() => void handleMarkAllRead()}
              >
                Đọc tất cả
              </Button>
            )}
          </div>

          {actionError && (
            <p
              role="alert"
              className="mt-2.5 rounded-[var(--radius-control)] border border-danger/35 bg-danger-tint px-3 py-2 text-xs text-danger-ink"
            >
              {actionError}
            </p>
          )}

          <div className="mt-3 max-h-80 space-y-2 overflow-y-auto pr-0.5">
            {listQuery.isPending ? (
              <div className="space-y-2" aria-busy="true">
                <Skeleton className="h-16 w-full" />
                <Skeleton className="h-16 w-full" />
                <Skeleton className="h-16 w-full" />
              </div>
            ) : listQuery.isError ? (
              <div className="space-y-2 rounded-[var(--radius-control)] border border-border bg-surface-tint p-3.5 text-center">
                <p className="text-xs text-danger-ink">
                  {getUserFriendlyErrorMessage(listQuery.error)}
                </p>
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  className="min-h-9"
                  leftIcon={<RefreshCw className="h-3.5 w-3.5" />}
                  onClick={() => void listQuery.refetch()}
                >
                  Thử lại
                </Button>
              </div>
            ) : items.length === 0 ? (
              <div className="rounded-[var(--radius-control)] border border-border bg-surface-tint p-4 text-center">
                <p className="text-sm font-medium text-text-primary">
                  Bạn chưa có thông báo nào
                </p>
                <p className="mt-1 text-xs text-text-muted">
                  Các cập nhật công thức, đánh giá và bình luận sẽ hiển thị tại
                  đây.
                </p>
              </div>
            ) : (
              items.map((item) => {
                const safeUrl = sanitizeInternalActionUrl(item.actionUrl);
                const formattedTime = formatNotificationTimeVi(item.createdAt);
                const buttonLabel = item.isRead
                  ? safeUrl
                    ? "Mở"
                    : "Đã đọc"
                  : safeUrl
                    ? "Đọc & Mở"
                    : "Đọc";

                return (
                  <div
                    key={item.id}
                    className={cn(
                      "flex items-start justify-between gap-2.5 rounded-[var(--radius-control)] border p-3 transition-colors",
                      item.isRead
                        ? "border-border bg-surface"
                        : "border-sage/45 bg-sage-tint/55",
                    )}
                  >
                    <div className="min-w-0 flex-1">
                      <div className="flex items-center gap-1.5">
                        {!item.isRead && (
                          <span
                            aria-label="Chưa đọc"
                            className="h-2 w-2 shrink-0 rounded-full bg-terracotta"
                          />
                        )}
                        <p className="truncate text-xs font-semibold text-text-primary">
                          {item.title}
                        </p>
                      </div>
                      <p className="mt-1 line-clamp-2 text-xs leading-relaxed text-text-muted">
                        {item.message}
                      </p>
                      {formattedTime && (
                        <p className="mt-1 text-[11px] text-text-secondary tabular-nums">
                          {formattedTime}
                        </p>
                      )}
                    </div>

                    {(!item.isRead || safeUrl) && (
                      <Button
                        type="button"
                        variant="outline"
                        size="sm"
                        className="min-h-9 shrink-0 px-2.5 text-xs"
                        disabled={markReadMutation.isPending}
                        onClick={() => void handleOpenNotification(item)}
                      >
                        {buttonLabel}
                      </Button>
                    )}
                  </div>
                );
              })
            )}
          </div>

          <div className="mt-3 border-t border-border pt-3">
            <Link
              href="/notifications"
              onClick={() => {
                setOpen(false);
                onBeforeNavigate?.();
              }}
              className={buttonVariants({
                variant: "primary",
                size: "sm",
                fullWidth: true,
                className: "min-h-11",
              })}
            >
              <span>Xem tất cả thông báo</span>
              <ExternalLink className="h-3.5 w-3.5" aria-hidden="true" />
            </Link>
          </div>
        </div>
      )}
    </div>
  );
}

/**
 * Header Notification Bell with polling + dropdown.
 * Safely degrades to a direct `/notifications` link if mounted outside `QueryClientProvider`
 * in standalone unit tests.
 */
export function NotificationBell({ onBeforeNavigate }: NotificationBellProps) {
  const queryClient = useContext(QueryClientContext);
  const { user, isAuthenticated } = useAuth();

  if (!isAuthenticated || !user) {
    return null;
  }

  if (!queryClient) {
    return (
      <Link
        href="/notifications"
        aria-label="Thông báo"
        onClick={onBeforeNavigate}
        className="relative inline-flex h-11 min-w-11 items-center justify-center rounded-[var(--radius-control)] border border-border bg-surface px-2.5 text-text-primary transition-colors hover:bg-surface-tint"
      >
        <Bell className="h-4.5 w-4.5 text-text-primary" aria-hidden="true" />
      </Link>
    );
  }

  return (
    <NotificationBellInteractive
      key={user.id}
      onBeforeNavigate={onBeforeNavigate}
    />
  );
}
