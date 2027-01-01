"use client";

import {
  AlertTriangle,
  ArrowLeft,
  Calendar,
  Edit3,
  Info,
  LogIn,
  Plus,
  RefreshCw,
  ShoppingBasket,
  Trash2,
} from "lucide-react";
import Link from "next/link";
import { useRef, useState } from "react";
import { ConfirmDialog } from "@/components/admin/ConfirmDialog";
import { useAuth } from "@/components/providers/AuthProvider";
import { Badge } from "@/components/ui/badge";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { Container } from "@/components/ui/container";
import { EmptyState } from "@/components/ui/empty-state";
import { ErrorState } from "@/components/ui/error-state";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { Skeleton } from "@/components/ui/skeleton";
import { useToast } from "@/components/ui/toast";
import { Heading, Text } from "@/components/ui/typography";
import {
  formatDateRangeLabelVi,
  formatFullDateVi,
} from "@/features/planner/date-utils";
import {
  formatShoppingQuantityDisplay,
  formatSourceRecipesSummary,
  formatUnavailableReasonVi,
  getIngredientGroupLabel,
  getMealSlotLabel,
} from "@/features/planner/planner-formatters";
import type { ShoppingListItemResponse } from "@/features/planner/types";
import {
  useDeleteShoppingItemMutation,
  useRegenerateShoppingListMutation,
  useShoppingListDetailQuery,
  useUpdateShoppingItemMutation,
} from "@/features/planner/use-planner-query";
import { useRateLimitCooldown } from "@/features/planner/use-rate-limit-cooldown";
import { cn } from "@/lib/cn";
import {
  BACKEND_ERROR_CODES,
  getUserFriendlyErrorMessage,
  normalizeApiError,
} from "@/lib/errors";
import { ManualShoppingItemDialog } from "./ManualShoppingItemDialog";

export interface ShoppingListDetailViewProps {
  listId: string;
}

export function ShoppingListDetailView({ listId }: ShoppingListDetailViewProps) {
  const { user, isAuthenticated, isHydrating } = useAuth();
  const { pushToast } = useToast();

  const [isAddManualOpen, setIsAddManualOpen] = useState(false);
  const [editingManualItem, setEditingManualItem] =
    useState<ShoppingListItemResponse | null>(null);
  const [itemToDelete, setItemToDelete] =
    useState<ShoppingListItemResponse | null>(null);
  const [isRegenConfirmOpen, setIsRegenConfirmOpen] = useState(false);
  const [togglingItemId, setTogglingItemId] = useState<string | null>(null);
  const [feedback, setFeedback] = useState<{
    tone: "success" | "warning" | "error";
    title: string;
    message: string;
  } | null>(null);

  const addManualBtnRef = useRef<HTMLButtonElement | null>(null);
  const regenBtnRef = useRef<HTMLButtonElement | null>(null);

  const detailQuery = useShoppingListDetailQuery(listId);
  const updateItemMutation = useUpdateShoppingItemMutation(listId);
  const deleteItemMutation = useDeleteShoppingItemMutation(listId);
  const regenerateMutation = useRegenerateShoppingListMutation(listId);
  const regenCooldown = useRateLimitCooldown();

  const handleToggleItem = async (item: ShoppingListItemResponse) => {
    if (togglingItemId === item.id || updateItemMutation.isPending) {
      return;
    }
    setTogglingItemId(item.id);
    setFeedback(null);
    try {
      await updateItemMutation.mutateAsync({
        itemId: item.id,
        payload: { isChecked: !item.isChecked },
      });
    } catch (error) {
      setFeedback({
        tone: "error",
        title: "Không thể cập nhật trạng thái mục",
        message: getUserFriendlyErrorMessage(error),
      });
    } finally {
      setTogglingItemId(null);
    }
  };

  const handleConfirmDeleteItem = async () => {
    if (!itemToDelete) {
      return;
    }
    try {
      await deleteItemMutation.mutateAsync(itemToDelete.id);
      const msg = `Đã xóa "${itemToDelete.ingredientName}" khỏi danh sách đi chợ.`;
      setFeedback({
        tone: "success",
        title: "Đã xóa mục nguyên liệu",
        message: msg,
      });
      pushToast({ tone: "success", title: "Đã xóa mục", message: msg });
      setItemToDelete(null);
    } catch (error) {
      setFeedback({
        tone: "error",
        title: "Không thể xóa mục",
        message: getUserFriendlyErrorMessage(error),
      });
      setItemToDelete(null);
    }
  };

  const handleConfirmRegenerate = async () => {
    if (regenCooldown.isCoolingDown) {
      return;
    }
    setFeedback(null);
    try {
      const updated = await regenerateMutation.mutateAsync(undefined);
      setIsRegenConfirmOpen(false);
      const staleNote =
        updated.staleItemsCount > 0
          ? ` Có ${updated.staleItemsCount} mục đã mua từ món bị gỡ được giữ lại với trạng thái STALE_FROM_PLAN.`
          : "";
      const msg = `Đã đồng bộ lại ${updated.totalItemsCount} mục nguyên liệu từ thực đơn, bảo toàn toàn bộ mục thủ công (MANUAL) và trạng thái đã mua.${staleNote}`;
      setFeedback({
        tone: updated.staleItemsCount > 0 ? "warning" : "success",
        title: "Đã cập nhật lại danh sách từ Thực đơn",
        message: msg,
      });
      pushToast({
        tone: "success",
        title: "Đã cập nhật danh sách",
        message: msg,
      });
    } catch (error) {
      const apiError = normalizeApiError(error);
      if (apiError.errorCode === BACKEND_ERROR_CODES.RATE_LIMIT_EXCEEDED) {
        regenCooldown.startCooldown(apiError.retryAfter);
      }
      setIsRegenConfirmOpen(false);
      setFeedback({
        tone: "error",
        title: "Không thể cập nhật lại từ Thực đơn",
        message: getUserFriendlyErrorMessage(apiError),
      });
    }
  };

  if (isHydrating) {
    return (
      <section
        aria-busy="true"
        aria-label="Đang tải chi tiết danh sách đi chợ"
        className="py-10 sm:py-14"
      >
        <Container className="space-y-6">
          <Skeleton className="h-6 w-44" />
          <Skeleton className="h-10 w-80 max-w-full" />
          <Skeleton className="h-44 w-full" />
          <Skeleton className="h-56 w-full" />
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
                  Chi tiết danh sách đi chợ
                </Heading>
                <Text variant="body" muted>
                  Đăng nhập để xem và đánh dấu danh sách đi chợ cá nhân của bạn.
                </Text>
              </div>
              <div className="flex justify-center">
                <Link
                  href={`/login?redirect=${encodeURIComponent(`/shopping-lists/${listId}`)}`}
                  className={buttonVariants({ variant: "primary", size: "md" })}
                >
                  <LogIn className="h-4 w-4" aria-hidden="true" />
                  <span>Đăng nhập để tiếp tục</span>
                </Link>
              </div>
            </CardContent>
          </Card>
        </Container>
      </section>
    );
  }

  if (detailQuery.isLoading) {
    return (
      <section
        aria-busy="true"
        aria-label="Đang tải chi tiết danh sách đi chợ"
        className="py-10 sm:py-14"
      >
        <Container className="space-y-6">
          <Skeleton className="h-9 w-80 max-w-full" />
          <Skeleton className="h-44 w-full" />
          <Skeleton className="h-56 w-full" />
        </Container>
      </section>
    );
  }

  if (detailQuery.isError || !detailQuery.data) {
    const apiErr = detailQuery.error
      ? normalizeApiError(detailQuery.error)
      : null;
    const isForbidden = apiErr?.status === 403;
    const isNotFound = apiErr?.status === 404;

    return (
      <section className="py-10 sm:py-14">
        <Container size="narrow" className="space-y-4">
          <Link
            href="/shopping-lists"
            className={buttonVariants({ variant: "outline", size: "sm" })}
          >
            <ArrowLeft className="h-4 w-4" aria-hidden="true" />
            <span>Quay lại Danh sách đi chợ</span>
          </Link>

          <ErrorState
            title={
              isForbidden
                ? "Không có quyền truy cập danh sách này"
                : isNotFound
                  ? "Không tìm thấy danh sách đi chợ"
                  : "Chưa thể tải chi tiết danh sách"
            }
            message={
              detailQuery.error
                ? getUserFriendlyErrorMessage(detailQuery.error)
                : "Danh sách đi chợ không tồn tại."
            }
            onRetry={
              isForbidden || isNotFound
                ? undefined
                : () => void detailQuery.refetch()
            }
          />
        </Container>
      </section>
    );
  }

  const detail = detailQuery.data;
  const nullQuantityItems = detail.items.filter((i) => i.quantity === null);
  const hasMassUnits = detail.items.some((i) => i.unit === "g");
  const hasVolumeUnits = detail.items.some((i) => i.unit === "ml");
  const showUnitSafetyNotice =
    detail.skippedEntries.length > 0 ||
    nullQuantityItems.length > 0 ||
    (hasMassUnits && hasVolumeUnits);

  return (
    <section className="py-8 sm:py-12">
      <Container className="space-y-6">
        {/* Top Breadcrumb & Link Back */}
        <div className="flex flex-wrap items-center gap-2">
          <Link
            href="/shopping-lists"
            className={buttonVariants({
              variant: "outline",
              size: "sm",
              className: "min-h-11",
            })}
          >
            <ArrowLeft className="h-4 w-4" aria-hidden="true" />
            <span>Tất cả danh sách</span>
          </Link>

          {detail.mealPlanId && (
            <Link
              href={
                detail.planFromDate
                  ? `/meal-planner?week=${encodeURIComponent(detail.planFromDate)}`
                  : "/meal-planner"
              }
              className={buttonVariants({
                variant: "outline",
                size: "sm",
                className: "min-h-11",
              })}
            >
              <Calendar className="h-4 w-4" aria-hidden="true" />
              <span>Xem Thực đơn gốc</span>
            </Link>
          )}
        </div>

        {/* Detail Header */}
        <div className="flex flex-col gap-4 lg:flex-row lg:items-end lg:justify-between">
          <div className="space-y-1.5">
            <p className="typo-eyebrow text-sage-ink">
              Chi tiết đi chợ · Bảo toàn đơn vị &amp; Cập nhật từ Thực đơn
            </p>
            <Heading as="h1" variant="h1">
              {detail.name}
            </Heading>
            <div className="flex flex-wrap items-center gap-2 text-sm text-text-muted tabular-nums">
              <span>
                Đã mua:{" "}
                <strong className="text-text-primary">
                  {detail.checkedItemsCount}/{detail.totalItemsCount}
                </strong>{" "}
                mục
              </span>
              {detail.mealPlanId && (
                <span>
                  · Thực đơn:{" "}
                  {formatDateRangeLabelVi(
                    detail.planFromDate,
                    detail.planToDate,
                  )}
                </span>
              )}
              {detail.staleItemsCount > 0 && (
                <span>
                  ·{" "}
                  <strong className="text-terracotta-ink">
                    {detail.staleItemsCount}
                  </strong>{" "}
                  mục nguồn đã gỡ (<code>STALE_FROM_PLAN</code>)
                </span>
              )}
              <span>
                · Chuẩn hóa an toàn <code>g</code> / <code>ml</code>, cấm ép{" "}
                <code>g ↔ ml</code>.
              </span>
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-2.5">
            {detail.mealPlanId && (
              <Button
                ref={regenBtnRef}
                type="button"
                variant="outline"
                size="sm"
                className="min-h-11 whitespace-nowrap"
                leftIcon={<RefreshCw className="h-4 w-4" aria-hidden="true" />}
                disabled={regenCooldown.isCoolingDown}
                onClick={() => setIsRegenConfirmOpen(true)}
              >
                {regenCooldown.isCoolingDown
                  ? `Đợi ${regenCooldown.secondsRemaining}s`
                  : "Cập nhật lại từ Thực đơn"}
              </Button>
            )}

            <Button
              ref={addManualBtnRef}
              type="button"
              variant="primary"
              size="sm"
              className="min-h-11 whitespace-nowrap"
              leftIcon={<Plus className="h-4 w-4" aria-hidden="true" />}
              onClick={() => setIsAddManualOpen(true)}
            >
              Thêm mục thủ công
            </Button>
          </div>
        </div>

        {feedback && (
          <FeedbackBanner
            tone={feedback.tone}
            title={feedback.title}
            message={feedback.message}
          />
        )}

        {/* Dynamic Meal Plan Explanation & Unit Safety Notice */}
        {showUnitSafetyNotice && (
          <div
            role="region"
            aria-label="Giải trình Thực đơn và Bảo toàn Nguyên liệu"
            className="space-y-2 rounded-[var(--radius-card)] border border-butter bg-butter-tint/55 p-4 text-sm text-text-primary"
          >
            <p className="flex items-center gap-2 font-semibold text-on-butter">
              <Info className="h-4 w-4 shrink-0" aria-hidden="true" />
              <span>
                Giải trình Thực đơn &amp; Bảo toàn Nguyên liệu (
                <span className="tabular-nums">
                  {detail.skippedEntries.length}
                </span>{" "}
                món bỏ qua)
              </span>
            </p>

            <ul className="space-y-1.5 pl-1 text-xs leading-relaxed text-text-primary sm:text-sm">
              {detail.skippedEntries.map((sk) => (
                <li key={sk.mealPlanEntryId}>
                  •{" "}
                  <strong className="tabular-nums">
                    {formatFullDateVi(sk.planDate)} (
                    {getMealSlotLabel(sk.mealSlot)})
                  </strong>
                  : <em>{sk.recipeTitleSnapshot}</em> —{" "}
                  {formatUnavailableReasonVi(sk.reason)} nên được bỏ qua khi
                  tổng hợp nguyên liệu.
                </li>
              ))}

              {nullQuantityItems.length > 0 && (
                <li>
                  •{" "}
                  <strong className="tabular-nums">
                    {nullQuantityItems.length}
                  </strong>{" "}
                  mục chưa rõ định lượng (<code>NULL</code>):{" "}
                  {nullQuantityItems.map((x) => x.ingredientName).join(", ")} —
                  hiển thị trung thực, không ép thành <code>0</code>.
                </li>
              )}

              {hasMassUnits && hasVolumeUnits && (
                <li>
                  • <strong>Không ép hệ đo:</strong> Các mục khối lượng (
                  <code>g</code>/<code>kg</code> → <code>g</code>) và thể tích (
                  <code>ml</code>/<code>l</code> → <code>ml</code>) luôn tách
                  dòng độc lập.
                </li>
              )}
            </ul>
          </div>
        )}

        {/* Grouped Items List */}
        {detail.items.length === 0 ? (
          <EmptyState
            title="Danh sách đi chợ đang trống"
            description="Hãy thêm mục thủ công hoặc cập nhật lại từ Thực đơn để hiển thị nguyên liệu cần mua."
            action={
              <Button
                type="button"
                variant="primary"
                onClick={() => setIsAddManualOpen(true)}
              >
                Thêm mục thủ công
              </Button>
            }
          />
        ) : (
          <div className="space-y-4">
            {detail.groups.map((group) => (
              <Card key={group.ingredientGroup}>
                <CardContent className="space-y-3 p-4 sm:p-6">
                  <div className="flex flex-wrap items-center justify-between gap-2 border-b border-border pb-2.5">
                    <h2 className="font-serif text-lg font-semibold text-text-primary">
                      {getIngredientGroupLabel(group.ingredientGroup)}
                    </h2>
                    <Badge variant="neutral" tabularNums>
                      {group.items.length} mục
                    </Badge>
                  </div>

                  <div className="space-y-2.5">
                    {group.items.map((item) => {
                      const isStale = item.sourceStatus === "STALE_FROM_PLAN";
                      const isManual = item.itemSource === "MANUAL";
                      const qtyDisplay = formatShoppingQuantityDisplay(
                        item.quantity,
                        item.unit,
                      );
                      const sourcesText = formatSourceRecipesSummary(
                        item.sourceRecipes,
                      );

                      return (
                        <div
                          key={item.id}
                          className={cn(
                            "flex flex-wrap items-center justify-between gap-3 rounded-[var(--radius-control)] border px-3.5 py-2.5 transition-colors",
                            isStale
                              ? "border-terracotta/70 bg-terracotta-tint/65"
                              : item.isChecked
                                ? "border-border bg-surface-tint opacity-85"
                                : "border-border bg-surface",
                          )}
                        >
                          <label className="flex min-h-11 min-w-0 flex-1 cursor-pointer items-center gap-3">
                            <input
                              type="checkbox"
                              checked={item.isChecked}
                              disabled={togglingItemId === item.id}
                              onChange={() => void handleToggleItem(item)}
                              aria-label={`Đánh dấu đã mua ${item.ingredientName}`}
                              className="h-5 w-5 shrink-0 accent-[var(--color-sage-ink)]"
                            />
                            <div className="min-w-0 flex-1">
                              <div
                                className={cn(
                                  "flex flex-wrap items-baseline gap-x-2 gap-y-0.5 text-sm sm:text-base",
                                  item.isChecked &&
                                    !isStale &&
                                    "text-text-muted line-through",
                                )}
                              >
                                <strong className="font-semibold text-text-primary">
                                  {item.ingredientName}
                                </strong>
                                <span
                                  className={cn(
                                    "text-sm tabular-nums",
                                    qtyDisplay.hasQuantity
                                      ? "font-medium text-sage-ink"
                                      : "text-text-muted",
                                  )}
                                >
                                  · {qtyDisplay.text}
                                </span>
                              </div>

                              {sourcesText && (
                                <p className="mt-0.5 text-xs leading-relaxed text-text-muted tabular-nums">
                                  Nguồn: {sourcesText}
                                </p>
                              )}
                              {isManual && !sourcesText && (
                                <p className="mt-0.5 text-xs text-text-muted">
                                  Thêm thủ công (bảo toàn khi cập nhật lại từ
                                  thực đơn)
                                </p>
                              )}
                              {isStale && (
                                <p className="mt-0.5 text-xs font-medium text-terracotta-ink">
                                  Mục này đã đánh dấu mua trước đó, món nguồn đã
                                  gỡ khỏi thực đơn.
                                </p>
                              )}
                            </div>
                          </label>

                          <div className="flex flex-wrap items-center gap-2">
                            {isStale ? (
                              <Badge variant="danger">
                                <AlertTriangle
                                  className="mr-1 h-3 w-3"
                                  aria-hidden="true"
                                />
                                Đã mua · Món nguồn đã gỡ khỏi thực đơn
                              </Badge>
                            ) : isManual ? (
                              <Badge variant="terracotta">
                                Thủ công (MANUAL)
                              </Badge>
                            ) : (
                              <Badge variant="outline">Từ thực đơn</Badge>
                            )}

                            {/* Only MANUAL items permit editing ingredient fields per Backend contract */}
                            {isManual && (
                              <Button
                                type="button"
                                variant="outline"
                                size="sm"
                                className="min-h-11 px-3 whitespace-nowrap"
                                leftIcon={<Edit3 className="h-3.5 w-3.5" aria-hidden="true" />}
                                aria-label={`Chỉnh sửa ${item.ingredientName}`}
                                onClick={() => setEditingManualItem(item)}
                              >
                                Sửa
                              </Button>
                            )}

                            <Button
                              type="button"
                              variant="outline"
                              size="sm"
                              className="min-h-11 px-3 whitespace-nowrap text-danger-ink hover:border-danger/50 hover:bg-danger-tint"
                              leftIcon={<Trash2 className="h-3.5 w-3.5" aria-hidden="true" />}
                              aria-label={`Xóa ${item.ingredientName}`}
                              onClick={() => setItemToDelete(item)}
                            >
                              Xóa
                            </Button>
                          </div>
                        </div>
                      );
                    })}
                  </div>
                </CardContent>
              </Card>
            ))}
          </div>
        )}
      </Container>

      {isAddManualOpen && (
        <ManualShoppingItemDialog
          isOpen
          listId={detail.id}
          returnFocusRef={addManualBtnRef}
          onClose={() => setIsAddManualOpen(false)}
          onSaved={(msg) => {
            setFeedback({
              tone: "success",
              title: "Đã thêm mục thủ công",
              message: msg,
            });
            pushToast({ tone: "success", title: "Đã thêm mục", message: msg });
          }}
        />
      )}

      {editingManualItem && (
        <ManualShoppingItemDialog
          key={editingManualItem.id}
          isOpen
          listId={detail.id}
          editingItem={editingManualItem}
          onClose={() => setEditingManualItem(null)}
          onSaved={(msg) => {
            setFeedback({
              tone: "success",
              title: "Đã cập nhật mục thủ công",
              message: msg,
            });
            pushToast({
              tone: "success",
              title: "Đã lưu thay đổi",
              message: msg,
            });
          }}
        />
      )}

      <ConfirmDialog
        isOpen={Boolean(itemToDelete)}
        title="Xóa mục khỏi danh sách đi chợ?"
        description={
          itemToDelete
            ? `Bạn chắc chắn muốn xóa "${itemToDelete.ingredientName}" khỏi danh sách đi chợ?`
            : undefined
        }
        confirmLabel="Xác nhận xóa"
        tone="danger"
        isConfirming={deleteItemMutation.isPending}
        onCancel={() => setItemToDelete(null)}
        onConfirm={() => void handleConfirmDeleteItem()}
      />

      <ConfirmDialog
        isOpen={isRegenConfirmOpen}
        title="Cập nhật lại danh sách từ Thực đơn?"
        description="Hệ thống sẽ tính lại các mục từ Thực đơn nguồn, giữ nguyên toàn bộ mục thủ công (MANUAL) và bảo toàn trạng thái đã mua. Các mục đã đánh dấu mua nhưng món nguồn đã bị gỡ khỏi thực đơn sẽ chuyển sang cảnh báo STALE_FROM_PLAN để bạn tự quyết định."
        confirmLabel="Cập nhật lại từ Thực đơn"
        tone="neutral"
        role="dialog"
        isConfirming={regenerateMutation.isPending}
        confirmDisabled={regenCooldown.isCoolingDown}
        returnFocusRef={regenBtnRef}
        onCancel={() => setIsRegenConfirmOpen(false)}
        onConfirm={() => void handleConfirmRegenerate()}
      />
    </section>
  );
}
