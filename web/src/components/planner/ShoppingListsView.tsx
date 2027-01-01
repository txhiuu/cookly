"use client";

import {
  AlertTriangle,
  ArrowRight,
  Calendar,
  ChevronLeft,
  ChevronRight,
  LogIn,
  Plus,
  ShoppingBasket,
  Trash2,
  UserPlus,
} from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useMemo, useRef, useState } from "react";
import { ConfirmDialog } from "@/components/admin/ConfirmDialog";
import { useAuth } from "@/components/providers/AuthProvider";
import { Badge } from "@/components/ui/badge";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { Container } from "@/components/ui/container";
import { EmptyState } from "@/components/ui/empty-state";
import { ErrorState } from "@/components/ui/error-state";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { Select } from "@/components/ui/select";
import { Skeleton } from "@/components/ui/skeleton";
import { useToast } from "@/components/ui/toast";
import { Heading, Text } from "@/components/ui/typography";
import {
  formatDateRangeLabelVi,
  getIsoWeekRange,
  getLocalTodayDateString,
} from "@/features/planner/date-utils";
import type {
  ShoppingListSortOption,
  ShoppingListSummaryResponse,
} from "@/features/planner/types";
import {
  useCurrentMealPlanQuery,
  useDeleteShoppingListMutation,
  useMealPlansQuery,
  useShoppingListsQuery,
} from "@/features/planner/use-planner-query";
import { getUserFriendlyErrorMessage, normalizeApiError } from "@/lib/errors";
import { CreateShoppingListDialog } from "./CreateShoppingListDialog";
import { GenerateShoppingListDialog } from "./GenerateShoppingListDialog";

const LIST_PAGE_SIZE = 12;

export function ShoppingListsView() {
  const { user, isAuthenticated, isHydrating } = useAuth();
  const router = useRouter();
  const { pushToast } = useToast();

  const [page, setPage] = useState(0);
  const [sort, setSort] = useState<ShoppingListSortOption>("createdAt,desc");
  const [isCreateOpen, setIsCreateOpen] = useState(false);
  const [isGenerateOpen, setIsGenerateOpen] = useState(false);
  const [listToDelete, setListToDelete] =
    useState<ShoppingListSummaryResponse | null>(null);
  const [feedback, setFeedback] = useState<{
    tone: "success" | "error";
    title: string;
    message: string;
  } | null>(null);

  const createBtnRef = useRef<HTMLButtonElement | null>(null);
  const generateBtnRef = useRef<HTMLButtonElement | null>(null);

  const listsQuery = useShoppingListsQuery({
    page,
    size: LIST_PAGE_SIZE,
    sort,
  });
  const mealPlansQuery = useMealPlansQuery();
  const currentPlanQuery = useCurrentMealPlanQuery(
    undefined,
    isGenerateOpen,
  );
  const deleteListMutation = useDeleteShoppingListMutation();

  const currentWeek = useMemo(
    () => getIsoWeekRange(getLocalTodayDateString()),
    [],
  );

  const handleConfirmDeleteList = async () => {
    if (!listToDelete) {
      return;
    }
    try {
      await deleteListMutation.mutateAsync(listToDelete.id);
      const msg = `Đã xóa danh sách "${listToDelete.name}".`;
      setFeedback({
        tone: "success",
        title: "Đã xóa danh sách đi chợ",
        message: msg,
      });
      pushToast({ tone: "success", title: "Đã xóa danh sách", message: msg });
      setListToDelete(null);
    } catch (error) {
      setFeedback({
        tone: "error",
        title: "Không thể xóa danh sách đi chợ",
        message: getUserFriendlyErrorMessage(error),
      });
      setListToDelete(null);
    }
  };

  if (isHydrating) {
    return (
      <section
        aria-busy="true"
        aria-label="Đang tải danh sách đi chợ"
        className="py-10 sm:py-14"
      >
        <Container className="space-y-6">
          <div className="space-y-3">
            <Skeleton className="h-5 w-40" />
            <Skeleton className="h-10 w-72 max-w-full" />
          </div>
          <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
            <Skeleton className="h-48 w-full" />
            <Skeleton className="h-48 w-full" />
            <Skeleton className="h-48 w-full" />
          </div>
        </Container>
      </section>
    );
  }

  if (!isAuthenticated || !user) {
    return (
      <section className="py-12 sm:py-16">
        <Container size="narrow">
          <Card variant="elevated">
            <CardContent className="space-y-5 p-6 text-center sm:p-10">
              <div className="mx-auto inline-flex h-12 w-12 items-center justify-center rounded-full bg-surface-tint text-sage-ink">
                <ShoppingBasket className="h-6 w-6" aria-hidden="true" />
              </div>

              <div className="space-y-2">
                <Heading variant="h1" as="h1">
                  Danh sách đi chợ
                </Heading>
                <Text variant="body" muted>
                  Đăng nhập tài khoản Cookly để tạo danh sách đi chợ từ thực đơn
                  tuần, tách nhóm nguyên liệu và đánh dấu các món đã mua.
                </Text>
              </div>

              <div className="flex flex-col items-stretch justify-center gap-3 pt-2 sm:flex-row sm:items-center">
                <Link
                  href="/login?redirect=%2Fshopping-lists"
                  className={buttonVariants({ variant: "primary", size: "md" })}
                >
                  <LogIn className="h-4 w-4" aria-hidden="true" />
                  <span>Đăng nhập</span>
                </Link>
                <Link
                  href="/register"
                  className={buttonVariants({ variant: "outline", size: "md" })}
                >
                  <UserPlus className="h-4 w-4" aria-hidden="true" />
                  <span>Tạo tài khoản mới</span>
                </Link>
              </div>
            </CardContent>
          </Card>
        </Container>
      </section>
    );
  }

  const availablePlans = mealPlansQuery.data?.length
    ? mealPlansQuery.data
    : currentPlanQuery.data?.plan
      ? [currentPlanQuery.data.plan]
      : [];
  const defaultPlanId =
    availablePlans.find((p) => p.defaultPlan)?.id ?? availablePlans[0]?.id ?? "";

  const isForbidden =
    listsQuery.isError && normalizeApiError(listsQuery.error).status === 403;
  const items = listsQuery.data?.items ?? [];
  const meta = listsQuery.data?.meta;
  const currentPage = meta?.page ?? page;
  const totalPages = meta?.totalPages ?? 0;

  return (
    <section className="py-8 sm:py-12">
      <Container className="space-y-6">
        <div className="flex flex-col gap-4 lg:flex-row lg:items-end lg:justify-between">
          <div className="space-y-1.5">
            <p className="typo-eyebrow text-sage-ink">
              Chuẩn bị đi chợ · Quản lý danh sách
            </p>
            <Heading as="h1" variant="h1">
              Danh Sách Đi Chợ
            </Heading>
            <Text variant="body" muted>
              Tổng hợp nguyên liệu theo nhóm từ Thực đơn tuần (chuẩn hóa đơn vị{" "}
              <code>g</code> / <code>ml</code>) hoặc tạo danh sách thủ công.
            </Text>
          </div>

          <div className="flex flex-wrap items-center gap-2.5">
            <Link
              href="/meal-planner"
              className={buttonVariants({
                variant: "outline",
                size: "sm",
                className: "min-h-11",
              })}
            >
              <Calendar className="h-4 w-4" aria-hidden="true" />
              <span>Thực đơn tuần</span>
            </Link>

            <Button
              ref={generateBtnRef}
              type="button"
              variant="outline"
              size="sm"
              className="min-h-11 whitespace-nowrap"
              leftIcon={<ShoppingBasket className="h-4 w-4" aria-hidden="true" />}
              onClick={() => setIsGenerateOpen(true)}
            >
              Tạo từ thực đơn
            </Button>

            <Button
              ref={createBtnRef}
              type="button"
              variant="primary"
              size="sm"
              className="min-h-11 whitespace-nowrap"
              leftIcon={<Plus className="h-4 w-4" aria-hidden="true" />}
              onClick={() => setIsCreateOpen(true)}
            >
              Tạo danh sách thủ công
            </Button>
          </div>
        </div>

        <div className="flex flex-wrap items-center justify-between gap-3 rounded-[var(--radius-panel)] border border-border bg-surface px-4 py-3">
          <p className="text-sm text-text-muted tabular-nums">
            Tổng cộng:{" "}
            <strong className="text-text-primary">
              {meta?.totalElements ?? items.length}
            </strong>{" "}
            danh sách
          </p>

          <div className="flex items-center gap-2">
            <label
              htmlFor="shopping-list-sort"
              className="text-xs font-semibold uppercase tracking-wide whitespace-nowrap text-text-muted"
            >
              Sắp xếp:
            </label>
            <Select
              id="shopping-list-sort"
              value={sort}
              onChange={(e) => {
                setSort(e.target.value as ShoppingListSortOption);
                setPage(0);
              }}
            >
              <option value="createdAt,desc">Mới tạo gần đây</option>
              <option value="updatedAt,desc">Cập nhật gần nhất</option>
              <option value="name,asc">Tên danh sách (A → Z)</option>
              <option value="createdAt,asc">Tạo cũ nhất trước</option>
            </Select>
          </div>
        </div>

        {feedback && (
          <FeedbackBanner
            tone={feedback.tone}
            title={feedback.title}
            message={feedback.message}
          />
        )}

        {listsQuery.isLoading ? (
          <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
            <Skeleton className="h-48 w-full" />
            <Skeleton className="h-48 w-full" />
            <Skeleton className="h-48 w-full" />
          </div>
        ) : listsQuery.isError ? (
          <ErrorState
            title={
              isForbidden
                ? "Không có quyền truy cập danh sách đi chợ"
                : "Chưa thể tải danh sách đi chợ"
            }
            message={getUserFriendlyErrorMessage(listsQuery.error)}
            onRetry={() => void listsQuery.refetch()}
          />
        ) : items.length === 0 ? (
          <EmptyState
            title="Chưa có danh sách đi chợ nào"
            description='Bấm "Tạo từ thực đơn" để tổng hợp nguyên liệu từ kế hoạch bữa ăn hoặc tạo một danh sách thủ công.'
            action={
              <Button
                type="button"
                variant="primary"
                onClick={() => setIsGenerateOpen(true)}
              >
                Tạo từ thực đơn
              </Button>
            }
          />
        ) : (
          <>
            <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
              {items.map((list) => {
                const progressPct =
                  list.totalItemsCount > 0
                    ? Math.round(
                        (list.checkedItemsCount / list.totalItemsCount) * 100,
                      )
                    : 0;
                return (
                  <Card
                    key={list.id}
                    className="flex flex-col justify-between transition-colors hover:border-sage/50"
                  >
                    <CardContent className="flex flex-1 flex-col gap-3 p-5">
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <Badge variant={list.mealPlanId ? "sage" : "neutral"}>
                          {list.mealPlanId ? "Từ thực đơn" : "Thủ công"}
                        </Badge>
                        {list.staleItemsCount > 0 && (
                          <Badge variant="terracotta" tabularNums>
                            <AlertTriangle
                              className="mr-1 h-3 w-3"
                              aria-hidden="true"
                            />
                            {list.staleItemsCount} món đã gỡ
                          </Badge>
                        )}
                      </div>

                      <div className="space-y-1">
                        <h2 className="font-serif text-lg font-semibold leading-snug text-text-primary">
                          {list.name}
                        </h2>
                        <p className="text-xs text-text-muted tabular-nums">
                          {list.mealPlanId
                            ? `Khoảng thực đơn: ${formatDateRangeLabelVi(
                                list.planFromDate,
                                list.planToDate,
                              )}`
                            : "Danh sách không gắn thực đơn"}
                        </p>
                      </div>

                      <div className="space-y-1.5 pt-1">
                        <div className="flex items-center justify-between text-xs text-text-muted tabular-nums">
                          <span>
                            Đã mua:{" "}
                            <strong className="text-text-primary">
                              {list.checkedItemsCount}/{list.totalItemsCount}
                            </strong>{" "}
                            mục
                          </span>
                          <span>{progressPct}%</span>
                        </div>
                        <div className="h-2 w-full overflow-hidden rounded-full bg-surface-tint">
                          <div
                            className="h-full rounded-full bg-sage-ink transition-all"
                            style={{ width: `${progressPct}%` }}
                          />
                        </div>
                      </div>

                      <div className="mt-auto flex flex-wrap items-center gap-2 border-t border-border pt-3">
                        <Link
                          href={`/shopping-lists/${encodeURIComponent(list.id)}`}
                          className={buttonVariants({
                            variant: "primary",
                            size: "sm",
                            className: "min-h-11 flex-1",
                          })}
                        >
                          <span>Mở danh sách</span>
                          <ArrowRight className="h-4 w-4" aria-hidden="true" />
                        </Link>
                        <Button
                          type="button"
                          variant="outline"
                          size="sm"
                          className="min-h-11 px-3 whitespace-nowrap text-danger-ink hover:border-danger/50 hover:bg-danger-tint"
                          leftIcon={<Trash2 className="h-4 w-4" aria-hidden="true" />}
                          aria-label={`Xóa danh sách ${list.name}`}
                          onClick={() => setListToDelete(list)}
                        >
                          Xóa
                        </Button>
                      </div>
                    </CardContent>
                  </Card>
                );
              })}
            </div>

            {totalPages > 1 && (
              <nav
                aria-label="Phân trang danh sách đi chợ"
                className="flex flex-wrap items-center justify-between gap-3 pt-2"
              >
                <p className="text-xs text-text-muted tabular-nums">
                  Trang {currentPage + 1} / {totalPages}
                </p>
                <div className="flex items-center gap-2">
                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    className="min-h-11 whitespace-nowrap"
                    leftIcon={<ChevronLeft className="h-4 w-4" aria-hidden="true" />}
                    disabled={currentPage <= 0}
                    onClick={() => setPage((p) => Math.max(0, p - 1))}
                  >
                    Trang trước
                  </Button>
                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    className="min-h-11 whitespace-nowrap"
                    rightIcon={<ChevronRight className="h-4 w-4" aria-hidden="true" />}
                    disabled={!meta?.hasNext && currentPage + 1 >= totalPages}
                    onClick={() => setPage((p) => p + 1)}
                  >
                    Trang sau
                  </Button>
                </div>
              </nav>
            )}
          </>
        )}
      </Container>

      {isCreateOpen && (
        <CreateShoppingListDialog
          isOpen
          returnFocusRef={createBtnRef}
          onClose={() => setIsCreateOpen(false)}
          onCreated={(created) => {
            setIsCreateOpen(false);
            pushToast({
              tone: "success",
              title: "Đã tạo danh sách",
              message: `Đã tạo "${created.name}".`,
            });
            router.push(`/shopping-lists/${encodeURIComponent(created.id)}`);
          }}
        />
      )}

      {isGenerateOpen && (
        <GenerateShoppingListDialog
          key={`${defaultPlanId}|${currentWeek.fromDate}|${currentWeek.toDate}`}
          isOpen
          mealPlans={availablePlans}
          defaultMealPlanId={defaultPlanId}
          defaultFromDate={currentWeek.fromDate}
          defaultToDate={currentWeek.toDate}
          returnFocusRef={generateBtnRef}
          onClose={() => setIsGenerateOpen(false)}
          onSuccess={(outcome) => {
            setIsGenerateOpen(false);
            pushToast({
              tone: "success",
              title: outcome.replayed
                ? "Đã khôi phục danh sách đi chợ"
                : "Đã tạo danh sách đi chợ",
              message: outcome.replayed
                ? `Đã mở lại "${outcome.shoppingList.name}" theo yêu cầu idempotent (HTTP 200).`
                : `Đã tạo "${outcome.shoppingList.name}" với ${outcome.shoppingList.totalItemsCount} mục.`,
            });
            router.push(
              `/shopping-lists/${encodeURIComponent(outcome.shoppingList.id)}`,
            );
          }}
        />
      )}

      <ConfirmDialog
        isOpen={Boolean(listToDelete)}
        title="Xóa danh sách đi chợ?"
        description={
          listToDelete
            ? `Bạn chắc chắn muốn xóa danh sách "${listToDelete.name}"? Các mục trong danh sách này sẽ không còn hiển thị.`
            : undefined
        }
        confirmLabel="Xác nhận xóa"
        tone="danger"
        isConfirming={deleteListMutation.isPending}
        onCancel={() => setListToDelete(null)}
        onConfirm={() => void handleConfirmDeleteList()}
      />
    </section>
  );
}
