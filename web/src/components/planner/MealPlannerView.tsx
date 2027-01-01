"use client";

import {
  AlertTriangle,
  Calendar,
  CalendarPlus,
  ChevronLeft,
  ChevronRight,
  Edit3,
  ExternalLink,
  LogIn,
  Plus,
  ShoppingBasket,
  Trash2,
  UserPlus,
} from "lucide-react";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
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
  addDaysLocalDate,
  buildIsoWeekDays,
  formatDateRangeLabelVi,
  formatFullDateVi,
  getIsoWeekMonday,
  getLocalTodayDateString,
  isValidLocalDateString,
} from "@/features/planner/date-utils";
import {
  formatUnavailableReasonVi,
  getMealSlotLabel,
} from "@/features/planner/planner-formatters";
import {
  MEAL_SLOTS,
  type MealPlanEntryResponse,
  type MealSlot,
} from "@/features/planner/types";
import {
  useCurrentMealPlanQuery,
  useDeleteMealPlanEntryMutation,
  useMealPlanEntriesQuery,
  useMealPlansQuery,
} from "@/features/planner/use-planner-query";
import { buildRecipeDetailHref } from "@/features/recipes/recipe-detail-helpers";
import { cn } from "@/lib/cn";
import { getUserFriendlyErrorMessage, normalizeApiError } from "@/lib/errors";
import { CreateMealPlanDialog } from "./CreateMealPlanDialog";
import { GenerateShoppingListDialog } from "./GenerateShoppingListDialog";
import { MealSlotDialog } from "./MealSlotDialog";

interface SlotDialogTarget {
  planDate: string;
  mealSlot: MealSlot;
  existingEntry: MealPlanEntryResponse | null;
}

export function MealPlannerView() {
  const { user, isAuthenticated, isHydrating } = useAuth();
  const router = useRouter();
  const searchParams = useSearchParams();
  const { pushToast } = useToast();

  const initialRecipeParam = searchParams.get("recipeId")?.trim() || null;
  const weekParam = searchParams.get("week")?.trim() || null;

  const todayIso = useMemo(() => getLocalTodayDateString(), []);
  const currentIsoMonday = useMemo(() => getIsoWeekMonday(todayIso), [todayIso]);

  const [weekMonday, setWeekMonday] = useState<string>(() =>
    weekParam && isValidLocalDateString(weekParam)
      ? getIsoWeekMonday(weekParam)
      : currentIsoMonday,
  );
  const [selectedDate, setSelectedDate] = useState<string>(() =>
    weekParam && isValidLocalDateString(weekParam)
      ? getIsoWeekMonday(weekParam)
      : todayIso,
  );
  const [selectedPlanId, setSelectedPlanId] = useState<string | null>(null);
  const [slotDialogTarget, setSlotDialogTarget] =
    useState<SlotDialogTarget | null>(null);
  const [isGenerateDialogOpen, setIsGenerateDialogOpen] = useState(false);
  const [isCreatePlanDialogOpen, setIsCreatePlanDialogOpen] = useState(false);
  const [entryToDelete, setEntryToDelete] =
    useState<MealPlanEntryResponse | null>(null);
  const [bannerFeedback, setBannerFeedback] = useState<{
    tone: "success" | "warning" | "error";
    title: string;
    message: string;
  } | null>(null);

  const generateButtonRef = useRef<HTMLButtonElement | null>(null);
  const createPlanButtonRef = useRef<HTMLButtonElement | null>(null);

  const weekFromDate = weekMonday;
  const weekToDate = useMemo(() => addDaysLocalDate(weekMonday, 6), [weekMonday]);
  const weekDays = useMemo(
    () => buildIsoWeekDays(weekMonday, todayIso),
    [todayIso, weekMonday],
  );

  const mealPlansQuery = useMealPlansQuery();
  const currentPlanQuery = useCurrentMealPlanQuery({
    fromDate: weekFromDate,
    toDate: weekToDate,
  });

  const activePlan = useMemo(() => {
    const defaultPlan = currentPlanQuery.data?.plan ?? null;
    if (!selectedPlanId) {
      return defaultPlan;
    }
    return (
      mealPlansQuery.data?.find((p) => p.id === selectedPlanId) ?? defaultPlan
    );
  }, [currentPlanQuery.data?.plan, mealPlansQuery.data, selectedPlanId]);

  const isViewingCustomPlan = Boolean(
    activePlan &&
      currentPlanQuery.data?.plan &&
      activePlan.id !== currentPlanQuery.data.plan.id,
  );

  const customPlanEntriesQuery = useMealPlanEntriesQuery(
    isViewingCustomPlan ? activePlan?.id : null,
    weekFromDate,
    weekToDate,
    isViewingCustomPlan,
  );

  const deleteEntryMutation = useDeleteMealPlanEntryMutation();

  const activeEntries = useMemo<MealPlanEntryResponse[]>(() => {
    if (isViewingCustomPlan) {
      return customPlanEntriesQuery.data?.entries ?? [];
    }
    return currentPlanQuery.data?.entries ?? [];
  }, [
    currentPlanQuery.data?.entries,
    customPlanEntriesQuery.data?.entries,
    isViewingCustomPlan,
  ]);

  const entriesBySlotKey = useMemo(() => {
    const map = new Map<string, MealPlanEntryResponse>();
    for (const entry of activeEntries) {
      map.set(`${entry.planDate}|${entry.mealSlot}`, entry);
    }
    return map;
  }, [activeEntries]);

  const navigateWeek = (nextMonday: string, nextSelectedDate: string) => {
    setWeekMonday(nextMonday);
    setSelectedDate(nextSelectedDate);
    setBannerFeedback(null);
  };

  const handleConfirmDeleteEntry = async () => {
    if (!entryToDelete || !activePlan) {
      return;
    }
    try {
      await deleteEntryMutation.mutateAsync({
        planId: activePlan.id,
        entryId: entryToDelete.id,
      });
      const msg = `Đã gỡ "${entryToDelete.recipeTitleSnapshot}" khỏi ${getMealSlotLabel(entryToDelete.mealSlot)} ngày ${formatFullDateVi(entryToDelete.planDate)}.`;
      setBannerFeedback({
        tone: "success",
        title: "Đã gỡ món khỏi thực đơn",
        message: msg,
      });
      pushToast({ tone: "success", title: "Đã gỡ món", message: msg });
      setEntryToDelete(null);
    } catch (error) {
      setBannerFeedback({
        tone: "error",
        title: "Không thể gỡ món khỏi thực đơn",
        message: getUserFriendlyErrorMessage(error),
      });
      setEntryToDelete(null);
    }
  };

  if (isHydrating) {
    return (
      <section
        aria-busy="true"
        aria-label="Đang tải Thực đơn tuần"
        className="py-10 sm:py-14"
      >
        <Container className="space-y-6">
          <div className="space-y-3">
            <Skeleton className="h-5 w-44" />
            <Skeleton className="h-10 w-80 max-w-full" />
            <Skeleton className="h-5 w-96 max-w-full" />
          </div>
          <div className="grid grid-cols-1 gap-3 md:grid-cols-3 xl:grid-cols-7">
            {Array.from({ length: 7 }).map((_, idx) => (
              <Skeleton key={idx} className="h-72 w-full" />
            ))}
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
                <Calendar className="h-6 w-6" aria-hidden="true" />
              </div>

              <div className="space-y-2">
                <Heading variant="h1" as="h1">
                  Thực đơn tuần của bạn
                </Heading>
                <Text variant="body" muted>
                  Đăng nhập tài khoản Cookly để sắp xếp bữa sáng, bữa trưa, bữa
                  tối theo tuần ISO và tổng hợp danh sách đi chợ thông minh.
                </Text>
              </div>

              <div className="flex flex-col items-stretch justify-center gap-3 pt-2 sm:flex-row sm:items-center">
                <Link
                  href="/login?redirect=%2Fmeal-planner"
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

  const activeQuery = isViewingCustomPlan
    ? customPlanEntriesQuery
    : currentPlanQuery;
  const isInitialLoading = currentPlanQuery.isLoading || activeQuery.isLoading;
  const isQueryError = currentPlanQuery.isError || activeQuery.isError;
  const queryErrorObj = activeQuery.error ?? currentPlanQuery.error;
  const isForbiddenError =
    queryErrorObj && normalizeApiError(queryErrorObj).status === 403;

  const isCurrentWeek = weekMonday === currentIsoMonday;
  const unavailableCount = activeEntries.filter((e) => !e.recipeAvailable).length;
  const selectedDayInfo =
    weekDays.find((d) => d.date === selectedDate) ?? weekDays[0];

  return (
    <section className="py-8 sm:py-12">
      <Container className="space-y-6">
        {/* Page Header */}
        <div className="flex flex-col gap-4 lg:flex-row lg:items-end lg:justify-between">
          <div className="space-y-1.5">
            <p className="typo-eyebrow text-sage-ink">
              Thực đơn tuần · Lịch nấu Thứ Hai – Chủ Nhật
            </p>
            <Heading as="h1" variant="h1" className="tabular-nums">
              Thực Đơn Tuần ({formatDateRangeLabelVi(weekFromDate, weekToDate)})
            </Heading>
            <Text variant="body" muted>
              Mỗi khung bữa gồm 1 công thức đã xuất bản (<code>PUBLISHED</code>).
              Các món đã lưu trữ hoặc bị gỡ vẫn được giữ nguyên lịch sử kèm cảnh
              báo thay thế.
            </Text>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            <Button
              type="button"
              variant="outline"
              size="sm"
              className="min-h-11 whitespace-nowrap"
              leftIcon={<ChevronLeft className="h-4 w-4" aria-hidden="true" />}
              onClick={() => {
                const prevMonday = addDaysLocalDate(weekMonday, -7);
                navigateWeek(prevMonday, prevMonday);
              }}
            >
              Tuần trước
            </Button>

            <Button
              type="button"
              variant={isCurrentWeek ? "secondary" : "outline"}
              size="sm"
              className="min-h-11 whitespace-nowrap"
              onClick={() => navigateWeek(currentIsoMonday, todayIso)}
            >
              Tuần này
            </Button>

            <Button
              type="button"
              variant="outline"
              size="sm"
              className="min-h-11 whitespace-nowrap"
              rightIcon={<ChevronRight className="h-4 w-4" aria-hidden="true" />}
              onClick={() => {
                const nextMonday = addDaysLocalDate(weekMonday, 7);
                navigateWeek(nextMonday, nextMonday);
              }}
            >
              Tuần sau
            </Button>

            {activePlan && (
              <Button
                ref={generateButtonRef}
                type="button"
                variant="primary"
                size="sm"
                className="min-h-11 whitespace-nowrap"
                leftIcon={
                  <ShoppingBasket className="h-4 w-4" aria-hidden="true" />
                }
                onClick={() => setIsGenerateDialogOpen(true)}
              >
                Tạo Danh sách Đi chợ
              </Button>
            )}
          </div>
        </div>

        {/* Plan Switcher, Secondary Actions & Selected Day Indicator */}
        <div className="flex flex-col gap-3 rounded-[var(--radius-panel)] border border-border bg-surface p-4 sm:flex-row sm:items-center sm:justify-between">
          <div className="flex flex-wrap items-center gap-3">
            {mealPlansQuery.data && mealPlansQuery.data.length > 0 && (
              <div className="flex items-center gap-2">
                <label
                  htmlFor="meal-plan-select"
                  className="text-xs font-semibold uppercase tracking-wide whitespace-nowrap text-text-muted"
                >
                  Thực đơn:
                </label>
                <Select
                  id="meal-plan-select"
                  aria-label="Chọn thực đơn"
                  value={activePlan?.id ?? ""}
                  onChange={(e) => {
                    setSelectedPlanId(e.target.value || null);
                    setBannerFeedback(null);
                  }}
                  className="min-w-48"
                >
                  {mealPlansQuery.data.map((plan) => (
                    <option key={plan.id} value={plan.id}>
                      {plan.title}
                      {plan.defaultPlan ? " (Mặc định)" : ""}
                    </option>
                  ))}
                </Select>
              </div>
            )}

            <Badge variant="neutral" tabularNums>
              Đang chọn: {selectedDayInfo.weekdayLabel},{" "}
              {formatFullDateVi(selectedDayInfo.date)}
              {selectedDayInfo.isToday ? " · Hôm nay" : ""}
            </Badge>

            {unavailableCount > 0 && (
              <Badge variant="butter" tabularNums>
                {unavailableCount} món lịch sử không còn khả dụng
              </Badge>
            )}
          </div>

          <div className="flex flex-wrap items-center gap-2">
            <Button
              ref={createPlanButtonRef}
              type="button"
              variant="outline"
              size="sm"
              className="min-h-11 whitespace-nowrap"
              leftIcon={<CalendarPlus className="h-4 w-4" aria-hidden="true" />}
              onClick={() => setIsCreatePlanDialogOpen(true)}
            >
              Tạo thực đơn mới
            </Button>
            <Link
              href="/shopping-lists"
              className={buttonVariants({
                variant: "outline",
                size: "sm",
                className: "min-h-11",
              })}
            >
              <ShoppingBasket className="h-4 w-4" aria-hidden="true" />
              <span>Danh sách đi chợ</span>
            </Link>
          </div>
        </div>

        {bannerFeedback && (
          <FeedbackBanner
            tone={bannerFeedback.tone}
            title={bannerFeedback.title}
            message={bannerFeedback.message}
          />
        )}

        {/* Loading / Error / Week Grid */}
        {isInitialLoading ? (
          <div
            aria-busy="true"
            className="grid grid-cols-1 gap-3 md:grid-cols-3 xl:grid-cols-7"
          >
            {Array.from({ length: 7 }).map((_, idx) => (
              <Skeleton key={idx} className="h-72 w-full" />
            ))}
          </div>
        ) : isQueryError ? (
          <ErrorState
            title={
              isForbiddenError
                ? "Không có quyền truy cập thực đơn này"
                : "Chưa thể tải thực đơn tuần"
            }
            message={getUserFriendlyErrorMessage(queryErrorObj)}
            onRetry={() => {
              void currentPlanQuery.refetch();
              if (isViewingCustomPlan) {
                void customPlanEntriesQuery.refetch();
              }
            }}
          />
        ) : !activePlan ? (
          <EmptyState
            title="Chưa có thực đơn nào"
            description="Bạn có thể tạo thực đơn tuần để bắt đầu sắp xếp bữa ăn mỗi ngày."
            action={
              <Button
                type="button"
                variant="primary"
                onClick={() => setIsCreatePlanDialogOpen(true)}
              >
                Tạo thực đơn mới
              </Button>
            }
          />
        ) : (
          <>
            {activeEntries.length === 0 && (
              <FeedbackBanner
                tone="info"
                title={`Tuần ${formatDateRangeLabelVi(weekFromDate, weekToDate)} chưa có món nào`}
                message='Bấm "+ Chọn món" tại ô Bữa sáng, Bữa trưa hoặc Bữa tối bất kỳ để lên thực đơn.'
              />
            )}

            <div
              className="grid grid-cols-1 gap-3 md:grid-cols-3 xl:grid-cols-7"
              aria-label="Lịch thực đơn 7 ngày từ Thứ Hai đến Chủ Nhật"
            >
              {weekDays.map((day) => {
                const isSelectedDay = selectedDate === day.date;
                return (
                  <section
                    key={day.date}
                    aria-label={`${day.weekdayLabel} ${formatFullDateVi(day.date)}`}
                    className={cn(
                      "flex min-w-0 flex-col gap-2.5 rounded-[var(--radius-card)] border bg-surface p-3 transition-colors",
                      day.isToday
                        ? "border-sage-ink ring-1 ring-sage/30"
                        : isSelectedDay
                          ? "border-terracotta/70"
                          : "border-border",
                    )}
                  >
                    <button
                      type="button"
                      onClick={() => setSelectedDate(day.date)}
                      aria-pressed={isSelectedDay}
                      className="flex min-h-11 w-full items-center justify-between gap-2 rounded-[var(--radius-control)] px-1.5 py-1 text-left transition-colors hover:bg-surface-tint"
                    >
                      <div className="min-w-0">
                        <span className="block text-sm font-semibold text-text-primary tabular-nums">
                          {day.weekdayLabel} · {day.shortDateLabel}
                        </span>
                      </div>
                      {day.isToday && (
                        <Badge variant="sage" className="shrink-0">
                          Hôm nay
                        </Badge>
                      )}
                    </button>

                    <div className="flex flex-col gap-2.5">
                      {MEAL_SLOTS.map((slot) => {
                        const entry =
                          entriesBySlotKey.get(`${day.date}|${slot}`) ?? null;
                        const slotLabel = getMealSlotLabel(slot);

                        if (!entry) {
                          return (
                            <div
                              key={slot}
                              className="flex flex-col gap-2 rounded-[var(--radius-control)] border border-dashed border-border bg-surface p-2.5"
                            >
                              <span className="text-xs font-medium text-text-muted">
                                {slotLabel}
                              </span>
                              <Button
                                type="button"
                                variant="outline"
                                size="sm"
                                className="min-h-11 w-full justify-center whitespace-nowrap"
                                leftIcon={<Plus className="h-3.5 w-3.5" aria-hidden="true" />}
                                aria-label={`Chọn món cho ${slotLabel} ngày ${day.shortDateLabel}`}
                                onClick={() => {
                                  setSelectedDate(day.date);
                                  setSlotDialogTarget({
                                    planDate: day.date,
                                    mealSlot: slot,
                                    existingEntry: null,
                                  });
                                }}
                              >
                                Chọn món
                              </Button>
                            </div>
                          );
                        }

                        const detailHref =
                          entry.recipeAvailable && entry.recipeSummary?.slug
                            ? buildRecipeDetailHref(entry.recipeSummary.slug)
                            : null;

                        return (
                          <article
                            key={entry.id}
                            className={cn(
                              "flex min-w-0 flex-col gap-2 rounded-[var(--radius-control)] border p-2.5",
                              entry.recipeAvailable
                                ? "border-border bg-surface-tint"
                                : "border-danger/45 bg-danger-tint/70",
                            )}
                          >
                            <div className="flex flex-wrap items-center justify-between gap-1.5">
                              <span className="text-xs font-medium text-text-muted">
                                {slotLabel}
                              </span>
                              <Badge variant="neutral" tabularNums>
                                {entry.servings} phần
                              </Badge>
                            </div>

                            {detailHref ? (
                              <Link
                                href={detailHref}
                                className="group inline-flex items-start gap-1 text-sm font-semibold leading-snug text-text-primary hover:text-sage-ink"
                              >
                                <span className="break-words">
                                  {entry.recipeTitleSnapshot}
                                </span>
                                <ExternalLink
                                  className="mt-0.5 h-3 w-3 shrink-0 opacity-60 group-hover:opacity-100"
                                  aria-hidden="true"
                                />
                              </Link>
                            ) : (
                              <p className="break-words text-sm font-semibold leading-snug text-text-primary">
                                {entry.recipeTitleSnapshot}
                              </p>
                            )}

                            {!entry.recipeAvailable && (
                              <div className="rounded-[6px] border border-danger/30 bg-surface px-2 py-1 text-[11px] font-medium leading-snug text-danger-ink">
                                <span className="inline-flex items-center gap-1">
                                  <AlertTriangle
                                    className="h-3 w-3 shrink-0"
                                    aria-hidden="true"
                                  />
                                  Không còn khả dụng
                                </span>
                                <span className="mt-0.5 block text-[11px] text-text-muted">
                                  {formatUnavailableReasonVi(
                                    entry.unavailableReason,
                                  )}
                                </span>
                              </div>
                            )}

                            {entry.notes && (
                              <p className="break-words text-xs italic leading-relaxed text-text-muted">
                                {entry.notes}
                              </p>
                            )}

                            <div className="mt-auto flex flex-wrap items-center gap-1.5 pt-1">
                              <Button
                                type="button"
                                variant="outline"
                                size="sm"
                                className="min-h-11 min-w-[6.25rem] flex-1 px-2.5 whitespace-nowrap"
                                leftIcon={
                                  <Edit3
                                    className="h-3.5 w-3.5 shrink-0"
                                    aria-hidden="true"
                                  />
                                }
                                onClick={() => {
                                  setSelectedDate(day.date);
                                  setSlotDialogTarget({
                                    planDate: day.date,
                                    mealSlot: slot,
                                    existingEntry: entry,
                                  });
                                }}
                              >
                                {entry.recipeAvailable ? "Đổi món" : "Thay thế"}
                              </Button>

                              <Button
                                type="button"
                                variant="outline"
                                size="sm"
                                className="min-h-11 flex-1 basis-[4.5rem] px-2.5 whitespace-nowrap text-danger-ink hover:border-danger/50 hover:bg-danger-tint"
                                leftIcon={
                                  <Trash2
                                    className="h-3.5 w-3.5 shrink-0"
                                    aria-hidden="true"
                                  />
                                }
                                aria-label={`Xóa ${entry.recipeTitleSnapshot} khỏi ${slotLabel} ${day.shortDateLabel}`}
                                onClick={() => setEntryToDelete(entry)}
                              >
                                Xóa
                              </Button>
                            </div>
                          </article>
                        );
                      })}
                    </div>
                  </section>
                );
              })}
            </div>
          </>
        )}
      </Container>

      {slotDialogTarget && activePlan && (
        <MealSlotDialog
          key={`${activePlan.id}|${slotDialogTarget.planDate}|${slotDialogTarget.mealSlot}|${slotDialogTarget.existingEntry?.id ?? "new"}`}
          isOpen
          planId={activePlan.id}
          planDate={slotDialogTarget.planDate}
          mealSlot={slotDialogTarget.mealSlot}
          existingEntry={slotDialogTarget.existingEntry}
          initialRecipeId={initialRecipeParam}
          onClose={() => setSlotDialogTarget(null)}
          onSaved={(msg) => {
            setBannerFeedback({
              tone: "success",
              title: "Đã cập nhật thực đơn",
              message: msg,
            });
            pushToast({
              tone: "success",
              title: "Đã lưu thực đơn",
              message: msg,
            });
          }}
        />
      )}

      {isGenerateDialogOpen && activePlan && (
        <GenerateShoppingListDialog
          key={`${activePlan.id}|${weekFromDate}|${weekToDate}`}
          isOpen
          mealPlans={mealPlansQuery.data ?? [activePlan]}
          defaultMealPlanId={activePlan.id}
          defaultFromDate={weekFromDate}
          defaultToDate={weekToDate}
          returnFocusRef={generateButtonRef}
          onClose={() => setIsGenerateDialogOpen(false)}
          onSuccess={(outcome) => {
            setIsGenerateDialogOpen(false);
            pushToast({
              tone: "success",
              title: outcome.replayed
                ? "Đã khôi phục danh sách đi chợ"
                : "Đã tạo danh sách đi chợ",
              message: outcome.replayed
                ? `Đã mở lại "${outcome.shoppingList.name}" theo yêu cầu idempotent (HTTP 200).`
                : `Đã tạo "${outcome.shoppingList.name}" với ${outcome.shoppingList.totalItemsCount} mục nguyên liệu.`,
            });
            router.push(
              `/shopping-lists/${encodeURIComponent(outcome.shoppingList.id)}`,
            );
          }}
        />
      )}

      {isCreatePlanDialogOpen && (
        <CreateMealPlanDialog
          isOpen
          returnFocusRef={createPlanButtonRef}
          onClose={() => setIsCreatePlanDialogOpen(false)}
          onCreated={(created) => {
            setSelectedPlanId(created.id);
            pushToast({
              tone: "success",
              title: "Đã tạo thực đơn mới",
              message: `Đang chuyển sang "${created.title}".`,
            });
          }}
        />
      )}

      <ConfirmDialog
        isOpen={Boolean(entryToDelete)}
        title="Gỡ món khỏi thực đơn?"
        description={
          entryToDelete
            ? `Bạn chắc chắn muốn gỡ "${entryToDelete.recipeTitleSnapshot}" khỏi ${getMealSlotLabel(entryToDelete.mealSlot)} ngày ${formatFullDateVi(entryToDelete.planDate)}?`
            : undefined
        }
        confirmLabel="Xác nhận gỡ món"
        tone="danger"
        isConfirming={deleteEntryMutation.isPending}
        onCancel={() => setEntryToDelete(null)}
        onConfirm={() => void handleConfirmDeleteEntry()}
      />
    </section>
  );
}
