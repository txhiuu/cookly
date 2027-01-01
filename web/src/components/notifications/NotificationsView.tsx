"use client";

import {
  Bell,
  CheckCheck,
  ChevronLeft,
  ChevronRight,
  ExternalLink,
  LogIn,
} from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { useAuth } from "@/components/providers/AuthProvider";
import { Badge } from "@/components/ui/badge";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { Container } from "@/components/ui/container";
import { EmptyState } from "@/components/ui/empty-state";
import { ErrorState } from "@/components/ui/error-state";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { Skeleton } from "@/components/ui/skeleton";
import { Heading, Text } from "@/components/ui/typography";
import { sanitizeInternalActionUrl } from "@/features/notifications/notifications-api";
import type { NotificationResponse } from "@/features/notifications/types";
import {
  useMarkAllNotificationsReadMutation,
  useMarkNotificationReadMutation,
  useNotificationsListQuery,
} from "@/features/notifications/use-notifications-query";
import { cn } from "@/lib/cn";
import { getUserFriendlyErrorMessage } from "@/lib/errors";

function formatTimestampVi(isoTimestamp: string): string {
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
    year: "numeric",
    hour: "2-digit",
    minute: "2-digit",
    timeZone: "Asia/Ho_Chi_Minh",
  }).format(parsed);
}

function NotificationsAuthenticatedContent() {
  const router = useRouter();
  const [unreadOnly, setUnreadOnly] = useState(false);
  const [page, setPage] = useState(0);
  const [feedback, setFeedback] = useState<{
    tone: "success" | "error";
    title: string;
    message: string;
  } | null>(null);

  const listQuery = useNotificationsListQuery({
    unreadOnly,
    page,
    size: 20,
  });
  const markReadMutation = useMarkNotificationReadMutation();
  const markAllMutation = useMarkAllNotificationsReadMutation();

  const data = listQuery.data;
  const unreadCount = data?.unreadCount ?? 0;
  const items = data?.items ?? [];
  const meta = data?.meta;
  const totalPages = Math.max(1, meta?.totalPages ?? 1);

  const handleNotificationAction = async (item: NotificationResponse) => {
    setFeedback(null);
    const safeUrl = sanitizeInternalActionUrl(item.actionUrl);

    if (!item.isRead) {
      try {
        await markReadMutation.mutateAsync(item.id);
      } catch (err) {
        setFeedback({
          tone: "error",
          title: "Không thể cập nhật trạng thái đọc",
          message: getUserFriendlyErrorMessage(err),
        });
        return;
      }
    }

    if (safeUrl) {
      router.push(safeUrl);
    }
  };

  const handleMarkAll = async () => {
    setFeedback(null);
    try {
      const result = await markAllMutation.mutateAsync();
      setFeedback({
        tone: "success",
        title: "Đã đánh dấu đã đọc",
        message: `Đã cập nhật ${result.res.updatedCount} thông báo sang trạng thái đã đọc.`,
      });
    } catch (err) {
      setFeedback({
        tone: "error",
        title: "Không thể đánh dấu tất cả",
        message: getUserFriendlyErrorMessage(err),
      });
    }
  };

  return (
    <section className="py-8 sm:py-12">
      <Container size="narrow" className="space-y-6">
        <header className="flex flex-col gap-4 border-b border-border pb-5 sm:flex-row sm:items-end sm:justify-between">
          <div>
            <p className="typo-section text-sage-ink">
              TÀI KHOẢN CỦA BẠN · CẬP NHẬT MỖI 30 GIÂY
            </p>
            <Heading as="h1" variant="h1" className="mt-1.5">
              Trung Tâm Thông Báo
            </Heading>
            <p className="mt-1.5 text-sm text-text-muted tabular-nums">
              Đang có{" "}
              <strong className="font-semibold text-text-primary">
                {unreadCount}
              </strong>{" "}
              thông báo chưa đọc.
            </p>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            <Button
              type="button"
              variant={!unreadOnly ? "primary" : "outline"}
              size="sm"
              className="min-h-11 tabular-nums"
              onClick={() => {
                setUnreadOnly(false);
                setPage(0);
              }}
            >
              Tất cả
            </Button>

            <Button
              type="button"
              variant={unreadOnly ? "primary" : "outline"}
              size="sm"
              className="min-h-11 tabular-nums"
              onClick={() => {
                setUnreadOnly(true);
                setPage(0);
              }}
            >
              Chưa đọc ({unreadCount})
            </Button>

            <Button
              type="button"
              variant="outline"
              size="sm"
              className="min-h-11"
              disabled={unreadCount === 0 || markAllMutation.isPending}
              isLoading={markAllMutation.isPending}
              leftIcon={<CheckCheck className="h-4 w-4" />}
              onClick={() => void handleMarkAll()}
            >
              Đánh dấu tất cả đã đọc
            </Button>
          </div>
        </header>

        {feedback && (
          <FeedbackBanner
            tone={feedback.tone}
            title={feedback.title}
            message={feedback.message}
            action={
              <Button
                type="button"
                variant="ghost"
                size="sm"
                onClick={() => setFeedback(null)}
              >
                Đóng
              </Button>
            }
          />
        )}

        {listQuery.isPending ? (
          <div className="space-y-3" aria-busy="true">
            <Skeleton className="h-24 w-full" />
            <Skeleton className="h-24 w-full" />
            <Skeleton className="h-24 w-full" />
          </div>
        ) : listQuery.isError ? (
          <ErrorState
            title="Chưa thể tải danh sách thông báo"
            message={getUserFriendlyErrorMessage(listQuery.error)}
            onRetry={() => void listQuery.refetch()}
          />
        ) : items.length === 0 ? (
          <EmptyState
            title={
              unreadOnly
                ? "Không có thông báo chưa đọc"
                : "Chưa có thông báo nào"
            }
            description={
              unreadOnly
                ? "Bạn đã xem toàn bộ thông báo chưa đọc gần đây."
                : "Khi công thức của bạn được duyệt hoặc có phản hồi mới từ cộng đồng, thông báo sẽ xuất hiện tại đây."
            }
            action={
              unreadOnly ? (
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  className="min-h-11"
                  onClick={() => {
                    setUnreadOnly(false);
                    setPage(0);
                  }}
                >
                  Xem tất cả thông báo
                </Button>
              ) : (
                <Link
                  href="/explore"
                  className={buttonVariants({
                    variant: "primary",
                    size: "sm",
                    className: "min-h-11",
                  })}
                >
                  Khám phá công thức
                </Link>
              )
            }
          />
        ) : (
          <>
            <ul className="space-y-3" aria-label="Danh sách thông báo">
              {items.map((item) => {
                const safeUrl = sanitizeInternalActionUrl(item.actionUrl);
                const timestampText = formatTimestampVi(item.createdAt);
                const ctaLabel = !item.isRead
                  ? safeUrl
                    ? "Đánh dấu đã đọc & Mở"
                    : "Đánh dấu đã đọc"
                  : safeUrl
                    ? "Xem liên kết"
                    : null;

                return (
                  <li
                    key={item.id}
                    className={cn(
                      "flex flex-col gap-3 rounded-[var(--radius-card)] border p-4 shadow-soft transition-colors sm:flex-row sm:items-center sm:justify-between sm:p-5",
                      item.isRead
                        ? "border-border bg-surface"
                        : "border-sage/45 bg-sage-tint/55",
                    )}
                  >
                    <div className="min-w-0 flex-1 space-y-1.5">
                      <div className="flex flex-wrap items-center gap-2">
                        <Badge variant={item.isRead ? "outline" : "sage"}>
                          {item.isRead ? "Đã đọc" : "Mới"}
                        </Badge>
                        <strong className="text-sm font-semibold text-text-primary sm:text-base">
                          {item.title}
                        </strong>
                      </div>

                      <p className="text-sm leading-relaxed text-text-muted">
                        {item.message}
                      </p>

                      {timestampText && (
                        <p className="text-xs text-text-secondary tabular-nums">
                          {timestampText}
                        </p>
                      )}
                    </div>

                    <div className="flex shrink-0 items-center gap-2">
                      {ctaLabel ? (
                        <Button
                          type="button"
                          variant={item.isRead ? "outline" : "primary"}
                          size="sm"
                          className="min-h-11"
                          disabled={markReadMutation.isPending}
                          rightIcon={
                            safeUrl ? (
                              <ExternalLink className="h-3.5 w-3.5" />
                            ) : undefined
                          }
                          onClick={() => void handleNotificationAction(item)}
                        >
                          {ctaLabel}
                        </Button>
                      ) : (
                        <span className="text-xs font-medium text-text-secondary">
                          Đã xem
                        </span>
                      )}
                    </div>
                  </li>
                );
              })}
            </ul>

            {totalPages > 1 && (
              <nav
                aria-label="Phân trang thông báo"
                className="flex flex-wrap items-center justify-between gap-3 border-t border-border pt-4"
              >
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  className="min-h-11"
                  disabled={page <= 0}
                  leftIcon={<ChevronLeft className="h-4 w-4" />}
                  onClick={() => setPage((prev) => Math.max(0, prev - 1))}
                >
                  Trang trước
                </Button>

                <span className="text-sm font-medium text-text-muted tabular-nums">
                  Trang {page + 1} / {totalPages}
                </span>

                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  className="min-h-11"
                  disabled={!meta?.hasNext}
                  rightIcon={<ChevronRight className="h-4 w-4" />}
                  onClick={() => setPage((prev) => prev + 1)}
                >
                  Trang sau
                </Button>
              </nav>
            )}
          </>
        )}
      </Container>
    </section>
  );
}

export function NotificationsView() {
  const { user, isAuthenticated, isHydrating } = useAuth();

  if (isHydrating) {
    return (
      <section aria-busy="true" className="py-10 sm:py-14">
        <Container size="narrow" className="space-y-4">
          <Skeleton className="h-9 w-64" />
          <Skeleton className="h-24 w-full" />
          <Skeleton className="h-24 w-full" />
        </Container>
      </section>
    );
  }

  if (!isAuthenticated || !user) {
    return (
      <section className="py-12 sm:py-16">
        <Container size="narrow">
          <Card variant="surface" className="shadow-soft">
            <CardContent className="space-y-4 p-6 text-center sm:p-8">
              <div className="mx-auto flex h-12 w-12 items-center justify-center rounded-full bg-sage-tint text-sage-ink">
                <Bell className="h-6 w-6" aria-hidden="true" />
              </div>
              <Heading as="h1" variant="h2">
                Đăng nhập để xem Trung Tâm Thông Báo
              </Heading>
              <Text muted className="mx-auto max-w-md">
                Thông báo về công thức, đánh giá, bình luận và báo cáo kiểm
                duyệt thuộc riêng tài khoản của bạn.
              </Text>
              <div className="flex flex-wrap justify-center gap-3 pt-2">
                <Link
                  href="/login?returnTo=/notifications"
                  className={buttonVariants({
                    variant: "primary",
                    size: "md",
                    className: "min-h-11",
                  })}
                >
                  <LogIn className="h-4 w-4" aria-hidden="true" />
                  <span>Đăng nhập ngay</span>
                </Link>
                <Link
                  href="/explore"
                  className={buttonVariants({
                    variant: "outline",
                    size: "md",
                    className: "min-h-11",
                  })}
                >
                  Khám phá công thức
                </Link>
              </div>
            </CardContent>
          </Card>
        </Container>
      </section>
    );
  }

  return <NotificationsAuthenticatedContent key={user.id} />;
}
