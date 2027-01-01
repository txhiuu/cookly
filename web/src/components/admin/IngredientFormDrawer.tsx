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
  type FocusEvent,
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
import { Select } from "@/components/ui/select";
import { useToast } from "@/components/ui/toast";
import {
  adminIngredientFormSchema,
  buildIngredientFormDefaults,
  deriveNormalizedNamePreview,
  normalizeAndOrderAllowedUnits,
  toIngredientUpsertPayload,
  type AdminIngredientFormValues,
} from "@/features/admin/admin-ingredient-schemas";
import {
  mapAdminIngredientError,
  type MappedIngredientError,
} from "@/features/admin/admin-ingredients-api";
import {
  INGREDIENT_GROUP_META,
  INGREDIENT_GROUPS,
  type AdminIngredientResponse,
  type CanonicalIngredientGroup,
} from "@/features/admin/types";
import {
  useAdminIngredientDetailQuery,
  useCreateAdminIngredientMutation,
  useUpdateAdminIngredientMutation,
} from "@/features/admin/use-admin-ingredients-query";
import {
  discardStagedMediaImage,
  uploadIngredientImageToStaging,
  type MediaUploadResponse,
} from "@/features/media/media-api";
import { normalizeApiError } from "@/lib/errors";
import { AliasTagInput } from "./AliasTagInput";
import { SlideOverDrawer } from "./SlideOverDrawer";
import { UnitTagInput } from "./UnitTagInput";

export interface IngredientFormDrawerProps {
  isOpen: boolean;
  mode: "create" | "edit";
  userId: string;
  initialIngredient?: AdminIngredientResponse | null;
  returnFocusRef?: RefObject<HTMLElement | null>;
  onForbidden?: () => void;
  onClose: () => void;
  onSaved?: (saved: AdminIngredientResponse, mode: "create" | "edit") => void;
}

type IngredientFormDrawerSessionProps = Omit<IngredientFormDrawerProps, "isOpen">;

function areStringArraysEqual(a: readonly string[], b: readonly string[]): boolean {
  if (a.length !== b.length) return false;
  return a.every((val, idx) => val === b[idx]);
}

function IngredientFormDrawerSession({
  mode,
  userId,
  initialIngredient = null,
  returnFocusRef,
  onForbidden,
  onClose,
  onSaved,
}: IngredientFormDrawerSessionProps) {
  const formId = useId();
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const { pushToast } = useToast();

  const [stagedAsset, setStagedAsset] = useState<MediaUploadResponse | null>(null);
  const stagedAssetRef = useRef<MediaUploadResponse | null>(null);
  const discardedAssetIdsRef = useRef<Set<string>>(new Set());

  const [isUploadingImage, setIsUploadingImage] = useState(false);
  const [isDiscardingImage, setIsDiscardingImage] = useState(false);
  const [imageError, setImageError] = useState<string | null>(null);
  const [bannerError, setBannerError] = useState<MappedIngredientError | null>(null);
  const lastAppliedDetailUpdatedAtRef = useRef<string | null>(
    initialIngredient?.updatedAt ?? null,
  );

  const codeFieldId = `${formId}-code`;
  const nameFieldId = `${formId}-name`;
  const normalizedPreviewId = `${formId}-normalized-preview`;
  const groupFieldId = `${formId}-ingredientGroup`;
  const defaultUnitFieldId = `${formId}-defaultUnit`;
  const allowedUnitsFieldId = `${formId}-allowedUnits`;
  const aliasesFieldId = `${formId}-aliases`;
  const activeFieldId = `${formId}-active`;
  const imageUrlFieldId = `${formId}-imageUrl`;

  const detailQuery = useAdminIngredientDetailQuery({
    userId,
    ingredientId: mode === "edit" ? (initialIngredient?.id ?? null) : null,
    enabled: Boolean(mode === "edit" && initialIngredient?.id),
    onForbidden,
  });

  const activeAuthoritativeIngredient =
    mode === "edit" ? (detailQuery.data ?? initialIngredient) : null;

  const createMutation = useCreateAdminIngredientMutation({ userId, onForbidden });
  const updateMutation = useUpdateAdminIngredientMutation({ userId, onForbidden });
  const isSubmitting = createMutation.isPending || updateMutation.isPending;

  const {
    register,
    handleSubmit,
    reset,
    control,
    getValues,
    setValue,
    setError,
    clearErrors,
    formState: { errors, isDirty },
  } = useForm<AdminIngredientFormValues>({
    resolver: zodResolver(adminIngredientFormSchema),
    defaultValues: buildIngredientFormDefaults(initialIngredient),
    mode: "onBlur",
  });

  const watchedName = useWatch({ control, name: "name" }) ?? "";
  const watchedGroup = useWatch({ control, name: "ingredientGroup" }) ?? "OTHER";
  const watchedDefaultUnit = useWatch({ control, name: "defaultUnit" }) ?? "";
  const watchedAllowedUnits = useWatch({ control, name: "allowedUnits" }) ?? [];
  const watchedAliases = useWatch({ control, name: "aliases" }) ?? [];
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
      // Best-effort cleanup on drawer cancel/unmount; Backend reconciliation cleans orphans.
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
    reset(buildIngredientFormDefaults(detailQuery.data));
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

  const handleDefaultUnitBlur = (event: FocusEvent<HTMLInputElement>) => {
    const currentAllowed = getValues("allowedUnits") ?? [];
    const synced = normalizeAndOrderAllowedUnits(
      event.target.value,
      currentAllowed,
    );
    if (!areStringArraysEqual(synced, currentAllowed)) {
      setValue("allowedUnits", synced, {
        shouldDirty: true,
        shouldValidate: true,
      });
    }
  };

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
      const uploaded = await uploadIngredientImageToStaging(file);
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
        message: "Ảnh sẽ được gắn chính thức khi bạn lưu nguyên liệu.",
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
          message: "Đã gỡ ảnh tạm khỏi nguyên liệu.",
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
    // Saving with imageUrl=null & imagePublicId=null releases the previous ATTACHED asset server-side.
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

    if (
      stagedAssetRef.current &&
      nextUrl.trim() !== stagedAssetRef.current.imageUrl
    ) {
      const oldStaged = stagedAssetRef.current;
      updateStagedAssetState(null);
      void discardStagedAssetOnce(oldStaged.assetId).catch(() => undefined);
    }

    const originalUrl = activeAuthoritativeIngredient?.imageUrl ?? "";
    const originalPublicId =
      activeAuthoritativeIngredient?.imagePublicId ?? null;
    if (
      nextUrl.trim() &&
      nextUrl.trim() === originalUrl.trim() &&
      originalPublicId
    ) {
      setValue("imagePublicId", originalPublicId, { shouldDirty: true });
    } else {
      setValue("imagePublicId", null, { shouldDirty: true });
    }
  };

  const submitIngredientForm = async (rawValues: AdminIngredientFormValues) => {
    setBannerError(null);
    const parsed = adminIngredientFormSchema.safeParse(rawValues);
    if (!parsed.success) {
      return;
    }

    let payload;
    try {
      payload = toIngredientUpsertPayload(parsed.data);
    } catch (err) {
      const msg =
        err instanceof Error ? err.message : "Danh sách đơn vị cho phép không hợp lệ.";
      setError("allowedUnits", { type: "manual", message: msg });
      return;
    }

    try {
      const saved =
        mode === "create"
          ? await createMutation.mutateAsync(payload)
          : await updateMutation.mutateAsync({
              id: activeAuthoritativeIngredient!.id,
              payload,
            });

      // Staged asset is now claimed by Backend (ATTACHED); clear ref BEFORE closing
      // so unmount/close cleanup never invokes DELETE /staged on an ATTACHED asset.
      updateStagedAssetState(null);
      reset(buildIngredientFormDefaults(saved));
      pushToast({
        tone: "success",
        title:
          mode === "create"
            ? "Đã tạo nguyên liệu mới"
            : "Đã cập nhật nguyên liệu",
        message: `${saved.name} (${saved.code}) — chuẩn hóa "${saved.normalizedName}".`,
      });
      onSaved?.(saved, mode);
      onClose();
    } catch (err) {
      const mapped = mapAdminIngredientError(err);
      for (const [field, message] of Object.entries(mapped.fieldErrors)) {
        if (message) {
          setError(field as keyof AdminIngredientFormValues, {
            type: "server",
            message,
          });
        }
      }
      setBannerError(mapped);
    }
  };

  const normalizedPreview = deriveNormalizedNamePreview(watchedName);
  const hasPreviewableImage = Boolean(watchedImageUrl.trim());
  const isDirtyWithMedia = isDirty || Boolean(stagedAsset);

  const imageStatusBadge = stagedAsset
    ? { label: "Ảnh tạm (STAGED)", variant: "butter" as const }
    : watchedImagePublicId
      ? { label: "Ảnh đã gắn (ATTACHED)", variant: "sage" as const }
      : hasPreviewableImage
        ? { label: "URL ngoài", variant: "neutral" as const }
        : null;

  const groupOptions: Array<{ value: string; label: string }> =
    INGREDIENT_GROUPS.map((group) => ({
      value: group,
      label: `${INGREDIENT_GROUP_META[group as CanonicalIngredientGroup].label} (${group})`,
    }));
  if (
    watchedGroup &&
    !INGREDIENT_GROUPS.includes(watchedGroup as CanonicalIngredientGroup)
  ) {
    groupOptions.push({
      value: watchedGroup,
      label: `${watchedGroup} (Nhóm mở rộng)`,
    });
  }

  return (
    <SlideOverDrawer
      isOpen
      eyebrow={
        mode === "create"
          ? "POST /API/V1/ADMIN/INGREDIENTS"
          : "PUT /API/V1/ADMIN/INGREDIENTS/{ID}"
      }
      title={
        mode === "create"
          ? "Tạo nguyên liệu chuẩn mới"
          : `Chỉnh sửa nguyên liệu${activeAuthoritativeIngredient ? `: ${activeAuthoritativeIngredient.code}` : ""}`
      }
      description="Nguyên liệu chuẩn dùng chung cho định lượng công thức, gợi ý tìm kiếm và Excel Import."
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
            type="button"
            variant="primary"
            size="md"
            disabled={isSubmitting || isUploadingImage || isDiscardingImage}
            isLoading={isSubmitting}
            loadingLabel={mode === "create" ? "Đang tạo..." : "Đang lưu..."}
            onClick={() => {
              void handleSubmit(submitIngredientForm)();
            }}
          >
            {mode === "create" ? "Tạo nguyên liệu" : "Lưu thay đổi"}
          </Button>
        </>
      )}
    >
      <form
        id={formId}
        onKeyDownCapture={(event) => {
          if (
            event.key === "Enter" &&
            (event.target as HTMLElement | null)?.closest(
              '[data-prevent-enter-submit="true"]',
            )
          ) {
            event.preventDefault();
            event.nativeEvent.preventDefault();
          }
        }}
        onSubmit={(event) => {
          // Guard against Chromium / WebDriver implicit form submission when Enter is pressed
          // inside auxiliary tag inputs; explicit submission happens via the footer primary button.
          event.preventDefault();
        }}
        noValidate
        className="space-y-4"
      >
        {detailQuery.isError && (
          <FeedbackBanner
            tone="warning"
            title="Không tải được chi tiết mới nhất"
            message={mapAdminIngredientError(detailQuery.error).message}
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
          label="Mã nguyên liệu (code)"
          htmlFor={codeFieldId}
          required
          hint="Tối đa 60 ký tự (A-Z, 0-9, _, -). Server tự chuẩn hóa chữ hoa."
          error={errors.code?.message}
        >
          <Input
            id={codeFieldId}
            placeholder="VD: THIT_BO_THAN"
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
          label="Tên nguyên liệu"
          htmlFor={nameFieldId}
          required
          hint="Tối đa 120 ký tự, không chứa thẻ HTML."
          error={errors.name?.message}
        >
          <Input
            id={nameFieldId}
            placeholder="VD: Thịt bò thăn nội"
            invalid={Boolean(errors.name)}
            aria-describedby={getFormFieldDescribedBy(nameFieldId, {
              hasError: Boolean(errors.name),
              hasHint: true,
              extraIds: [normalizedPreviewId],
            })}
            disabled={isSubmitting}
            {...register("name")}
          />

          <div
            id={normalizedPreviewId}
            className="mt-1 rounded-[var(--radius-control)] border border-border bg-surface-tint px-3 py-2 text-xs text-text-muted"
          >
            <div className="flex flex-wrap items-center gap-1.5">
              <span>Normalized Name (preview tham khảo):</span>
              <code className="rounded bg-surface px-1.5 py-0.5 font-mono font-semibold text-text-primary">
                {normalizedPreview || "—"}
              </code>
            </div>
            {mode === "edit" && activeAuthoritativeIngredient?.normalizedName && (
              <p className="mt-1 text-[11px] text-text-secondary">
                Đang lưu trên server:{" "}
                <code className="font-mono font-semibold text-text-primary">
                  {activeAuthoritativeIngredient.normalizedName}
                </code>
              </p>
            )}
            <span className="mt-0.5 block text-[11px] text-text-secondary">
              Tên không dấu do Backend tự động sinh khi lưu (chỉ đọc).
            </span>
          </div>
        </FormField>

        <AliasTagInput
          inputId={aliasesFieldId}
          canonicalName={watchedName}
          aliases={watchedAliases}
          errorMessage={errors.aliases?.message}
          disabled={isSubmitting}
          onClearExternalError={() => {
            clearErrors("aliases");
          }}
          onChange={(nextAliases) =>
            setValue("aliases", nextAliases, {
              shouldDirty: true,
              shouldValidate: true,
            })
          }
        />

        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <FormField
            label="Nhóm nguyên liệu (ingredientGroup)"
            htmlFor={groupFieldId}
            hint="12 nhóm chuẩn của Cookly."
            error={errors.ingredientGroup?.message}
          >
            <Select
              id={groupFieldId}
              invalid={Boolean(errors.ingredientGroup)}
              aria-describedby={getFormFieldDescribedBy(groupFieldId, {
                hasError: Boolean(errors.ingredientGroup),
                hasHint: true,
              })}
              disabled={isSubmitting}
              options={groupOptions}
              {...register("ingredientGroup")}
            />
          </FormField>

          <FormField
            label="Đơn vị mặc định (defaultUnit)"
            htmlFor={defaultUnitFieldId}
            required
            hint="Tối đa 30 ký tự (VD: gram, ml, quả)."
            error={errors.defaultUnit?.message}
          >
            <Input
              id={defaultUnitFieldId}
              placeholder="VD: gram"
              invalid={Boolean(errors.defaultUnit)}
              aria-describedby={getFormFieldDescribedBy(defaultUnitFieldId, {
                hasError: Boolean(errors.defaultUnit),
                hasHint: true,
              })}
              disabled={isSubmitting}
              {...register("defaultUnit", { onBlur: handleDefaultUnitBlur })}
            />
          </FormField>
        </div>

        <UnitTagInput
          inputId={allowedUnitsFieldId}
          defaultUnit={watchedDefaultUnit}
          allowedUnits={watchedAllowedUnits}
          errorMessage={errors.allowedUnits?.message}
          disabled={isSubmitting}
          onChange={(nextUnits) =>
            setValue("allowedUnits", nextUnits, {
              shouldDirty: true,
              shouldValidate: true,
            })
          }
        />

        <div className="rounded-[var(--radius-control)] border border-border bg-surface-tint px-3.5 py-2.5">
          <Checkbox
            id={activeFieldId}
            label="Hiển thị công khai (active)"
            description="Cho phép chọn nguyên liệu này khi soạn hoặc lọc công thức mới."
            disabled={isSubmitting}
            {...register("active")}
          />
        </div>

        <div className="space-y-3 rounded-[var(--radius-card)] border border-border bg-surface-tint p-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div>
              <p className="text-sm font-semibold text-text-primary">
                Ảnh đại diện nguyên liệu (tùy chọn)
              </p>
              <p className="text-xs text-text-muted">
                JPG, PNG hoặc WebP tĩnh, tối đa 5 MB qua scope{" "}
                <code className="font-mono text-[11px] font-semibold">
                  INGREDIENT_IMAGE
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
                aria-label="Chọn tệp ảnh nguyên liệu"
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

          {hasPreviewableImage ? (
            <div className="flex flex-col gap-3 rounded-[var(--radius-control)] border border-border bg-surface p-3 sm:flex-row sm:items-center sm:justify-between">
              <div className="flex min-w-0 items-center gap-3">
                <CloudinaryImage
                  src={watchedImageUrl}
                  alt={`Xem trước ảnh ${watchedName || "nguyên liệu"}`}
                  aspectRatio="1/1"
                  width={64}
                  height={64}
                  fallbackLabel="URL"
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
          ) : (
            <div className="flex items-center gap-2.5 rounded-[var(--radius-control)] border border-dashed border-border bg-surface px-3 py-2.5 text-xs text-text-muted">
              <ImagePlus
                className="h-4 w-4 shrink-0 text-text-secondary"
                aria-hidden="true"
              />
              <span>
                Chưa chọn ảnh. Bạn có thể tải ảnh lên hoặc dán URL HTTP/HTTPS hợp lệ bên dưới.
              </span>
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

export function IngredientFormDrawer({
  isOpen,
  mode,
  initialIngredient = null,
  ...rest
}: IngredientFormDrawerProps) {
  if (!isOpen) {
    return null;
  }

  return (
    <IngredientFormDrawerSession
      key={`${mode}:${initialIngredient?.id ?? "new"}`}
      mode={mode}
      initialIngredient={initialIngredient}
      {...rest}
    />
  );
}
