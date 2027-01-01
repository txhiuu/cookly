"use client";

import {
  AlertTriangle,
  Bookmark,
  Check,
  Clock,
  Flame,
  RefreshCw,
  Search,
  Users,
} from "lucide-react";
import {
  useEffect,
  useId,
  useMemo,
  useState,
  type FormEvent,
  type RefObject,
} from "react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { CloudinaryImage } from "@/components/ui/cloudinary-image";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { FormField } from "@/components/ui/form-field";
import { Input } from "@/components/ui/input";
import { SearchInput } from "@/components/ui/search-input";
import { Textarea } from "@/components/ui/textarea";
import { useFavoritesListQuery } from "@/features/favorites/use-favorites-query";
import { formatFullDateVi } from "@/features/planner/date-utils";
import {
  formatQuantityNumberVi,
  formatUnavailableReasonVi,
  getMealSlotLabel,
  PLANNER_LIMITS,
} from "@/features/planner/planner-formatters";
import type { MealPlanEntryResponse, MealSlot } from "@/features/planner/types";
import {
  usePublishedRecipesForPlannerQuery,
  useUpdateMealPlanEntryMutation,
  useUpsertMealSlotMutation,
} from "@/features/planner/use-planner-query";
import { useRateLimitCooldown } from "@/features/planner/use-rate-limit-cooldown";
import type { RecipeSummaryResponse } from "@/features/recipes/types";
import { cn } from "@/lib/cn";
import {
  BACKEND_ERROR_CODES,
  getUserFriendlyErrorMessage,
  normalizeApiError,
} from "@/lib/errors";
import { validatePlainTextInput } from "@/lib/text-validation";
import { PlannerModal } from "./PlannerModal";

export interface MealSlotDialogProps {
  isOpen: boolean;
  planId: string;
  planDate: string;
  mealSlot: MealSlot;
  existingEntry: MealPlanEntryResponse | null;
  initialRecipeId?: string | null;
  returnFocusRef?: RefObject<HTMLElement | null>;
  onClose: () => void;
  onSaved: (message: string) => void;
}

type PickerTab = "published" | "favorites";

export function MealSlotDialog({
  isOpen,
  planId,
  planDate,
  mealSlot,
  existingEntry,
  initialRecipeId = null,
  returnFocusRef,
  onClose,
  onSaved,
}: MealSlotDialogProps) {
  const isEditing = Boolean(existingEntry);
  const isReplacingUnavailable = Boolean(
    existingEntry && !existingEntry.recipeAvailable,
  );

  const [pickerTab, setPickerTab] = useState<PickerTab>("published");
  const [searchInput, setSearchInput] = useState("");
  const [debouncedSearch, setDebouncedSearch] = useState("");
  const [selectedRecipeId, setSelectedRecipeId] = useState<string>(
    existingEntry?.recipeAvailable
      ? existingEntry.recipeId
      : (initialRecipeId ?? ""),
  );
  const [servingsText, setServingsText] = useState<string>(
    String(existingEntry?.servings ?? 2),
  );
  const [hasEditedServings, setHasEditedServings] = useState<boolean>(
    Boolean(existingEntry),
  );
  const [notes, setNotes] = useState<string>(existingEntry?.notes ?? "");
  const [fieldError, setFieldError] = useState<string | null>(null);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [occupiedConflict, setOccupiedConflict] = useState(false);

  const servingsInputId = useId();
  const notesInputId = useId();

  const upsertMutation = useUpsertMealSlotMutation();
  const updateMutation = useUpdateMealPlanEntryMutation();
  const rateLimit = useRateLimitCooldown();
  const isSubmitting = upsertMutation.isPending || updateMutation.isPending;

  useEffect(() => {
    if (!isOpen) {
      return;
    }
    const timer = window.setTimeout(() => {
      setDebouncedSearch(searchInput.trim());
    }, 220);
    return () => window.clearTimeout(timer);
  }, [isOpen, searchInput]);

  const publishedQuery = usePublishedRecipesForPlannerQuery(
    debouncedSearch || undefined,
    isOpen,
  );
  const favoritesQuery = useFavoritesListQuery(
    { page: 0, size: 25, includeUnavailable: false, sort: "createdAt,desc" },
    isOpen && pickerTab === "favorites",
  );

  const publishedRecipes = useMemo<RecipeSummaryResponse[]>(() => {
    const baseList = (publishedQuery.data ?? []).filter(
      (r) => r.status === "PUBLISHED",
    );
    if (
      existingEntry?.recipeAvailable &&
      existingEntry.recipeSummary &&
      existingEntry.recipeSummary.status === "PUBLISHED" &&
      !baseList.some((r) => r.id === existingEntry.recipeId)
    ) {
      return [existingEntry.recipeSummary, ...baseList];
    }
    return baseList;
  }, [existingEntry, publishedQuery.data]);

  const favoritePublishedRecipes = useMemo<RecipeSummaryResponse[]>(() => {
    const favItems = favoritesQuery.data?.items ?? [];
    const normalizedSearch = debouncedSearch.toLowerCase();
    return favItems
      .filter(
        (item) => item.recipeAvailable && item.recipe.status === "PUBLISHED",
      )
      .map((item) => item.recipe)
      .filter(
        (recipe) =>
          !normalizedSearch ||
          recipe.title.toLowerCase().includes(normalizedSearch) ||
          (recipe.category?.name.toLowerCase().includes(normalizedSearch) ??
            false),
      );
  }, [debouncedSearch, favoritesQuery.data]);

  const displayedRecipes =
    pickerTab === "published" ? publishedRecipes : favoritePublishedRecipes;
  const activeRecipeQuery =
    pickerTab === "published" ? publishedQuery : favoritesQuery;

  const selectedRecipeMeta = useMemo(() => {
    return (
      publishedRecipes.find((r) => r.id === selectedRecipeId) ??
      favoritePublishedRecipes.find((r) => r.id === selectedRecipeId) ??
      (existingEntry?.recipeAvailable ? existingEntry.recipeSummary : null)
    );
  }, [
    existingEntry,
    favoritePublishedRecipes,
    publishedRecipes,
    selectedRecipeId,
  ]);

  const handleSelectRecipe = (recipe: RecipeSummaryResponse) => {
    setSelectedRecipeId(recipe.id);
    setFieldError(null);
    setSubmitError(null);
    if (!hasEditedServings && !existingEntry) {
      const clamped = Math.min(
        PLANNER_LIMITS.entryServingsMax,
        Math.max(PLANNER_LIMITS.entryServingsMin, recipe.servings || 1),
      );
      setServingsText(String(clamped));
    }
  };

  const executeSave = async (replaceIfOccupied: boolean) => {
    setFieldError(null);
    setSubmitError(null);

    if (!selectedRecipeId) {
      setFieldError("Vui lòng chọn một công thức đã xuất bản (PUBLISHED).");
      return;
    }

    const parsedServings = Number(servingsText.trim());
    if (
      !Number.isInteger(parsedServings) ||
      parsedServings < PLANNER_LIMITS.entryServingsMin ||
      parsedServings > PLANNER_LIMITS.entryServingsMax
    ) {
      setFieldError(
        `Số khẩu phần phải là số nguyên từ ${PLANNER_LIMITS.entryServingsMin} đến ${PLANNER_LIMITS.entryServingsMax}.`,
      );
      return;
    }

    const notesError = validatePlainTextInput(notes, {
      fieldLabel: "Ghi chú bữa ăn",
      required: false,
      maxLength: PLANNER_LIMITS.entryNotesMax,
    });
    if (notesError) {
      setFieldError(notesError);
      return;
    }

    const trimmedNotes = notes.trim();
    const sameAvailableRecipeUpdate =
      existingEntry &&
      existingEntry.recipeAvailable &&
      existingEntry.recipeId === selectedRecipeId &&
      !occupiedConflict;

    try {
      let savedEntry: MealPlanEntryResponse;
      if (sameAvailableRecipeUpdate) {
        savedEntry = await updateMutation.mutateAsync({
          planId,
          entryId: existingEntry.id,
          payload: {
            servings: parsedServings,
            notes: trimmedNotes || null,
            clearNotes: !trimmedNotes && Boolean(existingEntry.notes),
          },
        });
      } else {
        savedEntry = await upsertMutation.mutateAsync({
          planId,
          payload: {
            planDate,
            mealSlot,
            recipeId: selectedRecipeId,
            servings: parsedServings,
            notes: trimmedNotes || null,
            replaceIfOccupied: Boolean(existingEntry) || replaceIfOccupied,
          },
        });
      }

      const slotText = getMealSlotLabel(mealSlot);
      onSaved(
        `Đã lưu "${savedEntry.recipeTitleSnapshot}" (${savedEntry.servings} phần) vào ${slotText} ngày ${formatFullDateVi(planDate)}.`,
      );
      onClose();
    } catch (error) {
      const apiError = normalizeApiError(error);
      if (apiError.errorCode === BACKEND_ERROR_CODES.MEAL_SLOT_ALREADY_OCCUPIED) {
        setOccupiedConflict(true);
      } else if (apiError.errorCode === BACKEND_ERROR_CODES.RATE_LIMIT_EXCEEDED) {
        rateLimit.startCooldown(apiError.retryAfter);
      }
      setSubmitError(getUserFriendlyErrorMessage(apiError));
    }
  };

  const handleSubmit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (isSubmitting || rateLimit.isCoolingDown) {
      return;
    }
    void executeSave(false);
  };

  const dialogTitle = isReplacingUnavailable
    ? `Thay thế món cho ${getMealSlotLabel(mealSlot)} (${formatFullDateVi(planDate)})`
    : isEditing
      ? `Chỉnh sửa ${getMealSlotLabel(mealSlot)} (${formatFullDateVi(planDate)})`
      : `Thêm món vào ${getMealSlotLabel(mealSlot)} (${formatFullDateVi(planDate)})`;

  const formId = `meal-slot-form-${planDate}-${mealSlot}`;

  return (
    <PlannerModal
      isOpen={isOpen}
      eyebrow="Thực đơn tuần ISO · Công thức PUBLISHED"
      title={dialogTitle}
      description="Chỉ những công thức đang công khai (PUBLISHED) mới có thể xếp vào thực đơn."
      isBusy={isSubmitting}
      returnFocusRef={returnFocusRef}
      onClose={onClose}
      maxWidthClassName="max-w-2xl"
      footer={
        <>
          <Button
            type="button"
            variant="outline"
            disabled={isSubmitting}
            onClick={onClose}
          >
            Hủy
          </Button>
          {occupiedConflict ? (
            <Button
              type="button"
              variant="secondary"
              isLoading={isSubmitting}
              disabled={rateLimit.isCoolingDown}
              onClick={() => void executeSave(true)}
            >
              <RefreshCw className="h-4 w-4" aria-hidden="true" />
              {rateLimit.isCoolingDown
                ? `Thử lại sau ${rateLimit.secondsRemaining}s`
                : "Xác nhận thay thế món đang có"}
            </Button>
          ) : (
            <Button
              type="submit"
              form={formId}
              variant="primary"
              isLoading={isSubmitting}
              loadingLabel="Đang lưu..."
              disabled={rateLimit.isCoolingDown}
            >
              {rateLimit.isCoolingDown
                ? `Đợi ${rateLimit.secondsRemaining}s`
                : isReplacingUnavailable
                  ? "Thay thế món trong slot"
                  : isEditing
                    ? "Lưu thay đổi"
                    : "Thêm vào thực đơn"}
            </Button>
          )}
        </>
      }
    >
      <form id={formId} onSubmit={handleSubmit} className="space-y-4">
        {isReplacingUnavailable && existingEntry && (
          <FeedbackBanner
            tone="warning"
            title={`Món trước đó "${existingEntry.recipeTitleSnapshot}" không còn khả dụng`}
            message={`${formatUnavailableReasonVi(existingEntry.unavailableReason)}. Hãy chọn một công thức PUBLISHED mới để thay thế, hoặc đóng để giữ nguyên lịch sử.`}
          />
        )}

        {submitError && (
          <FeedbackBanner
            tone={occupiedConflict ? "warning" : "error"}
            title={
              occupiedConflict
                ? "Khung giờ này vừa được lên lịch trước đó"
                : "Chưa thể lưu vào thực đơn"
            }
            message={submitError}
          />
        )}

        {occupiedConflict && (
          <div className="rounded-[var(--radius-control)] border border-butter bg-butter-tint/60 p-3.5 text-sm text-text-primary">
            <p className="flex items-center gap-2 font-semibold text-on-butter">
              <AlertTriangle className="h-4 w-4 shrink-0" aria-hidden="true" />
              Xác nhận ghi đè khung bữa
            </p>
            <p className="mt-1 text-xs leading-relaxed text-text-muted">
              Hệ thống không tự ý ghi đè khi phát hiện slot đã có món (HTTP 409{" "}
              <code>MEAL_SLOT_ALREADY_OCCUPIED</code>). Toàn bộ công thức, khẩu
              phần và ghi chú bạn vừa nhập được giữ nguyên bên dưới để bạn bấm{" "}
              <strong>&ldquo;Xác nhận thay thế món đang có&rdquo;</strong> nếu
              muốn ghi đè.
            </p>
          </div>
        )}

        {/* Recipe Selector Tabs & Search */}
        <div className="space-y-2.5">
          <div
            role="tablist"
            aria-label="Nguồn chọn công thức"
            className="inline-flex rounded-[var(--radius-control)] border border-border bg-surface-tint p-1"
          >
            <button
              type="button"
              role="tab"
              aria-selected={pickerTab === "published"}
              onClick={() => setPickerTab("published")}
              className={cn(
                "inline-flex min-h-10 items-center gap-1.5 rounded-[var(--radius-control)] px-3 py-1.5 text-xs font-semibold transition-colors",
                pickerTab === "published"
                  ? "bg-surface text-sage-ink shadow-xs"
                  : "text-text-muted hover:text-text-primary",
              )}
            >
              <Search className="h-3.5 w-3.5" aria-hidden="true" />
              <span>Công thức PUBLISHED</span>
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={pickerTab === "favorites"}
              onClick={() => setPickerTab("favorites")}
              className={cn(
                "inline-flex min-h-10 items-center gap-1.5 rounded-[var(--radius-control)] px-3 py-1.5 text-xs font-semibold transition-colors",
                pickerTab === "favorites"
                  ? "bg-surface text-sage-ink shadow-xs"
                  : "text-text-muted hover:text-text-primary",
              )}
            >
              <Bookmark className="h-3.5 w-3.5" aria-hidden="true" />
              <span>Món đã lưu</span>
            </button>
          </div>

          <SearchInput
            id={`slot-picker-search-${planDate}-${mealSlot}`}
            aria-label="Tìm công thức đã xuất bản"
            placeholder="Tìm theo tên món ăn hoặc danh mục..."
            value={searchInput}
            onChange={(e) => setSearchInput(e.target.value)}
            onClear={() => setSearchInput("")}
          />

          <div
            role="radiogroup"
            aria-label="Danh sách công thức khả dụng"
            className="max-h-64 space-y-2 overflow-y-auto rounded-[var(--radius-control)] border border-border bg-background/50 p-2"
          >
            {activeRecipeQuery.isLoading ? (
              <p className="py-6 text-center text-sm text-text-muted">
                Đang tải danh sách công thức...
              </p>
            ) : activeRecipeQuery.isError ? (
              <div className="space-y-2 p-3 text-center">
                <p className="text-sm text-danger-ink">
                  {getUserFriendlyErrorMessage(activeRecipeQuery.error)}
                </p>
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  onClick={() => void activeRecipeQuery.refetch()}
                >
                  Thử lại
                </Button>
              </div>
            ) : displayedRecipes.length === 0 ? (
              <p className="py-6 text-center text-sm text-text-muted">
                {pickerTab === "favorites"
                  ? "Chưa có công thức đã lưu nào khớp từ khóa."
                  : "Không tìm thấy công thức PUBLISHED phù hợp."}
              </p>
            ) : (
              displayedRecipes.map((recipe) => {
                const isSelected = selectedRecipeId === recipe.id;
                const hasCalories =
                  recipe.calories !== null &&
                  recipe.calories !== undefined &&
                  Number.isFinite(recipe.calories);
                return (
                  <button
                    key={recipe.id}
                    type="button"
                    role="radio"
                    aria-checked={isSelected}
                    onClick={() => handleSelectRecipe(recipe)}
                    className={cn(
                      "flex min-h-14 w-full items-center gap-3 rounded-[var(--radius-control)] border p-2.5 text-left transition-colors",
                      isSelected
                        ? "border-sage-ink bg-sage-tint"
                        : "border-border bg-surface hover:bg-surface-tint",
                    )}
                  >
                    <CloudinaryImage
                      src={recipe.coverImageUrl ?? null}
                      alt={recipe.title}
                      aspectRatio="4/3"
                      sizes="64px"
                      containerClassName="h-12 w-16 shrink-0 rounded-[6px] border border-border"
                      fallbackLabel={recipe.title}
                    />
                    <div className="min-w-0 flex-1">
                      <div className="flex items-center gap-2">
                        <span className="truncate text-sm font-semibold text-text-primary">
                          {recipe.title}
                        </span>
                        {isSelected && (
                          <Check
                            className="h-4 w-4 shrink-0 text-sage-ink"
                            aria-hidden="true"
                          />
                        )}
                      </div>
                      <div className="mt-0.5 flex flex-wrap items-center gap-x-2.5 gap-y-0.5 text-xs text-text-muted tabular-nums">
                        {recipe.category?.name && (
                          <span>{recipe.category.name}</span>
                        )}
                        <span className="inline-flex items-center gap-1">
                          <Clock className="h-3 w-3" aria-hidden="true" />
                          {recipe.totalTimeMinutes} phút
                        </span>
                        <span className="inline-flex items-center gap-1">
                          <Users className="h-3 w-3" aria-hidden="true" />
                          {recipe.servings} phần gốc
                        </span>
                        <span className="inline-flex items-center gap-1">
                          <Flame className="h-3 w-3" aria-hidden="true" />
                          {hasCalories
                            ? `${formatQuantityNumberVi(recipe.calories!)} kcal`
                            : "Chưa có dữ liệu dinh dưỡng"}
                        </span>
                      </div>
                    </div>
                  </button>
                );
              })
            )}
          </div>

          {selectedRecipeMeta && (
            <div className="flex flex-wrap items-center justify-between gap-2 rounded-[var(--radius-control)] border border-sage/30 bg-sage-tint/70 px-3 py-2 text-xs">
              <span className="font-medium text-sage-ink">
                Đang chọn: <strong>{selectedRecipeMeta.title}</strong>
              </span>
              <Badge variant="sage" tabularNums>
                Khẩu phần gốc: {selectedRecipeMeta.servings} phần
              </Badge>
            </div>
          )}
        </div>

        {/* Servings & Optional Notes */}
        <div className="grid gap-4 sm:grid-cols-2">
          <FormField
            htmlFor={servingsInputId}
            label="Số khẩu phần dự kiến (1–50)"
            required
            hint="Nguyên liệu đi chợ sẽ tự quy đổi theo tỷ lệ khẩu phần này."
          >
            <Input
              id={servingsInputId}
              type="number"
              min={PLANNER_LIMITS.entryServingsMin}
              max={PLANNER_LIMITS.entryServingsMax}
              step={1}
              value={servingsText}
              onChange={(e) => {
                setServingsText(e.target.value);
                setHasEditedServings(true);
                setFieldError(null);
              }}
              className="tabular-nums"
            />
          </FormField>

          <FormField
            htmlFor={notesInputId}
            label="Ghi chú bữa ăn (tùy chọn)"
            hint={`${notes.trim().length}/${PLANNER_LIMITS.entryNotesMax} ký tự · Không chứa thẻ HTML.`}
          >
            <Textarea
              id={notesInputId}
              rows={2}
              maxLength={PLANNER_LIMITS.entryNotesMax}
              value={notes}
              onChange={(e) => {
                setNotes(e.target.value);
                setFieldError(null);
              }}
              placeholder="Ví dụ: Nấu ít cay cho trẻ nhỏ..."
            />
          </FormField>
        </div>

        {fieldError && (
          <p role="alert" className="text-sm font-medium text-danger-ink">
            {fieldError}
          </p>
        )}
      </form>
    </PlannerModal>
  );
}
