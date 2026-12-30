"use client";

import {
  AlertTriangle,
  ArrowDown,
  ArrowLeft,
  ArrowUp,
  Eye,
  Plus,
  Save,
  Tag as TagIcon,
  Trash2,
  X,
} from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useMemo, useRef, useState } from "react";
import { useAdminSession } from "@/components/admin/AdminAccessGate";
import { AdminIngredientLookupPicker } from "@/components/admin/AdminIngredientLookupPicker";
import { AdminRecipeConflictPanel, type AdminRecipeConflictState } from "@/components/admin/AdminRecipeConflictPanel";
import { AdminRecipeMediaSection } from "@/components/admin/AdminRecipeMediaSection";
import { AdminRecipeStepsSection } from "@/components/admin/AdminRecipeStepsSection";
import {
  AdminRecipeStatusBadges,
  getRecipeDifficultyLabel,
  useAccessibleAnnouncer,
} from "@/components/admin/admin-recipe-ui";
import { ConfirmDialog } from "@/components/admin/ConfirmDialog";
import { Badge } from "@/components/ui/badge";
import { Button, buttonVariants } from "@/components/ui/button";
import { Checkbox } from "@/components/ui/checkbox";
import { ErrorState } from "@/components/ui/error-state";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { FormField, getFormFieldDescribedBy } from "@/components/ui/form-field";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { Skeleton } from "@/components/ui/skeleton";
import { Textarea } from "@/components/ui/textarea";
import { useToast } from "@/components/ui/toast";
import {
  ADMIN_RECIPE_LIMITS,
  buildAdminCreateRecipePayload,
  buildAdminRecipeDraftFromDetail,
  buildAdminUpdateRecipePayload,
  createEmptyAdminIngredientDraft,
  moveArrayItem,
  syncAdminRecipeStepsAndImages,
  validateAdminRecipeDraft,
  type AdminRecipeFormDraft,
  type AdminRecipeIngredientDraft,
} from "@/features/admin/admin-recipe-schemas";
import {
  mapAdminRecipeError,
  type MappedAdminRecipeError,
} from "@/features/admin/admin-recipes-api";
import {
  ADMIN_RECIPE_DIFFICULTY_OPTIONS,
  type AdminIngredientResponse,
  type AdminRecipeDetailResponse,
} from "@/features/admin/types";
import { useAdminCategoriesQuery } from "@/features/admin/use-admin-categories-query";
import {
  useAdminRecipeDetailQuery,
  useCreateAdminRecipeMutation,
  useUpdateAdminRecipeMutation,
} from "@/features/admin/use-admin-recipes-query";
import { discardStagedRecipeImage } from "@/features/media/media-api";
import {
  containsHtmlMarkup,
  generateTagSlugPreview,
} from "@/features/recipes/recipe-publish-schemas";
import type { RecipeDifficulty } from "@/features/recipes/types";
import { cn } from "@/lib/cn";
import { registerActivePopStateGuard } from "@/lib/history-navigation-guard";

function computeComparableDraftSnapshot(draft: AdminRecipeFormDraft): string {
  return JSON.stringify({
    recipeCode: draft.recipeCode,
    title: draft.title,
    slug: draft.slug,
    summary: draft.summary,
    description: draft.description,
    categoryId: draft.categoryId,
    difficulty: draft.difficulty,
    prepTimeMinutes: draft.prepTimeMinutes,
    cookTimeMinutes: draft.cookTimeMinutes,
    servings: draft.servings,
    ingredients: draft.ingredients.map((row) => ({
      ingredientId: row.ingredientId,
      ingredientName: row.ingredientName,
      groupName: row.groupName,
      quantity: row.quantity,
      unit: row.unit,
      preparationNote: row.preparationNote,
      optional: row.optional,
    })),
    cookingSteps: draft.cookingSteps.map((step) => ({
      title: step.title,
      instruction: step.instruction,
      durationSeconds: step.durationSeconds,
      tip: step.tip,
    })),
    images: draft.images.map((img) => ({
      existingId: img.existingId,
      stagedAssetId: img.stagedAssetId,
      imageType: img.imageType,
      stepClientKey: img.stepClientKey,
      cloudinaryPublicId: img.cloudinaryPublicId,
      imageUrl: img.imageUrl,
      altText: img.altText,
      primary: img.primary,
    })),
    hasNutrition: draft.hasNutrition,
    nutrition: draft.nutrition,
    tags: draft.tags,
  });
}

function EditorLoadingSkeleton() {
  return (
    <div className="space-y-6" aria-busy="true" aria-label="Đang tải trình biên tập công thức">
      <div className="space-y-2">
        <Skeleton className="h-4 w-48" />
        <Skeleton className="h-9 w-80 max-w-full" />
      </div>
      <Skeleton className="h-80 w-full rounded-[var(--radius-panel)]" />
      <Skeleton className="h-64 w-full rounded-[var(--radius-panel)]" />
      <Skeleton className="h-64 w-full rounded-[var(--radius-panel)]" />
    </div>
  );
}

export interface AdminRecipeEditorViewProps {
  mode: "create" | "edit";
  recipeId?: string;
}

export function AdminRecipeEditorView({
  mode,
  recipeId,
}: AdminRecipeEditorViewProps) {
  const router = useRouter();
  const { user, reportBackendForbidden } = useAdminSession();
  const { pushToast } = useToast();
  const { announcement, announce, hasSharedLiveRegion } =
    useAccessibleAnnouncer();

  const initialEmptyDraft = useMemo(
    () => buildAdminRecipeDraftFromDetail(null),
    [],
  );

  const [draft, setDraft] = useState<AdminRecipeFormDraft>(initialEmptyDraft);
  const [baselineSnapshot, setBaselineSnapshot] = useState<string>(() =>
    computeComparableDraftSnapshot(initialEmptyDraft),
  );
  const [loadedDetail, setLoadedDetail] =
    useState<AdminRecipeDetailResponse | null>(null);
  const [initialHasNutrition, setInitialHasNutrition] = useState(false);

  const [errors, setErrors] = useState<Record<string, string>>({});
  const [submitError, setSubmitError] = useState<MappedAdminRecipeError | null>(
    null,
  );
  const [conflictState, setConflictState] =
    useState<AdminRecipeConflictState | null>(null);

  const [tagDraftInput, setTagDraftInput] = useState("");
  const [tagInputError, setTagInputError] = useState<string | null>(null);

  const [leaveDialogTarget, setLeaveDialogTarget] = useState<
    "back-history" | string | null
  >(null);

  const hydratedSignatureRef = useRef<string | null>(null);
  const stagedAssetIdsRef = useRef<Set<string>>(new Set());
  const allowNavigationBypassRef = useRef(false);
  const validationBannerRef = useRef<HTMLDivElement | null>(null);
  const leaveTriggerRef = useRef<HTMLElement | null>(null);

  const detailQuery = useAdminRecipeDetailQuery({
    userId: user.id,
    recipeId: recipeId ?? null,
    enabled: mode === "edit" && Boolean(recipeId),
    onForbidden: reportBackendForbidden,
  });

  const categoriesQuery = useAdminCategoriesQuery({
    userId: user.id,
    params: {
      page: 0,
      size: 100,
      sort: "sortOrder,asc",
    },
    enabled: true,
    onForbidden: reportBackendForbidden,
  });

  const createMutation = useCreateAdminRecipeMutation({
    userId: user.id,
    onForbidden: reportBackendForbidden,
  });

  const updateMutation = useUpdateAdminRecipeMutation({
    userId: user.id,
    onForbidden: reportBackendForbidden,
  });

  const currentSnapshot = useMemo(
    () => computeComparableDraftSnapshot(draft),
    [draft],
  );
  const isDirty = currentSnapshot !== baselineSnapshot;

  // Hydrate edit form when server detail loads initially without clobbering dirty state.
  useEffect(() => {
    if (mode !== "edit" || !detailQuery.data) {
      return;
    }
    const detail = detailQuery.data;
    const sig = `${detail.id}:${detail.version}`;
    if (hydratedSignatureRef.current === null) {
      hydratedSignatureRef.current = sig;
      const hydrated = buildAdminRecipeDraftFromDetail(detail);
      setLoadedDetail(detail);
      setDraft(hydrated);
      setBaselineSnapshot(computeComparableDraftSnapshot(hydrated));
      setInitialHasNutrition(hydrated.hasNutrition);
    }
  }, [detailQuery.data, mode]);

  // Browser tab unload protection while dirty.
  useEffect(() => {
    if (!isDirty) {
      return;
    }
    function handleBeforeUnload(event: BeforeUnloadEvent) {
      if (allowNavigationBypassRef.current) {
        return;
      }
      event.preventDefault();
      event.returnValue = "";
    }
    window.addEventListener("beforeunload", handleBeforeUnload);
    return () => {
      window.removeEventListener("beforeunload", handleBeforeUnload);
    };
  }, [isDirty]);

  // Browser Back/Forward popstate guard while dirty.
  useEffect(() => {
    if (!isDirty) {
      return;
    }
    return registerActivePopStateGuard(() => {
      if (allowNavigationBypassRef.current) {
        return false;
      }
      setLeaveDialogTarget("back-history");
      return true;
    });
  }, [isDirty]);

  async function discardSessionStagedAssets(): Promise<void> {
    const ids = Array.from(stagedAssetIdsRef.current);
    stagedAssetIdsRef.current.clear();
    if (ids.length === 0) {
      return;
    }
    await Promise.allSettled(ids.map((id) => discardStagedRecipeImage(id)));
  }

  function applyCleanDraftFromServerDetail(fresh: AdminRecipeDetailResponse) {
    const hydrated = buildAdminRecipeDraftFromDetail(fresh);
    hydratedSignatureRef.current = `${fresh.id}:${fresh.version}`;
    setLoadedDetail(fresh);
    setDraft(hydrated);
    setBaselineSnapshot(computeComparableDraftSnapshot(hydrated));
    setInitialHasNutrition(hydrated.hasNutrition);
    setErrors({});
    setSubmitError(null);
    setConflictState(null);
  }

  async function handleConfirmReloadAfterConflict() {
    const res = await detailQuery.refetch({ cancelRefetch: true });
    if (res.data) {
      await discardSessionStagedAssets();
      applyCleanDraftFromServerDetail(res.data);
      announce(
        `Đã tải lại phiên bản v${res.data.version} mới nhất từ máy chủ.`,
      );
      pushToast({
        tone: "info",
        title: "Đã tải lại dữ liệu mới nhất",
        message: `Biểu mẫu đã đồng bộ về phiên bản v${res.data.version}.`,
      });
    } else if (res.error) {
      setSubmitError(mapAdminRecipeError(res.error));
    }
  }

  function handleRequestNavigation(
    targetUrl: string,
    triggerEl?: HTMLElement | null,
  ) {
    if (!isDirty) {
      router.push(targetUrl);
      return;
    }
    leaveTriggerRef.current = triggerEl ?? null;
    setLeaveDialogTarget(targetUrl);
  }

  async function handleConfirmLeave() {
    const target = leaveDialogTarget;
    setLeaveDialogTarget(null);
    await discardSessionStagedAssets();
    allowNavigationBypassRef.current = true;
    if (target === "back-history") {
      window.history.back();
    } else if (target) {
      router.push(target);
    }
  }

  function clearFieldError(path: string) {
    setErrors((prev) => {
      if (!(path in prev)) {
        return prev;
      }
      const next = { ...prev };
      delete next[path];
      return next;
    });
  }

  function updateDraftField<K extends keyof AdminRecipeFormDraft>(
    key: K,
    value: AdminRecipeFormDraft[K],
  ) {
    clearFieldError(String(key));
    setDraft((prev) => ({ ...prev, [key]: value }));
  }

  function updateIngredientRow(
    index: number,
    patch: Partial<AdminRecipeIngredientDraft>,
  ) {
    setDraft((prev) => ({
      ...prev,
      ingredients: prev.ingredients.map((row, idx) =>
        idx === index ? { ...row, ...patch } : row,
      ),
    }));
  }

  function handleSelectCatalogIngredient(
    index: number,
    item: AdminIngredientResponse,
  ) {
    const allowed = Array.from(
      new Set([item.defaultUnit, ...item.allowedUnits].filter(Boolean)),
    );
    clearFieldError(`ingredients.${index}.ingredientName`);
    clearFieldError(`ingredients.${index}.unit`);

    setDraft((prev) => ({
      ...prev,
      ingredients: prev.ingredients.map((row, idx) => {
        if (idx !== index) {
          return row;
        }
        const currentUnitValid =
          row.unit.trim() &&
          allowed.some(
            (u) => u.toLowerCase() === row.unit.trim().toLowerCase(),
          );
        return {
          ...row,
          ingredientId: item.id,
          ingredientCode: item.code,
          ingredientName: item.name,
          defaultUnit: item.defaultUnit,
          allowedUnits: allowed,
          unit: currentUnitValid ? row.unit : item.defaultUnit,
        };
      }),
    }));
    announce(`Đã liên kết nguyên liệu "${item.name}" ở dòng ${index + 1}.`);
  }

  function handleMoveIngredient(index: number, direction: "up" | "down") {
    const moved = draft.ingredients[index];
    if (!moved) {
      return;
    }
    const targetIndex = direction === "up" ? index - 1 : index + 1;
    if (targetIndex < 0 || targetIndex >= draft.ingredients.length) {
      return;
    }
    const nextIngredients = moveArrayItem(draft.ingredients, index, direction);
    setDraft((prev) => ({ ...prev, ingredients: nextIngredients }));
    onClearIngredientErrors();
    announce(
      `Đã di chuyển nguyên liệu dòng ${index + 1} sang vị trí ${targetIndex + 1}.`,
    );

    requestAnimationFrame(() => {
      const targetDir =
        direction === "up" && targetIndex === 0 && nextIngredients.length > 1
          ? "down"
          : direction === "down" &&
              targetIndex === nextIngredients.length - 1 &&
              nextIngredients.length > 1
            ? "up"
            : direction;
      document.getElementById(`ing-move-${moved.clientKey}-${targetDir}`)?.focus();
    });
  }

  function onClearIngredientErrors() {
    setErrors((prev) => {
      const next: Record<string, string> = {};
      for (const [k, v] of Object.entries(prev)) {
        if (!k.startsWith("ingredients.")) {
          next[k] = v;
        }
      }
      return next;
    });
  }

  function handleAddTag() {
    setTagInputError(null);
    const trimmed = tagDraftInput.trim();
    if (!trimmed) {
      return;
    }
    if (trimmed.length > ADMIN_RECIPE_LIMITS.tagNameMax) {
      setTagInputError("Mỗi thẻ tối đa 60 ký tự.");
      return;
    }
    if (containsHtmlMarkup(trimmed)) {
      setTagInputError("Thẻ không được chứa thẻ HTML.");
      return;
    }
    if (draft.tags.length >= ADMIN_RECIPE_LIMITS.tagsMax) {
      setTagInputError("Mỗi công thức tối đa 20 thẻ.");
      return;
    }
    const candidateSlug = generateTagSlugPreview(trimmed);
    const duplicate = draft.tags.some((existing) => {
      const existingSlug = generateTagSlugPreview(existing);
      return (
        existing.toLowerCase() === trimmed.toLowerCase() ||
        (candidateSlug && existingSlug === candidateSlug)
      );
    });
    if (duplicate) {
      setTagInputError(`Thẻ "${trimmed}" bị trùng hoặc trùng slug với thẻ đã có.`);
      return;
    }
    setDraft((prev) => ({ ...prev, tags: [...prev.tags, trimmed] }));
    setTagDraftInput("");
    clearFieldError("tags");
    announce(`Đã thêm thẻ ${trimmed}.`);
  }

  async function handleSubmit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (conflictState) {
      return;
    }

    setSubmitError(null);
    const validation = validateAdminRecipeDraft(draft, mode);
    if (Object.keys(validation).length > 0) {
      setErrors(validation);
      const errCount = Object.keys(validation).length;
      announce(
        `Biểu mẫu còn ${errCount} lỗi kiểm tra cần chỉnh sửa trước khi lưu.`,
      );
      requestAnimationFrame(() => {
        validationBannerRef.current?.scrollIntoView?.({
          behavior: "smooth",
          block: "center",
        });
        validationBannerRef.current?.focus();
      });
      return;
    }

    setErrors({});

    try {
      if (mode === "create") {
        const payload = buildAdminCreateRecipePayload(draft);
        const created = await createMutation.mutateAsync(payload);
        stagedAssetIdsRef.current.clear();
        allowNavigationBypassRef.current = true;
        const msg = `Đã tạo công thức nháp "${created.title}" (${created.recipeCode}).`;
        pushToast({
          tone: "success",
          title: "Tạo công thức thành công",
          message: msg,
        });
        announce(msg);
        router.push(`/admin/recipes/${created.id}`);
      } else if (recipeId) {
        const payload = buildAdminUpdateRecipePayload(draft);
        const updated = await updateMutation.mutateAsync({
          id: recipeId,
          payload,
        });
        stagedAssetIdsRef.current.clear();
        applyCleanDraftFromServerDetail(updated);
        const msg = `Đã lưu thay đổi công thức "${updated.title}" (v${updated.version}).`;
        pushToast({
          tone: "success",
          title: "Cập nhật thành công",
          message: msg,
        });
        announce(msg);
      }
    } catch (error) {
      const mapped = mapAdminRecipeError(error);
      if (mapped.kind === "FORBIDDEN") {
        return;
      }

      if (mapped.kind === "VERSION_CONFLICT" && mode === "edit") {
        const unsavedPayload = buildAdminUpdateRecipePayload(draft);
        setConflictState({
          serverMessage: mapped.message,
          attemptedVersion: draft.version,
          unsavedPayloadPreview: unsavedPayload,
          unsavedPayloadJson: JSON.stringify(unsavedPayload, null, 2),
        });
        announce(
          "Xung đột phiên bản 409 RECIPE_VERSION_CONFLICT. Toàn bộ nội dung đang sửa vẫn được giữ nguyên.",
        );
        return;
      }

      setSubmitError(mapped);
      if (Object.keys(mapped.fieldErrors).length > 0) {
        setErrors(mapped.fieldErrors);
      }
      announce(`Lưu công thức thất bại: ${mapped.message}`);
      requestAnimationFrame(() => {
        validationBannerRef.current?.scrollIntoView?.({
          behavior: "smooth",
          block: "center",
        });
        validationBannerRef.current?.focus();
      });
    }
  }

  const rawCategories = categoriesQuery.data?.items ?? [];
  const originalCategory = loadedDetail?.category ?? null;
  const hasOriginalCategoryInList = Boolean(
    originalCategory &&
      rawCategories.some((cat) => cat.id === originalCategory.id),
  );

  const isSaving = createMutation.isPending || updateMutation.isPending;
  const errorEntries = Object.entries(errors);
  const backTargetUrl =
    mode === "edit" && recipeId ? `/admin/recipes/${recipeId}` : "/admin/recipes";

  const isEditPending = mode === "edit" && detailQuery.isPending;
  const editErrorMapped =
    mode === "edit" && detailQuery.isError
      ? mapAdminRecipeError(detailQuery.error)
      : null;

  return (
    <div className="space-y-6">
      {!hasSharedLiveRegion && (
        <div
          id="announce"
          role="status"
          aria-live="polite"
          aria-atomic="true"
          className="sr-only"
        >
          {announcement}
        </div>
      )}

      {isEditPending ? (
        <EditorLoadingSkeleton />
      ) : editErrorMapped ? (
        <ErrorState
          title={
            editErrorMapped.kind === "NOT_FOUND"
              ? "Không tìm thấy công thức để chỉnh sửa"
              : editErrorMapped.title
          }
          message={editErrorMapped.message}
          onRetry={
            editErrorMapped.kind === "NOT_FOUND"
              ? undefined
              : () => {
                  void detailQuery.refetch();
                }
          }
          action={
            <Link
              href="/admin/recipes"
              className={cn(
                buttonVariants({ variant: "primary", size: "md" }),
                "min-h-11",
              )}
            >
              <ArrowLeft className="h-4 w-4" aria-hidden="true" />
              <span>Quay lại Danh sách công thức</span>
            </Link>
          }
        />
      ) : (
        <>

      {/* Editor Header */}
      <div className="flex flex-col gap-4 border-b border-border/80 pb-5 sm:flex-row sm:items-start sm:justify-between">
        <div className="min-w-0 space-y-2">
          <button
            type="button"
            className="inline-flex min-h-11 items-center gap-1.5 rounded-[var(--radius-control)] px-2 text-sm font-medium text-text-muted transition-colors hover:bg-surface-tint hover:text-text-primary focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta"
            onClick={(event) =>
              handleRequestNavigation(backTargetUrl, event.currentTarget)
            }
          >
            <ArrowLeft className="h-4 w-4" aria-hidden="true" />
            <span>
              {mode === "edit"
                ? "Quay lại Chi tiết công thức"
                : "Quay lại Danh sách công thức"}
            </span>
          </button>

          <div className="flex flex-wrap items-center gap-2.5">
            {mode === "edit" && loadedDetail && (
              <>
                <span className="rounded-[var(--radius-pill)] border border-border bg-surface-tint px-2.5 py-1 font-mono text-xs font-semibold text-text-primary">
                  {loadedDetail.recipeCode}
                </span>
                <AdminRecipeStatusBadges status={draft.status} />
                <Badge variant="outline">version v{draft.version}</Badge>
              </>
            )}
            <Badge variant={isDirty ? "butter" : "neutral"}>
              {isDirty ? "Có thay đổi chưa lưu" : "Đã đồng bộ"}
            </Badge>
          </div>

          <h1 className="typo-h2 text-text-primary">
            {mode === "create"
              ? "Tạo công thức mới (Bản nháp)"
              : `Chỉnh sửa: ${loadedDetail?.title || draft.title || "Công thức"}`}
          </h1>

          <p className="max-w-3xl text-sm leading-relaxed text-text-muted">
            {mode === "create"
              ? "Công thức mới sẽ được lưu ở trạng thái DRAFT (Bản nháp). Việc xuất bản/duyệt công thức thuộc phân hệ Kiểm duyệt."
              : "Chỉnh sửa đầy đủ thông tin, nguyên liệu, bước nấu, hình ảnh và dinh dưỡng. PUT không thay đổi trạng thái duyệt hiện có."}
          </p>
        </div>

        {mode === "edit" && recipeId && (
          <div className="shrink-0">
            <Button
              type="button"
              variant="outline"
              size="md"
              className="min-h-11"
              leftIcon={<Eye className="h-4 w-4" />}
              onClick={(event) =>
                handleRequestNavigation(
                  `/admin/recipes/${recipeId}`,
                  event.currentTarget,
                )
              }
            >
              Xem trang chi tiết
            </Button>
          </div>
        )}
      </div>

      {/* PUBLISHED Warning Banner */}
      {mode === "edit" && draft.status === "PUBLISHED" && (
        <FeedbackBanner
          tone="warning"
          title="Cảnh báo: Công thức đang ở trạng thái ĐÃ XUẤT BẢN (PUBLISHED)"
          message="Mọi thay đổi bạn lưu trên công thức này sẽ có hiệu lực công khai ngay lập tức trên website và giữ nguyên trạng thái PUBLISHED."
        />
      )}

      {/* 409 RECIPE_VERSION_CONFLICT Panel */}
      {conflictState && (
        <AdminRecipeConflictPanel
          conflict={conflictState}
          isReloading={detailQuery.isFetching}
          onConfirmReloadLatest={handleConfirmReloadAfterConflict}
          onAnnounce={announce}
        />
      )}

      {/* Server or Client Validation Error Summary */}
      {(submitError || errorEntries.length > 0) && (
        <div
          ref={validationBannerRef}
          tabIndex={-1}
          role="alert"
          className="space-y-2 rounded-[var(--radius-panel)] border border-danger/35 bg-danger-tint/75 p-4 text-sm text-danger-ink focus-visible:outline-2 focus-visible:outline-danger"
        >
          <p className="font-semibold">
            {submitError
              ? `${submitError.title}: ${submitError.message}`
              : `Vui lòng kiểm tra lại ${errorEntries.length} mục nhập liệu chưa hợp lệ:`}
          </p>
          {errorEntries.length > 0 && (
            <ul className="list-disc space-y-1 pl-5 text-xs leading-relaxed">
              {errorEntries.slice(0, 8).map(([fieldKey, message]) => (
                <li key={fieldKey}>{message}</li>
              ))}
              {errorEntries.length > 8 && (
                <li>
                  ...và {errorEntries.length - 8} lỗi chi tiết khác được đánh
                  dấu đỏ ngay dưới trường tương ứng.
                </li>
              )}
            </ul>
          )}
        </div>
      )}

      <form
        onSubmit={(event) => {
          void handleSubmit(event);
        }}
        noValidate
        className="space-y-6 pb-8 sm:pb-24 sm:scroll-mb-28"
      >
        {/* 1. Basic Metadata */}
        <section
          aria-labelledby="recipe-basic-heading"
          className="space-y-5 rounded-[var(--radius-panel)] border border-border bg-surface p-5 shadow-soft sm:p-6"
        >
          <div>
            <h2
              id="recipe-basic-heading"
              className="font-serif text-xl font-semibold text-text-primary"
            >
              Thông tin cơ bản
            </h2>
            <p className="mt-1 text-xs text-text-muted">
              Các thông số định danh, danh mục, thời gian thực hiện và phần mô
              tả tổng quan công thức.
            </p>
          </div>

          <div className="grid gap-4 sm:grid-cols-2">
            <FormField
              label="Tên công thức"
              htmlFor="recipe-title"
              required
              error={errors.title}
              className="sm:col-span-2"
            >
              <Input
                id="recipe-title"
                value={draft.title}
                invalid={Boolean(errors.title)}
                aria-describedby={getFormFieldDescribedBy("recipe-title", {
                  hasError: Boolean(errors.title),
                })}
                maxLength={ADMIN_RECIPE_LIMITS.titleMax}
                placeholder="Vd: Phở bò Hà Nội truyền thống"
                onChange={(event) => updateDraftField("title", event.target.value)}
              />
            </FormField>

            <FormField
              label="Mã công thức (recipeCode)"
              htmlFor="recipe-code"
              hint={
                mode === "edit"
                  ? "Mã công thức bất biến sau khi khởi tạo."
                  : "Tùy chọn: để trống để hệ thống tự sinh mã duy nhất."
              }
              error={errors.recipeCode}
            >
              <Input
                id="recipe-code"
                value={draft.recipeCode}
                readOnly={mode === "edit"}
                disabled={mode === "edit"}
                invalid={Boolean(errors.recipeCode)}
                aria-describedby={getFormFieldDescribedBy("recipe-code", {
                  hasError: Boolean(errors.recipeCode),
                  hasHint: true,
                })}
                maxLength={ADMIN_RECIPE_LIMITS.recipeCodeMax}
                placeholder="Vd: RCP_PHO_BO_01"
                onChange={(event) =>
                  updateDraftField("recipeCode", event.target.value)
                }
              />
            </FormField>

            <FormField
              label="Đường dẫn tĩnh (Slug)"
              htmlFor="recipe-slug"
              hint="Định dạng chữ thường kebab-case; để trống để máy chủ tự tạo."
              error={errors.slug}
            >
              <Input
                id="recipe-slug"
                value={draft.slug}
                invalid={Boolean(errors.slug)}
                aria-describedby={getFormFieldDescribedBy("recipe-slug", {
                  hasError: Boolean(errors.slug),
                  hasHint: true,
                })}
                maxLength={ADMIN_RECIPE_LIMITS.slugMax}
                placeholder="vd: pho-bo-ha-noi"
                onChange={(event) => updateDraftField("slug", event.target.value)}
              />
            </FormField>

            <FormField
              label="Danh mục"
              htmlFor="recipe-category"
              required
              error={errors.categoryId}
            >
              <Select
                id="recipe-category"
                value={draft.categoryId}
                invalid={Boolean(errors.categoryId)}
                aria-describedby={getFormFieldDescribedBy("recipe-category", {
                  hasError: Boolean(errors.categoryId),
                })}
                onChange={(event) =>
                  updateDraftField("categoryId", event.target.value)
                }
              >
                <option value="">— Chọn danh mục món ăn —</option>
                {!hasOriginalCategoryInList && originalCategory && (
                  <option value={originalCategory.id}>
                    {originalCategory.name} (Danh mục hiện tại của công thức)
                  </option>
                )}
                {rawCategories.map((cat) => {
                  const isOriginalInactive =
                    !cat.active &&
                    Boolean(originalCategory && originalCategory.id === cat.id);
                  return (
                    <option
                      key={cat.id}
                      value={cat.id}
                      disabled={!cat.active && !isOriginalInactive}
                    >
                      {cat.active
                        ? `${cat.name} (${cat.code})`
                        : `${cat.name} (${cat.code}) — Ngừng hoạt động`}
                    </option>
                  );
                })}
              </Select>
            </FormField>

            <FormField
              label="Độ khó"
              htmlFor="recipe-difficulty"
              required
              error={errors.difficulty}
            >
              <Select
                id="recipe-difficulty"
                value={draft.difficulty}
                invalid={Boolean(errors.difficulty)}
                onChange={(event) =>
                  updateDraftField(
                    "difficulty",
                    event.target.value as RecipeDifficulty,
                  )
                }
                options={ADMIN_RECIPE_DIFFICULTY_OPTIONS.map((item) => ({
                  value: item,
                  label: getRecipeDifficultyLabel(item),
                }))}
              />
            </FormField>

            <div className="grid grid-cols-1 gap-4 sm:col-span-2 sm:grid-cols-3">
              <FormField
                label="Sơ chế (phút)"
                htmlFor="recipe-prep-time"
                required
                error={errors.prepTimeMinutes}
              >
                <Input
                  id="recipe-prep-time"
                  type="number"
                  min={0}
                  step={1}
                  inputMode="numeric"
                  value={draft.prepTimeMinutes}
                  invalid={Boolean(errors.prepTimeMinutes)}
                  aria-describedby={getFormFieldDescribedBy(
                    "recipe-prep-time",
                    { hasError: Boolean(errors.prepTimeMinutes) },
                  )}
                  onChange={(event) =>
                    updateDraftField("prepTimeMinutes", event.target.value)
                  }
                />
              </FormField>

              <FormField
                label="Nấu (phút)"
                htmlFor="recipe-cook-time"
                required
                error={errors.cookTimeMinutes}
              >
                <Input
                  id="recipe-cook-time"
                  type="number"
                  min={0}
                  step={1}
                  inputMode="numeric"
                  value={draft.cookTimeMinutes}
                  invalid={Boolean(errors.cookTimeMinutes)}
                  aria-describedby={getFormFieldDescribedBy(
                    "recipe-cook-time",
                    { hasError: Boolean(errors.cookTimeMinutes) },
                  )}
                  onChange={(event) =>
                    updateDraftField("cookTimeMinutes", event.target.value)
                  }
                />
              </FormField>

              <FormField
                label="Khẩu phần (người)"
                htmlFor="recipe-servings"
                required
                error={errors.servings}
              >
                <Input
                  id="recipe-servings"
                  type="number"
                  min={1}
                  step={1}
                  inputMode="numeric"
                  value={draft.servings}
                  invalid={Boolean(errors.servings)}
                  aria-describedby={getFormFieldDescribedBy("recipe-servings", {
                    hasError: Boolean(errors.servings),
                  })}
                  onChange={(event) =>
                    updateDraftField("servings", event.target.value)
                  }
                />
              </FormField>
            </div>

            <FormField
              label="Tóm tắt ngắn"
              htmlFor="recipe-summary"
              error={errors.summary}
              className="sm:col-span-2"
            >
              <Textarea
                id="recipe-summary"
                rows={2}
                value={draft.summary}
                invalid={Boolean(errors.summary)}
                aria-describedby={getFormFieldDescribedBy("recipe-summary", {
                  hasError: Boolean(errors.summary),
                })}
                maxLength={ADMIN_RECIPE_LIMITS.summaryMax}
                placeholder="Giới thiệu ngắn gọn hương vị đặc trưng của món ăn..."
                onChange={(event) =>
                  updateDraftField("summary", event.target.value)
                }
              />
            </FormField>

            <FormField
              label="Mô tả & Câu chuyện món ăn"
              htmlFor="recipe-description"
              error={errors.description}
              className="sm:col-span-2"
            >
              <Textarea
                id="recipe-description"
                rows={4}
                value={draft.description}
                invalid={Boolean(errors.description)}
                aria-describedby={getFormFieldDescribedBy(
                  "recipe-description",
                  { hasError: Boolean(errors.description) },
                )}
                maxLength={ADMIN_RECIPE_LIMITS.descriptionMax}
                placeholder="Chia sẻ nguồn gốc, lưu ý bảo quản hoặc mẹo chọn nguyên liệu..."
                onChange={(event) =>
                  updateDraftField("description", event.target.value)
                }
              />
            </FormField>
          </div>
        </section>

        {/* 2. Ingredients */}
        <section
          aria-labelledby="recipe-ingredients-heading"
          className="space-y-4 rounded-[var(--radius-panel)] border border-border bg-surface p-5 shadow-soft sm:p-6"
        >
          <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
            <div>
              <h2
                id="recipe-ingredients-heading"
                className="font-serif text-xl font-semibold text-text-primary"
              >
                Nguyên liệu ({draft.ingredients.length}/
                {ADMIN_RECIPE_LIMITS.ingredientsMax})
              </h2>
              <p className="mt-1 text-xs leading-relaxed text-text-muted">
                Ưu tiên chọn nguyên liệu từ danh mục chuẩn để hệ thống chuẩn hóa
                đơn vị và tìm kiếm thông minh, hoặc nhập tự do khi cần.
              </p>
            </div>

            <Button
              type="button"
              variant="secondary"
              size="md"
              className="min-h-11 shrink-0"
              disabled={
                draft.ingredients.length >= ADMIN_RECIPE_LIMITS.ingredientsMax
              }
              leftIcon={<Plus className="h-4 w-4" />}
              onClick={() => {
                setDraft((prev) => ({
                  ...prev,
                  ingredients: [
                    ...prev.ingredients,
                    createEmptyAdminIngredientDraft(),
                  ],
                }));
                announce(`Đã thêm dòng nguyên liệu thứ ${draft.ingredients.length + 1}.`);
              }}
            >
              Thêm nguyên liệu
            </Button>
          </div>

          {errors.ingredients && (
            <FeedbackBanner
              tone="error"
              title="Lỗi danh sách nguyên liệu"
              message={errors.ingredients}
            />
          )}

          {draft.ingredients.length === 0 ? (
            <div className="rounded-[var(--radius-control)] border border-dashed border-border bg-surface-tint px-4 py-6 text-center text-sm text-text-muted">
              Chưa có dòng nguyên liệu nào. Công thức ở trạng thái Chờ duyệt
              hoặc Đã xuất bản yêu cầu tối thiểu 1 nguyên liệu.
            </div>
          ) : (
            <div className="space-y-4">
              {draft.ingredients.map((row, index) => {
                const nameErr = errors[`ingredients.${index}.ingredientName`];
                const groupErr = errors[`ingredients.${index}.groupName`];
                const qtyErr = errors[`ingredients.${index}.quantity`];
                const unitErr = errors[`ingredients.${index}.unit`];
                const prepErr = errors[`ingredients.${index}.preparationNote`];

                const unitOptions = Array.from(
                  new Set(
                    [row.defaultUnit, ...row.allowedUnits, row.unit]
                      .filter((u): u is string => Boolean(u && u.trim()))
                      .map((u) => u.trim()),
                  ),
                );

                return (
                  <div
                    key={row.clientKey}
                    className="rounded-[var(--radius-control)] border border-border bg-surface-tint/55 p-4"
                  >
                    <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
                      <span className="inline-flex h-8 items-center rounded-full bg-butter-tint px-3 text-xs font-bold tabular-nums text-on-butter">
                        Nguyên liệu #{index + 1}
                      </span>

                      <div className="flex flex-wrap items-center gap-1.5">
                        <Button
                          id={`ing-move-${row.clientKey}-up`}
                          type="button"
                          variant="outline"
                          size="sm"
                          className="h-11 w-11 p-0"
                          aria-label={`Di chuyển nguyên liệu #${index + 1} lên`}
                          disabled={index === 0}
                          onClick={() => handleMoveIngredient(index, "up")}
                        >
                          <ArrowUp className="h-4 w-4" aria-hidden="true" />
                        </Button>
                        <Button
                          id={`ing-move-${row.clientKey}-down`}
                          type="button"
                          variant="outline"
                          size="sm"
                          className="h-11 w-11 p-0"
                          aria-label={`Di chuyển nguyên liệu #${index + 1} xuống`}
                          disabled={index === draft.ingredients.length - 1}
                          onClick={() => handleMoveIngredient(index, "down")}
                        >
                          <ArrowDown className="h-4 w-4" aria-hidden="true" />
                        </Button>
                        <Button
                          type="button"
                          variant="danger"
                          size="sm"
                          className="h-11 w-11 p-0"
                          aria-label={`Xóa nguyên liệu #${index + 1}`}
                          onClick={() => {
                            setDraft((prev) => ({
                              ...prev,
                              ingredients: prev.ingredients.filter(
                                (_, idx) => idx !== index,
                              ),
                            }));
                            onClearIngredientErrors();
                            announce(`Đã xóa nguyên liệu #${index + 1}.`);
                          }}
                        >
                          <Trash2 className="h-4 w-4" aria-hidden="true" />
                        </Button>
                      </div>
                    </div>

                    <div className="grid gap-3 md:grid-cols-12">
                      <div className="space-y-1.5 md:col-span-6">
                        <label
                          htmlFor={
                            row.ingredientId
                              ? undefined
                              : `ing-${row.clientKey}-name-input`
                          }
                          className="text-sm font-semibold text-text-primary"
                        >
                          Tên hoặc nguyên liệu chuẩn
                          <span className="ml-1 text-danger" aria-hidden="true">
                            *
                          </span>
                        </label>
                        <AdminIngredientLookupPicker
                          inputId={`ing-${row.clientKey}-name-input`}
                          ingredientId={row.ingredientId}
                          ingredientName={row.ingredientName}
                          invalid={Boolean(nameErr)}
                          errorId={
                            nameErr
                              ? `ing-${row.clientKey}-name-error`
                              : undefined
                          }
                          onSelectCatalogIngredient={(item) =>
                            handleSelectCatalogIngredient(index, item)
                          }
                          onUnlinkCatalogIngredient={() =>
                            updateIngredientRow(index, {
                              ingredientId: null,
                              ingredientCode: null,
                              allowedUnits: [],
                              defaultUnit: null,
                            })
                          }
                          onManualNameChange={(name) => {
                            clearFieldError(
                              `ingredients.${index}.ingredientName`,
                            );
                            updateIngredientRow(index, {
                              ingredientName: name,
                            });
                          }}
                        />
                        {nameErr && (
                          <p
                            id={`ing-${row.clientKey}-name-error`}
                            role="alert"
                            className="text-xs font-medium text-danger"
                          >
                            {nameErr}
                          </p>
                        )}
                      </div>

                      <div className="md:col-span-3">
                        <FormField
                          label="Nhóm nguyên liệu"
                          htmlFor={`ing-${row.clientKey}-group`}
                          error={groupErr}
                        >
                          <Input
                            id={`ing-${row.clientKey}-group`}
                            value={row.groupName}
                            invalid={Boolean(groupErr)}
                            aria-describedby={getFormFieldDescribedBy(
                              `ing-${row.clientKey}-group`,
                              { hasError: Boolean(groupErr) },
                            )}
                            maxLength={ADMIN_RECIPE_LIMITS.groupNameMax}
                            placeholder="Vd: Nước dùng..."
                            onChange={(event) => {
                              clearFieldError(`ingredients.${index}.groupName`);
                              updateIngredientRow(index, {
                                groupName: event.target.value,
                              });
                            }}
                          />
                        </FormField>
                      </div>

                      <div className="md:col-span-1">
                        <FormField
                          label="Số lượng"
                          htmlFor={`ing-${row.clientKey}-qty`}
                          error={qtyErr}
                        >
                          <Input
                            id={`ing-${row.clientKey}-qty`}
                            value={row.quantity}
                            invalid={Boolean(qtyErr)}
                            aria-describedby={getFormFieldDescribedBy(
                              `ing-${row.clientKey}-qty`,
                              { hasError: Boolean(qtyErr) },
                            )}
                            placeholder="500"
                            inputMode="decimal"
                            onChange={(event) => {
                              clearFieldError(`ingredients.${index}.quantity`);
                              updateIngredientRow(index, {
                                quantity: event.target.value,
                              });
                            }}
                          />
                        </FormField>
                      </div>

                      <div className="md:col-span-2">
                        <FormField
                          label="Đơn vị"
                          htmlFor={`ing-${row.clientKey}-unit`}
                          error={unitErr}
                        >
                          {row.ingredientId && unitOptions.length > 0 ? (
                            <Select
                              id={`ing-${row.clientKey}-unit`}
                              value={row.unit}
                              invalid={Boolean(unitErr)}
                              aria-describedby={getFormFieldDescribedBy(
                                `ing-${row.clientKey}-unit`,
                                { hasError: Boolean(unitErr) },
                              )}
                              onChange={(event) => {
                                clearFieldError(`ingredients.${index}.unit`);
                                updateIngredientRow(index, {
                                  unit: event.target.value,
                                });
                              }}
                            >
                              <option value="">— Không —</option>
                              {unitOptions.map((u) => (
                                <option key={u} value={u}>
                                  {u}
                                </option>
                              ))}
                            </Select>
                          ) : (
                            <Input
                              id={`ing-${row.clientKey}-unit`}
                              value={row.unit}
                              invalid={Boolean(unitErr)}
                              aria-describedby={getFormFieldDescribedBy(
                                `ing-${row.clientKey}-unit`,
                                { hasError: Boolean(unitErr) },
                              )}
                              maxLength={ADMIN_RECIPE_LIMITS.unitMax}
                              placeholder="g, ml, thìa..."
                              onChange={(event) => {
                                clearFieldError(`ingredients.${index}.unit`);
                                updateIngredientRow(index, {
                                  unit: event.target.value,
                                });
                              }}
                            />
                          )}
                        </FormField>
                      </div>
                    </div>

                    <div className="mt-3 flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between">
                      <FormField
                        label="Ghi chú sơ chế"
                        htmlFor={`ing-${row.clientKey}-prep`}
                        error={prepErr}
                        className="flex-1"
                      >
                        <Input
                          id={`ing-${row.clientKey}-prep`}
                          value={row.preparationNote}
                          invalid={Boolean(prepErr)}
                          aria-describedby={getFormFieldDescribedBy(
                            `ing-${row.clientKey}-prep`,
                            { hasError: Boolean(prepErr) },
                          )}
                          maxLength={ADMIN_RECIPE_LIMITS.prepNoteMax}
                          placeholder="Vd: Thái lát mỏng, băm nhuyễn..."
                          onChange={(event) => {
                            clearFieldError(
                              `ingredients.${index}.preparationNote`,
                            );
                            updateIngredientRow(index, {
                              preparationNote: event.target.value,
                            });
                          }}
                        />
                      </FormField>

                      <div className="pb-1.5">
                        <Checkbox
                          checked={row.optional}
                          label="Tùy chọn (không bắt buộc)"
                          onChange={(event) =>
                            updateIngredientRow(index, {
                              optional: event.target.checked,
                            })
                          }
                        />
                      </div>
                    </div>
                  </div>
                );
              })}
            </div>
          )}
        </section>

        {/* 3. Cooking Steps (with STEP image integrity invariant) */}
        <AdminRecipeStepsSection
          cookingSteps={draft.cookingSteps}
          images={draft.images}
          errors={errors}
          onUpdateStepsAndImages={(nextSteps, explicitImages) => {
            setDraft((prev) => ({
              ...prev,
              cookingSteps: nextSteps,
              images: syncAdminRecipeStepsAndImages(
                nextSteps,
                explicitImages ?? prev.images,
              ),
            }));
          }}
          onAnnounce={announce}
        />

        {/* 4. Recipe Media (Cloudinary staged upload + primary + STEP linkage) */}
        <AdminRecipeMediaSection
          images={draft.images}
          cookingSteps={draft.cookingSteps}
          errors={errors}
          onChangeImages={(nextImages) => {
            setDraft((prev) => ({
              ...prev,
              images: syncAdminRecipeStepsAndImages(
                prev.cookingSteps,
                nextImages,
              ),
            }));
          }}
          onTrackStagedAssetId={(assetId) =>
            stagedAssetIdsRef.current.add(assetId)
          }
          onUntrackStagedAssetId={(assetId) =>
            stagedAssetIdsRef.current.delete(assetId)
          }
          onForbidden={reportBackendForbidden}
          onAnnounce={announce}
        />

        {/* 5. Nutrition */}
        <section
          aria-labelledby="recipe-nutrition-heading"
          className="space-y-4 rounded-[var(--radius-panel)] border border-border bg-surface p-5 shadow-soft sm:p-6"
        >
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div>
              <h2
                id="recipe-nutrition-heading"
                className="font-serif text-xl font-semibold text-text-primary"
              >
                Thông tin dinh dưỡng
              </h2>
              <p className="mt-1 text-xs text-text-muted">
                Các chỉ số tính theo mỗi khẩu phần hoặc đơn vị phục vụ tùy
                chọn.
              </p>
            </div>

            <Checkbox
              checked={draft.hasNutrition}
              label="Kèm thông tin dinh dưỡng"
              onChange={(event) => {
                setDraft((prev) => ({
                  ...prev,
                  hasNutrition: event.target.checked,
                }));
              }}
            />
          </div>

          {!draft.hasNutrition && mode === "edit" && initialHasNutrition && (
            <FeedbackBanner
              tone="warning"
              title="Sẽ xóa thông tin dinh dưỡng hiện có khi lưu"
              message="Công thức này trước đó có bảng dinh dưỡng. Khi bỏ chọn và lưu, hệ thống sẽ gửi nutrition = null để xóa bảng dinh dưỡng cũ."
            />
          )}

          {draft.hasNutrition && (
            <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
              {(
                [
                  ["calories", "Calories (kcal)", "numeric"],
                  ["proteinG", "Chất đạm (g)", "decimal"],
                  ["carbsG", "Tinh bột (g)", "decimal"],
                  ["fatG", "Chất béo (g)", "decimal"],
                  ["fiberG", "Chất xơ (g)", "decimal"],
                  ["sugarG", "Đường (g)", "decimal"],
                  ["sodiumMg", "Natri (mg)", "decimal"],
                  ["servingUnit", "Đơn vị khẩu phần", "text"],
                ] as const
              ).map(([fieldKey, label, inputMode]) => {
                const err = errors[`nutrition.${fieldKey}`];
                const htmlId = `nutrition-${fieldKey}`;
                return (
                  <FormField
                    key={fieldKey}
                    label={label}
                    htmlFor={htmlId}
                    error={err}
                  >
                    <Input
                      id={htmlId}
                      value={draft.nutrition[fieldKey]}
                      inputMode={inputMode}
                      invalid={Boolean(err)}
                      aria-describedby={getFormFieldDescribedBy(htmlId, {
                        hasError: Boolean(err),
                      })}
                      maxLength={
                        fieldKey === "servingUnit"
                          ? ADMIN_RECIPE_LIMITS.servingUnitMax
                          : 20
                      }
                      placeholder={
                        fieldKey === "servingUnit" ? "Vd: 1 tô 450g" : "0"
                      }
                      onChange={(event) => {
                        clearFieldError(`nutrition.${fieldKey}`);
                        const val = event.target.value;
                        setDraft((prev) => ({
                          ...prev,
                          nutrition: {
                            ...prev.nutrition,
                            [fieldKey]: val,
                          },
                        }));
                      }}
                    />
                  </FormField>
                );
              })}
            </div>
          )}
        </section>

        {/* 6. Tags */}
        <section
          aria-labelledby="recipe-tags-heading"
          className="space-y-4 rounded-[var(--radius-panel)] border border-border bg-surface p-5 shadow-soft sm:p-6"
        >
          <div>
            <h2
              id="recipe-tags-heading"
              className="flex items-center gap-2 font-serif text-xl font-semibold text-text-primary"
            >
              <TagIcon className="h-5 w-5 text-sage-ink" aria-hidden="true" />
              <span>
                Thẻ phân loại ({draft.tags.length}/{ADMIN_RECIPE_LIMITS.tagsMax})
              </span>
            </h2>
            <p className="mt-1 text-xs text-text-muted">
              Nhập tên thẻ và nhấn &quot;Thêm thẻ&quot; (hoặc phím Enter).
              Hệ thống tự chuẩn hóa slug khi lưu để tránh trùng lặp.
            </p>
          </div>

          <div className="flex flex-col gap-2 sm:flex-row sm:items-start">
            <div className="min-w-0 flex-1 space-y-1">
              <label htmlFor="recipe-tag-input" className="sr-only">
                Nhập tên thẻ mới
              </label>
              <Input
                id="recipe-tag-input"
                value={tagDraftInput}
                invalid={Boolean(tagInputError || errors.tags)}
                maxLength={ADMIN_RECIPE_LIMITS.tagNameMax}
                placeholder="Vd: Món sáng, Ít dầu mỡ, Gia truyền..."
                onChange={(event) => {
                  setTagDraftInput(event.target.value);
                  setTagInputError(null);
                }}
                onKeyDown={(event) => {
                  if (event.key === "Enter") {
                    event.preventDefault();
                    handleAddTag();
                  }
                }}
              />
              {(tagInputError || errors.tags) && (
                <p role="alert" className="text-xs font-medium text-danger">
                  {tagInputError || errors.tags}
                </p>
              )}
            </div>
            <Button
              type="button"
              variant="secondary"
              size="md"
              className="min-h-11 shrink-0"
              disabled={draft.tags.length >= ADMIN_RECIPE_LIMITS.tagsMax}
              onClick={handleAddTag}
            >
              Thêm thẻ
            </Button>
          </div>

          {draft.tags.length > 0 && (
            <ul className="flex flex-wrap gap-2" aria-label="Danh sách thẻ đã chọn">
              {draft.tags.map((tag, idx) => (
                <li key={`${tag}-${idx}`}>
                  <span className="inline-flex min-h-11 items-center gap-1.5 rounded-full border border-border bg-surface-tint pl-3.5 pr-1 text-sm font-medium text-text-primary">
                    <span>#{tag}</span>
                    <button
                      type="button"
                      aria-label={`Xóa thẻ ${tag}`}
                      className="inline-flex h-11 w-11 items-center justify-center rounded-full text-text-muted transition-colors hover:bg-danger-tint hover:text-danger-ink focus-visible:outline-2 focus-visible:outline-terracotta"
                      onClick={() => {
                        setDraft((prev) => ({
                          ...prev,
                          tags: prev.tags.filter((_, i) => i !== idx),
                        }));
                        clearFieldError("tags");
                        announce(`Đã xóa thẻ ${tag}.`);
                      }}
                    >
                      <X className="h-4 w-4" aria-hidden="true" />
                    </button>
                  </span>
                </li>
              ))}
            </ul>
          )}
        </section>

        {/* Sticky Bottom Action Bar (sticky on tablet/desktop >= sm, static bottom flow on mobile < 640px) */}
        <div className="rounded-[var(--radius-panel)] border border-border bg-surface/95 p-3.5 shadow-elevated backdrop-blur sm:sticky sm:bottom-3 sm:z-20 sm:px-5 sm:py-3.5">
          <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
            <div className="flex flex-wrap items-center gap-2 text-xs text-text-muted">
              {conflictState ? (
                <span className="inline-flex items-center gap-1.5 font-semibold text-danger-ink">
                  <AlertTriangle className="h-4 w-4 shrink-0" aria-hidden="true" />
                  Đang có xung đột 409 — cần sao chép JSON và tải bản mới trước
                  khi lưu
                </span>
              ) : isDirty ? (
                <span>Bạn đang có thay đổi chưa lưu.</span>
              ) : (
                <span>Biểu mẫu hiện khớp với dữ liệu gốc.</span>
              )}
            </div>

            <div className="flex flex-wrap items-center justify-end gap-2.5">
              <Button
                type="button"
                variant="outline"
                size="md"
                className="min-h-11"
                disabled={isSaving}
                onClick={(event) =>
                  handleRequestNavigation(backTargetUrl, event.currentTarget)
                }
              >
                Hủy
              </Button>

              <Button
                type="submit"
                variant="primary"
                size="md"
                className="min-h-11"
                disabled={isSaving || conflictState !== null}
                isLoading={isSaving}
                leftIcon={<Save className="h-4 w-4" />}
              >
                {mode === "create" ? "Tạo bản nháp" : "Lưu thay đổi"}
              </Button>
            </div>
          </div>
        </div>
      </form>

      {/* Dirty Leave Guard Dialog */}
      <ConfirmDialog
        isOpen={leaveDialogTarget !== null}
        title="Rời trang khi chưa lưu thay đổi?"
        description="Các thay đổi chưa lưu trên công thức này (bao gồm ảnh vừa tải lên chưa gắn vào bản ghi) sẽ bị hủy bỏ."
        confirmLabel="Bỏ thay đổi và rời trang"
        cancelLabel="Tiếp tục chỉnh sửa"
        tone="warning"
        returnFocusRef={leaveTriggerRef}
        onCancel={() => setLeaveDialogTarget(null)}
        onConfirm={() => {
          void handleConfirmLeave();
        }}
      />
        </>
      )}
    </div>
  );
}
