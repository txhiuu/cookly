"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { ImagePlus, Trash2, UploadCloud } from "lucide-react";
import {
  useCallback,
  useEffect,
  useId,
  useRef,
  useState,
  type ChangeEvent,
  type RefObject,
} from "react";
import { useForm, useWatch } from "react-hook-form";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Checkbox } from "@/components/ui/checkbox";
import { CloudinaryImage } from "@/components/ui/cloudinary-image";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { FormField, getFormFieldDescribedBy } from "@/components/ui/form-field";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { useToast } from "@/components/ui/toast";
import {
  mapAdminCategoryError,
  type MappedCategoryError,
} from "@/features/admin/admin-categories-api";
import {
  CATEGORY_LIMITS,
  adminCategoryFormSchema,
  buildCategoryFormDefaults,
  generateCategorySlugPreview,
  toCategoryUpsertPayload,
  type AdminCategoryFormValues,
} from "@/features/admin/admin-category-schemas";
import type { AdminCategoryResponse } from "@/features/admin/types";
import {
  useAdminCategoryDetailQuery,
  useCreateAdminCategoryMutation,
  useUpdateAdminCategoryMutation,
} from "@/features/admin/use-admin-categories-query";
import {
  discardStagedMediaImage,
  uploadCategoryImageToStaging,
  type MediaUploadResponse,
} from "@/features/media/media-api";
import { normalizeApiError } from "@/lib/errors";
import { SlideOverDrawer } from "./SlideOverDrawer";

export interface CategoryFormDrawerProps {
  isOpen: boolean;
  mode: "create" | "edit";
  userId: string;
  initialCategory?: AdminCategoryResponse | null;
  returnFocusRef?: RefObject<HTMLElement | null>;
  onForbidden?: () => void;
  onClose: () => void;
  onSaved?: (saved: AdminCategoryResponse, mode: "create" | "edit") => void;
}

type CategoryFormDrawerSessionProps = Omit<CategoryFormDrawerProps, "isOpen">;

function CategoryFormDrawerSession({
  mode,
  userId,
  initialCategory = null,
  returnFocusRef,
  onForbidden,
  onClose,
  onSaved,
}: CategoryFormDrawerSessionProps) {
  const formId = useId();
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const { pushToast } = useToast();

  const [stagedAsset, setStagedAsset] = useState<MediaUploadResponse | null>(null);
  const stagedAssetRef = useRef<MediaUploadResponse | null>(null);
  const discardedAssetIdsRef = useRef<Set<string>>(new Set());

  const [isUploadingImage, setIsUploadingImage] = useState(false);
  const [isDiscardingImage, setIsDiscardingImage] = useState(false);
  const [imageError, setImageError] = useState<string | null>(null);
  const [bannerError, setBannerError] = useState<MappedCategoryError | null>(null);
  const lastAppliedDetailUpdatedAtRef = useRef<string | null>(
    initialCategory?.updatedAt ?? null,
  );

  const codeFieldId = `${formId}-code`;
  const nameFieldId = `${formId}-name`;
  const slugFieldId = `${formId}-slug`;
  const slugPreviewId = `${formId}-slug-preview`;
  const sortOrderFieldId = `${formId}-sortOrder`;
  const activeFieldId = `${formId}-active`;
  const descriptionFieldId = `${formId}-description`;
  const descriptionCounterId = `${formId}-description-counter`;
  const imageUrlFieldId = `${formId}-imageUrl`;

  const detailQuery = useAdminCategoryDetailQuery({
    userId,
    categoryId: mode === "edit" ? (initialCategory?.id ?? null) : null,
    enabled: Boolean(mode === "edit" && initialCategory?.id),
    onForbidden,
  });

  const activeAuthoritativeCategory =
    mode === "edit" ? (detailQuery.data ?? initialCategory) : null;

  const createMutation = useCreateAdminCategoryMutation({ userId, onForbidden });
  const updateMutation = useUpdateAdminCategoryMutation({ userId, onForbidden });
  const isSubmitting = createMutation.isPending || updateMutation.isPending;

  const {
    register,
    handleSubmit,
    reset,
    control,
    setValue,
    setError,
    clearErrors,
    formState: { errors, isDirty },
  } = useForm<AdminCategoryFormValues>({
    resolver: zodResolver(adminCategoryFormSchema),
    defaultValues: buildCategoryFormDefaults(initialCategory),
    mode: "onBlur",
  });

  const watchedName = useWatch({ control, name: "name" }) ?? "";
  const watchedSlug = useWatch({ control, name: "slug" }) ?? "";
  const watchedDescription = useWatch({ control, name: "description" }) ?? "";
  const watchedImageUrl = useWatch({ control, name: "imageUrl" }) ?? "";
  const watchedImagePublicId = useWatch({ control, name: "imagePublicId" }) ?? null;

  const updateStagedAssetState = useCallback(
    (next: MediaUploadResponse | null) => {
      stagedAssetRef.current = next;
      setStagedAsset(next);
    },
    [],
  );

  const discardStagedAssetOnce = useCallback(async (assetId: string) => {
    if (!assetId || discardedAssetIdsRef.current.has(assetId)) {
      return;
    }
    discardedAssetIdsRef.current.add(assetId);
    try {
      await discardStagedMediaImage(assetId);
    } catch (err) {
      const apiErr = normalizeApiError(err);
      if (apiErr.status === 404) {
        return;
      }
      discardedAssetIdsRef.current.delete(assetId);
      throw err;
    }
  }, []);

  const cleanupUnclaimedStagedAsset = useCallback(() => {
    const asset = stagedAssetRef.current;
    if (!asset) {
      return;
    }
    stagedAssetRef.current = null;
    void discardStagedAssetOnce(asset.assetId).catch(() => {
      // Best-effort cleanup on drawer cancel/unmount; durable Backend cleanup worker handles orphans.
    });
  }, [discardStagedAssetOnce]);

  useEffect(() => {
    if (
      mode !== "edit" ||
      !detailQuery.data ||
      isDirty ||
      stagedAssetRef.current
    ) {
      return;
    }
    if (lastAppliedDetailUpdatedAtRef.current === detailQuery.data.updatedAt) {
      return;
    }
    lastAppliedDetailUpdatedAtRef.current = detailQuery.data.updatedAt;
    reset(buildCategoryFormDefaults(detailQuery.data));
  }, [detailQuery.data, isDirty, mode, reset]);

  useEffect(() => {
    return () => {
      cleanupUnclaimedStagedAsset();
    };
  }, [cleanupUnclaimedStagedAsset]);

  const handleCloseDrawer = useCallback(() => {
    cleanupUnclaimedStagedAsset();
    onClose();
  }, [cleanupUnclaimedStagedAsset, onClose]);

  const handleFileChange = async (event: ChangeEvent<HTMLInputElement>) => {
    const file = event.target.files?.[0];
    event.target.value = "";
    if (!file) {
      return;
    }

    setImageError(null);
    clearErrors("imageUrl");
    setIsUploadingImage(true);

    const previousStaged = stagedAssetRef.current;
    try {
      const uploaded = await uploadCategoryImageToStaging(file);
      if (previousStaged && previousStaged.assetId !== uploaded.assetId) {
        void discardStagedAssetOnce(previousStaged.assetId).catch(() => undefined);
      }
      updateStagedAssetState(uploaded);
      setValue("imageUrl", uploaded.imageUrl, {
        shouldDirty: true,
        shouldValidate: true,
      });
      setValue("imagePublicId", uploaded.publicId, {
        shouldDirty: true,
        shouldValidate: true,
      });
      pushToast({
        tone: "success",
        title: "Đã tải ảnh tạm (STAGED)",
        message: "Ảnh sẽ được gắn chính thức khi bạn lưu danh mục.",
      });
    } catch (err) {
      const apiErr = normalizeApiError(err);
      setImageError(apiErr.message);
    } finally {
      setIsUploadingImage(false);
    }
  };

  const handleRemoveImage = async () => {
    setImageError(null);
    clearErrors("imageUrl");

    if (stagedAssetRef.current) {
      const targetAsset = stagedAssetRef.current;
      setIsDiscardingImage(true);
      try {
        await discardStagedAssetOnce(targetAsset.assetId);
        updateStagedAssetState(null);
        setValue("imageUrl", "", {
          shouldDirty: true,
          shouldValidate: true,
        });
        setValue("imagePublicId", null, {
          shouldDirty: true,
          shouldValidate: true,
        });
        pushToast({
          tone: "info",
          message: "Đã gỡ ảnh tạm khỏi danh mục.",
        });
      } catch (err) {
        const apiErr = normalizeApiError(err);
        setImageError(
          `Không thể xóa ảnh tạm trên máy chủ (${apiErr.message}). Bạn có thể thử gỡ lại.`,
        );
      } finally {
        setIsDiscardingImage(false);
      }
      return;
    }

    // Existing ATTACHED image or manual URL: NEVER call DELETE /staged/{assetId}.
    // Sending imageUrl=null & imagePublicId=null on save triggers Backend releaseRemovedAssets().
    setValue("imageUrl", "", {
      shouldDirty: true,
      shouldValidate: true,
    });
    setValue("imagePublicId", null, {
      shouldDirty: true,
      shouldValidate: true,
    });
  };

  const handleManualImageUrlChange = (event: ChangeEvent<HTMLInputElement>) => {
    const nextUrl = event.target.value;
    setImageError(null);
    clearErrors("imageUrl");
    setValue("imageUrl", nextUrl, {
      shouldDirty: true,
      shouldValidate: false,
    });

    if (stagedAssetRef.current && nextUrl.trim() !== stagedAssetRef.current.imageUrl) {
      const oldStaged = stagedAssetRef.current;
      updateStagedAssetState(null);
      void discardStagedAssetOnce(oldStaged.assetId).catch(() => undefined);
    }

    const originalUrl = activeAuthoritativeCategory?.imageUrl ?? "";
    const originalPublicId = activeAuthoritativeCategory?.imagePublicId ?? null;
    if (nextUrl.trim() && nextUrl.trim() === originalUrl.trim() && originalPublicId) {
      setValue("imagePublicId", originalPublicId, { shouldDirty: true });
    } else {
      setValue("imagePublicId", null, { shouldDirty: true });
    }
  };

  const submitCategoryForm = async (rawValues: AdminCategoryFormValues) => {
    setBannerError(null);
    const parsed = adminCategoryFormSchema.safeParse(rawValues);
    if (!parsed.success) {
      return;
    }

    const payload = toCategoryUpsertPayload(parsed.data);

    try {
      const saved =
        mode === "create"
          ? await createMutation.mutateAsync(payload)
          : await updateMutation.mutateAsync({
              id: activeAuthoritativeCategory!.id,
              payload,
            });

      // Staged asset is now claimed by Backend (ATTACHED); clear staged ref BEFORE closing
      // so unmount/close cleanup never calls DELETE /staged on an ATTACHED asset.
      updateStagedAssetState(null);
      reset(buildCategoryFormDefaults(saved));
      pushToast({
        tone: "success",
        title:
          mode === "create"
            ? "Đã tạo danh mục mới"
            : "Đã cập nhật danh mục",
        message: `${saved.name} (${saved.code}) đã được lưu với slug "${saved.slug}".`,
      });
      onSaved?.(saved, mode);
      onClose();
    } catch (err) {
      const mapped = mapAdminCategoryError(err);
      for (const [field, message] of Object.entries(mapped.fieldErrors)) {
        if (message) {
          setError(field as keyof AdminCategoryFormValues, {
            type: "server",
            message,
          });
        }
      }
      setBannerError(mapped);
    }
  };

  const slugPreview = generateCategorySlugPreview(watchedName);
  const showSlugAutoPreview = !watchedSlug.trim();
  const hasPreviewableImage = Boolean(watchedImageUrl.trim());
  const isDirtyWithMedia = isDirty || Boolean(stagedAsset);

  const imageStatusBadge = stagedAsset
    ? { label: "Ảnh tạm (STAGED)", variant: "butter" as const }
    : watchedImagePublicId
      ? { label: "Ảnh đã gắn (ATTACHED)", variant: "sage" as const }
      : hasPreviewableImage
        ? { label: "URL ngoài", variant: "neutral" as const }
        : null;

  return (
    <SlideOverDrawer
      isOpen
      eyebrow={
        mode === "create"
          ? "POST /API/V1/ADMIN/CATEGORIES"
          : "PUT /API/V1/ADMIN/CATEGORIES/{ID}"
      }
      title={
        mode === "create"
          ? "Tạo danh mục món ăn mới"
          : `Chỉnh sửa danh mục${activeAuthoritativeCategory ? `: ${activeAuthoritativeCategory.code}` : ""}`
      }
      description="Danh mục phẳng dùng chung cho toàn bộ công thức và bộ lọc tìm kiếm Cookly."
      isDirty={isDirtyWithMedia}
      isSubmitting={isSubmitting || isUploadingImage || isDiscardingImage}
      returnFocusRef={returnFocusRef}
      onClose={handleCloseDrawer}
      footer={({ requestClose }) => (
        <>
          <Button
            type="button"
            variant="outline"
            size="md"
            disabled={isSubmitting || isUploadingImage || isDiscardingImage}
            onClick={requestClose}
          >
            Hủy
          </Button>
          <Button
            type="submit"
            form={formId}
            variant="primary"
            size="md"
            disabled={isSubmitting || isUploadingImage || isDiscardingImage}
            isLoading={isSubmitting}
            loadingLabel={mode === "create" ? "Đang tạo..." : "Đang lưu..."}
          >
            {mode === "create" ? "Tạo danh mục" : "Lưu thay đổi"}
          </Button>
        </>
      )}
    >
      <form
        id={formId}
        onSubmit={(event) => {
          void handleSubmit(submitCategoryForm)(event);
        }}
        noValidate
        className="space-y-4"
      >
        {detailQuery.isError && (
          <FeedbackBanner
            tone="warning"
            title="Không tải được chi tiết mới nhất"
            message={mapAdminCategoryError(detailQuery.error).message}
          />
        )}

        {bannerError && (
          <FeedbackBanner
            tone="error"
            title={bannerError.title}
            message={bannerError.message}
          />
        )}

        <FormField
          label="Mã danh mục (code)"
          htmlFor={codeFieldId}
          required
          hint="Tối đa 50 ký tự (A-Z, 0-9, _, -). Server tự chuẩn hóa chữ hoa."
          error={errors.code?.message}
        >
          <Input
            id={codeFieldId}
            placeholder="VD: MON_NUOC"
            maxLength={CATEGORY_LIMITS.codeMax}
            invalid={Boolean(errors.code)}
            aria-describedby={getFormFieldDescribedBy(codeFieldId, {
              hasError: Boolean(errors.code),
              hasHint: true,
            })}
            disabled={isSubmitting}
            {...register("code")}
          />
        </FormField>

        <FormField
          label="Tên danh mục"
          htmlFor={nameFieldId}
          required
          hint="Tối đa 100 ký tự, không chứa thẻ HTML."
          error={errors.name?.message}
        >
          <Input
            id={nameFieldId}
            placeholder="VD: Món nước truyền thống"
            maxLength={CATEGORY_LIMITS.nameMax}
            invalid={Boolean(errors.name)}
            aria-describedby={getFormFieldDescribedBy(nameFieldId, {
              hasError: Boolean(errors.name),
              hasHint: true,
            })}
            disabled={isSubmitting}
            {...register("name")}
          />
        </FormField>

        <FormField
          label="Slug URL (tùy chọn)"
          htmlFor={slugFieldId}
          hint="Chỉ gồm a-z, 0-9 và dấu gạch ngang (-). Để trống để server tự sinh."
          error={errors.slug?.message}
        >
          <Input
            id={slugFieldId}
            placeholder="Để trống để server tự tạo từ tên"
            maxLength={CATEGORY_LIMITS.slugMax}
            invalid={Boolean(errors.slug)}
            aria-describedby={getFormFieldDescribedBy(slugFieldId, {
              hasError: Boolean(errors.slug),
              hasHint: true,
              extraIds: showSlugAutoPreview ? [slugPreviewId] : undefined,
            })}
            disabled={isSubmitting}
            {...register("slug")}
          />
          {showSlugAutoPreview && (
            <div
              id={slugPreviewId}
              className="mt-1 rounded-[var(--radius-control)] border border-border bg-surface-tint px-3 py-2 text-xs text-text-muted"
            >
              <span>Preview tự động (tham khảo): </span>
              <code className="rounded bg-surface px-1.5 py-0.5 font-mono font-semibold text-text-primary">
                {slugPreview || "—"}
              </code>
              <span className="mt-0.5 block text-[11px] text-text-secondary">
                Giá trị slug chính thức do Backend xác nhận sau khi lưu.
              </span>
            </div>
          )}
        </FormField>

        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 sm:items-end">
          <FormField
            label="Thứ tự sắp xếp (sortOrder)"
            htmlFor={sortOrderFieldId}
            hint="Số nguyên không âm (>= 0)."
            error={errors.sortOrder?.message}
          >
            <Input
              id={sortOrderFieldId}
              type="number"
              min={0}
              step={1}
              inputMode="numeric"
              invalid={Boolean(errors.sortOrder)}
              aria-describedby={getFormFieldDescribedBy(sortOrderFieldId, {
                hasError: Boolean(errors.sortOrder),
                hasHint: true,
              })}
              disabled={isSubmitting}
              className="tabular-nums"
              {...register("sortOrder")}
            />
          </FormField>

          <div className="rounded-[var(--radius-control)] border border-border bg-surface-tint px-3.5 py-2.5">
            <Checkbox
              id={activeFieldId}
              label="Hiển thị công khai (active)"
              description="Cho phép chọn khi tạo hoặc lọc công thức mới."
              disabled={isSubmitting}
              {...register("active")}
            />
          </div>
        </div>

        <FormField
          label="Mô tả (tùy chọn)"
          htmlFor={descriptionFieldId}
          hint="Tối đa 2.000 ký tự, không chứa thẻ HTML."
          error={errors.description?.message}
        >
          <Textarea
            id={descriptionFieldId}
            rows={4}
            maxLength={CATEGORY_LIMITS.descriptionMax}
            placeholder="Mô tả ngắn gọn về nhóm món ăn này..."
            invalid={Boolean(errors.description)}
            aria-describedby={getFormFieldDescribedBy(descriptionFieldId, {
              hasError: Boolean(errors.description),
              hasHint: true,
              extraIds: [descriptionCounterId],
            })}
            disabled={isSubmitting}
            {...register("description")}
          />
          <div className="flex justify-end">
            <span
              id={descriptionCounterId}
              className="text-xs font-medium text-text-muted tabular-nums"
            >
              {watchedDescription.length} / {CATEGORY_LIMITS.descriptionMax}
            </span>
          </div>
        </FormField>

        <div className="space-y-3 rounded-[var(--radius-card)] border border-border bg-surface-tint p-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div>
              <p className="text-sm font-semibold text-text-primary">
                Ảnh đại diện danh mục (tùy chọn)
              </p>
              <p className="text-xs text-text-muted">
                JPG, PNG hoặc WebP tĩnh, tối đa 5 MB qua scope{" "}
                <code className="font-mono text-[11px] font-semibold">
                  CATEGORY_IMAGE
                </code>
                .
              </p>
            </div>

            <div className="flex flex-wrap items-center gap-2">
              <input
                ref={fileInputRef}
                type="file"
                accept="image/jpeg,image/png,image/webp,.jpg,.jpeg,.png,.webp"
                className="sr-only"
                aria-label="Chọn tệp ảnh danh mục"
                disabled={isSubmitting || isUploadingImage || isDiscardingImage}
                onChange={handleFileChange}
              />
              <Button
                type="button"
                variant="outline"
                size="sm"
                className="min-h-11"
                disabled={isSubmitting || isUploadingImage || isDiscardingImage}
                isLoading={isUploadingImage}
                loadingLabel="Đang tải ảnh..."
                leftIcon={<UploadCloud className="h-4 w-4" />}
                onClick={() => fileInputRef.current?.click()}
              >
                Tải ảnh lên
              </Button>
            </div>
          </div>

          {hasPreviewableImage && (
            <div className="flex flex-col gap-3 rounded-[var(--radius-control)] border border-border bg-surface p-3 sm:flex-row sm:items-center sm:justify-between">
              <div className="flex min-w-0 items-center gap-3">
                <CloudinaryImage
                  src={watchedImageUrl}
                  alt={`Xem trước ảnh ${watchedName || "danh mục"}`}
                  aspectRatio="1/1"
                  width={64}
                  height={64}
                  fallbackLabel="Không xem trước được URL"
                  containerClassName="h-16 w-16 shrink-0"
                />
                <div className="min-w-0 space-y-1">
                  {imageStatusBadge && (
                    <Badge variant={imageStatusBadge.variant}>
                      {imageStatusBadge.label}
                    </Badge>
                  )}
                  <p className="truncate text-xs text-text-muted">
                    {stagedAsset
                      ? `${stagedAsset.width}×${stagedAsset.height}px • ${Math.max(1, Math.round(stagedAsset.bytes / 1024))} KB`
                      : watchedImagePublicId
                        ? `Public ID: ${watchedImagePublicId}`
                        : "Ảnh từ URL bên ngoài"}
                  </p>
                </div>
              </div>

              <Button
                type="button"
                variant="ghost"
                size="sm"
                className="min-h-11 shrink-0 text-danger-ink hover:bg-danger-tint"
                disabled={isSubmitting || isUploadingImage || isDiscardingImage}
                isLoading={isDiscardingImage}
                loadingLabel="Đang gỡ..."
                leftIcon={<Trash2 className="h-4 w-4" />}
                onClick={handleRemoveImage}
              >
                Gỡ ảnh
              </Button>
            </div>
          )}

          {!hasPreviewableImage && (
            <div className="flex items-center gap-2.5 rounded-[var(--radius-control)] border border-dashed border-border bg-surface px-3 py-2.5 text-xs text-text-muted">
              <ImagePlus className="h-4 w-4 shrink-0 text-text-secondary" aria-hidden="true" />
              <span>Chưa chọn ảnh. Bạn có thể tải ảnh lên hoặc dán URL HTTPS hợp lệ bên dưới.</span>
            </div>
          )}

          <FormField
            label="URL ảnh (HTTP/HTTPS)"
            htmlFor={imageUrlFieldId}
            hint={
              stagedAsset
                ? "URL được đồng bộ từ ảnh tạm (STAGED). Dùng nút Gỡ ảnh để đổi sang URL khác."
                : "Nhập URL http:// hoặc https:// hợp lệ (hoặc dùng nút Tải ảnh lên)."
            }
            error={imageError ?? errors.imageUrl?.message}
          >
            <Input
              id={imageUrlFieldId}
              placeholder="https://res.cloudinary.com/..."
              maxLength={CATEGORY_LIMITS.imageUrlMax}
              invalid={Boolean(imageError || errors.imageUrl)}
              aria-describedby={getFormFieldDescribedBy(imageUrlFieldId, {
                hasError: Boolean(imageError || errors.imageUrl),
                hasHint: true,
              })}
              readOnly={Boolean(stagedAsset)}
              disabled={isSubmitting || isUploadingImage}
              value={watchedImageUrl}
              onChange={handleManualImageUrlChange}
            />
          </FormField>
        </div>
      </form>
    </SlideOverDrawer>
  );
}

export function CategoryFormDrawer({
  isOpen,
  mode,
  initialCategory = null,
  ...rest
}: CategoryFormDrawerProps) {
  if (!isOpen) {
    return null;
  }

  return (
    <CategoryFormDrawerSession
      key={`${mode}:${initialCategory?.id ?? "new"}`}
      mode={mode}
      initialCategory={initialCategory}
      {...rest}
    />
  );
}
