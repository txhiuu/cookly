"use client";

import {
  AlertTriangle,
  ArrowDown,
  ArrowUp,
  ImagePlus,
  Loader2,
  Trash2,
} from "lucide-react";
import { useRef, useState } from "react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Checkbox } from "@/components/ui/checkbox";
import { CloudinaryImage } from "@/components/ui/cloudinary-image";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { FormField, getFormFieldDescribedBy } from "@/components/ui/form-field";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import {
  ADMIN_RECIPE_LIMITS,
  moveArrayItem,
  resolveEffectiveCoverClientKey,
  syncAdminRecipeStepsAndImages,
  type AdminCookingStepDraft,
  type AdminRecipeImageDraft,
} from "@/features/admin/admin-recipe-schemas";
import {
  discardStagedRecipeImage,
  uploadRecipeImageToStaging,
  validateMediaFileBeforeUpload,
} from "@/features/media/media-api";
import type { RecipeImageType } from "@/features/recipes/types";
import { ApiError } from "@/lib/errors";

export interface AdminRecipeMediaSectionProps {
  images: AdminRecipeImageDraft[];
  cookingSteps: AdminCookingStepDraft[];
  errors: Record<string, string>;
  onChangeImages: (nextImages: AdminRecipeImageDraft[]) => void;
  onTrackStagedAssetId: (assetId: string) => void;
  onUntrackStagedAssetId: (assetId: string) => void;
  onForbidden?: () => void;
  onAnnounce: (message: string) => void;
}

export function AdminRecipeMediaSection({
  images,
  cookingSteps,
  errors,
  onChangeImages,
  onTrackStagedAssetId,
  onUntrackStagedAssetId,
  onForbidden,
  onAnnounce,
}: AdminRecipeMediaSectionProps) {
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const [isUploading, setIsUploading] = useState(false);
  const [uploadProgress, setUploadProgress] = useState(0);
  const [uploadError, setUploadError] = useState<string | null>(null);

  const effectiveCoverKey = resolveEffectiveCoverClientKey(images);
  const orphanCount = images.filter(
    (img) =>
      img.imageType === "STEP" &&
      (img.orphanedFromDeletedStep ||
        !img.stepClientKey ||
        !cookingSteps.some((step) => step.clientKey === img.stepClientKey)),
  ).length;

  async function handleFileSelect(event: React.ChangeEvent<HTMLInputElement>) {
    const files = Array.from(event.target.files ?? []);
    event.target.value = "";
    if (files.length === 0) {
      return;
    }

    setUploadError(null);

    if (images.length + files.length > ADMIN_RECIPE_LIMITS.imagesMax) {
      setUploadError(
        `Tối đa ${ADMIN_RECIPE_LIMITS.imagesMax} hình ảnh cho mỗi công thức.`,
      );
      return;
    }

    for (const file of files) {
      const validation = await validateMediaFileBeforeUpload(file);
      if (!validation.ok) {
        setUploadError(
          validation.errorMessage ?? "Tệp ảnh không hợp lệ, vui lòng chọn lại.",
        );
        return;
      }
    }

    setIsUploading(true);
    let workingImages = [...images];

    try {
      for (const file of files) {
        setUploadProgress(0);
        const uploaded = await uploadRecipeImageToStaging(file, {
          onUploadProgress: (percent) => setUploadProgress(percent),
        });
        onTrackStagedAssetId(uploaded.assetId);

        const defaultType: RecipeImageType =
          workingImages.length === 0 ? "COVER" : "GALLERY";
        const defaultPrimary = workingImages.length === 0;

        const nextImg: AdminRecipeImageDraft = {
          clientKey: `img-staged-${uploaded.assetId}`,
          existingId: null,
          stagedAssetId: uploaded.assetId,
          imageType: defaultType,
          stepClientKey: "",
          cloudinaryPublicId: uploaded.publicId,
          imageUrl: uploaded.imageUrl,
          altText: "",
          primary: defaultPrimary,
          orphanedFromDeletedStep: false,
        };

        workingImages = syncAdminRecipeStepsAndImages(cookingSteps, [
          ...workingImages,
          nextImg,
        ]);
        onChangeImages(workingImages);
        onAnnounce(`Đã tải lên ảnh mới (${defaultType}).`);
      }
    } catch (error) {
      if (error instanceof ApiError && error.status === 403) {
        onForbidden?.();
        return;
      }
      const message =
        error instanceof ApiError
          ? error.message
          : error instanceof Error
            ? error.message
            : "Tải ảnh lên thất bại. Vui lòng thử lại hoặc kiểm tra cấu hình Cloudinary.";
      setUploadError(message);
      onAnnounce(`Tải ảnh thất bại: ${message}`);
    } finally {
      setIsUploading(false);
      setUploadProgress(0);
    }
  }

  function handleMoveImage(index: number, direction: "up" | "down") {
    const moved = images[index];
    if (!moved) {
      return;
    }
    const targetIndex = direction === "up" ? index - 1 : index + 1;
    const reordered = moveArrayItem(images, index, direction);
    onChangeImages(reordered);
    onAnnounce(
      `Đã di chuyển ảnh #${index + 1} sang vị trí #${targetIndex + 1}.`,
    );

    requestAnimationFrame(() => {
      const nextDirection =
        direction === "up" && targetIndex === 0 && reordered.length > 1
          ? "down"
          : direction === "down" &&
              targetIndex === reordered.length - 1 &&
              reordered.length > 1
            ? "up"
            : direction;
      const targetButton = document.getElementById(
        `img-move-${moved.clientKey}-${nextDirection}`,
      );
      targetButton?.focus();
    });
  }

  async function handleRemoveImage(index: number) {
    const target = images[index];
    if (!target) {
      return;
    }
    const remaining = images.filter((_, idx) => idx !== index);
    onChangeImages(remaining);
    onAnnounce(`Đã gỡ ảnh #${index + 1} khỏi danh sách công thức.`);

    // Only discard newly staged assets uploaded in this session; never delete persisted images.
    if (target.stagedAssetId && !target.existingId) {
      onUntrackStagedAssetId(target.stagedAssetId);
      try {
        await discardStagedRecipeImage(target.stagedAssetId);
      } catch {
        // Non-blocking cleanup; durable server cleanup handles stale staging assets.
      }
    }
  }

  function handleTogglePrimary(index: number, checked: boolean) {
    const next = images.map((img, idx) => {
      if (idx === index) {
        return { ...img, primary: checked };
      }
      return checked ? { ...img, primary: false } : img;
    });
    onChangeImages(next);
  }

  function handleChangeType(index: number, imageType: RecipeImageType) {
    const next = images.map((img, idx) => {
      if (idx !== index) {
        return img;
      }
      return {
        ...img,
        imageType,
        stepClientKey:
          imageType === "STEP"
            ? img.stepClientKey || cookingSteps[0]?.clientKey || ""
            : "",
        orphanedFromDeletedStep:
          imageType === "STEP" ? cookingSteps.length === 0 : false,
      };
    });
    onChangeImages(syncAdminRecipeStepsAndImages(cookingSteps, next));
  }

  function handleChangeStepKey(index: number, stepClientKey: string) {
    const next = images.map((img, idx) => {
      if (idx !== index) {
        return img;
      }
      return {
        ...img,
        stepClientKey,
        orphanedFromDeletedStep: !stepClientKey,
      };
    });
    onChangeImages(syncAdminRecipeStepsAndImages(cookingSteps, next));
  }

  return (
    <section
      aria-labelledby="recipe-media-heading"
      className="space-y-4 rounded-[var(--radius-panel)] border border-border bg-surface p-5 shadow-soft sm:p-6"
    >
      <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
        <div>
          <h2
            id="recipe-media-heading"
            className="font-serif text-xl font-semibold text-text-primary"
          >
            Hình ảnh công thức ({images.length}/{ADMIN_RECIPE_LIMITS.imagesMax})
          </h2>
          <p className="mt-1 text-xs leading-relaxed text-text-muted">
            Tải ảnh thật lên hệ thống Cloudinary của Cookly, chọn tối đa 1 ảnh
            Primary và gắn ảnh bước (STEP) theo bước nấu thực tế.
          </p>
        </div>

        <div className="shrink-0">
          <input
            ref={fileInputRef}
            type="file"
            accept="image/jpeg,image/png,image/webp"
            multiple
            className="sr-only"
            aria-label="Chọn tệp hình ảnh để tải lên"
            onChange={(event) => {
              void handleFileSelect(event);
            }}
          />
          <Button
            type="button"
            variant="secondary"
            size="md"
            className="min-h-11"
            disabled={isUploading || images.length >= ADMIN_RECIPE_LIMITS.imagesMax}
            leftIcon={
              isUploading ? (
                <Loader2 className="h-4 w-4 animate-spin" />
              ) : (
                <ImagePlus className="h-4 w-4" />
              )
            }
            onClick={() => fileInputRef.current?.click()}
          >
            {isUploading ? `Đang tải lên (${uploadProgress}%)` : "Tải ảnh lên"}
          </Button>
        </div>
      </div>

      {isUploading && (
        <div
          role="status"
          aria-live="polite"
          className="space-y-1.5 rounded-[var(--radius-control)] border border-border bg-surface-tint px-4 py-3"
        >
          <div className="flex items-center justify-between text-xs font-medium text-text-primary">
            <span>Đang tải ảnh lên máy chủ Cookly Media...</span>
            <span className="tabular-nums">{uploadProgress}%</span>
          </div>
          <div className="h-2 w-full overflow-hidden rounded-full bg-border">
            <div
              className="h-full bg-action-primary transition-all duration-150"
              style={{ width: `${uploadProgress}%` }}
            />
          </div>
        </div>
      )}

      {uploadError && (
        <FeedbackBanner
          tone="error"
          title="Không thể tải hình ảnh"
          message={uploadError}
        />
      )}

      {errors.images && (
        <FeedbackBanner tone="error" title="Lỗi danh sách ảnh" message={errors.images} />
      )}

      {errors.imagesPrimary && (
        <FeedbackBanner
          tone="error"
          title="Trùng ảnh chính (Primary)"
          message={errors.imagesPrimary}
        />
      )}

      {orphanCount > 0 && (
        <FeedbackBanner
          tone="warning"
          title={`Có ${orphanCount} ảnh STEP chưa gắn bước nấu`}
          message="Bước nấu trước đó đã bị xóa hoặc ảnh STEP chưa có bước liên kết. Ảnh vẫn được giữ lại — vui lòng chọn bước nấu mới hoặc đổi loại ảnh sang GALLERY/COVER trước khi lưu."
        />
      )}

      {images.length === 0 ? (
        <p className="rounded-[var(--radius-control)] border border-dashed border-border bg-surface-tint px-4 py-6 text-center text-sm text-text-muted">
          Chưa có hình ảnh nào. Bạn có thể tải ảnh mới hoặc tạo bản nháp trước
          rồi bổ sung ảnh sau.
        </p>
      ) : (
        <div className="space-y-4">
          {images.map((img, index) => {
            const isEffectiveCover = effectiveCoverKey === img.clientKey;
            const stepError = errors[`images.${index}.stepClientKey`];
            const altError = errors[`images.${index}.altText`];
            const urlError = errors[`images.${index}.imageUrl`];
            const stepFieldId = `image-${img.clientKey}-step`;
            const altFieldId = `image-${img.clientKey}-alt`;
            const typeFieldId = `image-${img.clientKey}-type`;
            const isOrphan =
              img.imageType === "STEP" &&
              (img.orphanedFromDeletedStep ||
                !img.stepClientKey ||
                !cookingSteps.some((s) => s.clientKey === img.stepClientKey));

            return (
              <div
                key={img.clientKey}
                className={`rounded-[var(--radius-control)] border p-4 transition-colors ${
                  isOrphan || stepError || urlError
                    ? "border-danger/60 bg-danger-tint/20"
                    : "border-border bg-surface-tint/45"
                }`}
              >
                <div className="flex flex-col gap-4 md:flex-row">
                  <div className="w-full shrink-0 space-y-2 md:w-44">
                    <CloudinaryImage
                      src={img.imageUrl}
                      alt={img.altText || `Ảnh công thức ${index + 1}`}
                      aspectRatio="4/3"
                      fallbackLabel="Xem trước ảnh"
                    />
                    <div className="flex flex-wrap gap-1.5">
                      <Badge variant="outline">#{index}</Badge>
                      {img.primary && <Badge variant="sage">Primary</Badge>}
                      {isEffectiveCover && (
                        <Badge variant="butter">Ảnh đại diện</Badge>
                      )}
                      {img.stagedAssetId ? (
                        <Badge variant="neutral">Mới tải lên</Badge>
                      ) : (
                        <Badge variant="outline">Đã lưu</Badge>
                      )}
                    </div>
                  </div>

                  <div className="min-w-0 flex-1 space-y-3">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <p className="truncate font-mono text-xs text-text-muted">
                        {img.cloudinaryPublicId}
                      </p>

                      <div className="flex flex-wrap items-center gap-1.5">
                        <Button
                          id={`img-move-${img.clientKey}-up`}
                          type="button"
                          variant="outline"
                          size="sm"
                          className="h-11 w-11 p-0"
                          aria-label={`Di chuyển ảnh #${index + 1} lên`}
                          disabled={index === 0}
                          onClick={() => handleMoveImage(index, "up")}
                        >
                          <ArrowUp className="h-4 w-4" aria-hidden="true" />
                        </Button>
                        <Button
                          id={`img-move-${img.clientKey}-down`}
                          type="button"
                          variant="outline"
                          size="sm"
                          className="h-11 w-11 p-0"
                          aria-label={`Di chuyển ảnh #${index + 1} xuống`}
                          disabled={index === images.length - 1}
                          onClick={() => handleMoveImage(index, "down")}
                        >
                          <ArrowDown className="h-4 w-4" aria-hidden="true" />
                        </Button>
                        <Button
                          type="button"
                          variant="danger"
                          size="sm"
                          className="h-11 w-11 p-0"
                          aria-label={`Gỡ ảnh #${index + 1}`}
                          onClick={() => {
                            void handleRemoveImage(index);
                          }}
                        >
                          <Trash2 className="h-4 w-4" aria-hidden="true" />
                        </Button>
                      </div>
                    </div>

                    {urlError && (
                      <p role="alert" className="text-xs font-medium text-danger">
                        {urlError}
                      </p>
                    )}

                    <div className="grid gap-3 sm:grid-cols-2">
                      <FormField label="Loại ảnh" htmlFor={typeFieldId}>
                        <Select
                          id={typeFieldId}
                          value={img.imageType}
                          onChange={(event) =>
                            handleChangeType(
                              index,
                              event.target.value as RecipeImageType,
                            )
                          }
                          options={[
                            { value: "COVER", label: "Ảnh bìa (COVER)" },
                            { value: "GALLERY", label: "Thư viện (GALLERY)" },
                            { value: "STEP", label: "Minh họa bước (STEP)" },
                          ]}
                        />
                      </FormField>

                      {img.imageType === "STEP" && (
                        <FormField
                          label="Gắn với bước nấu"
                          htmlFor={stepFieldId}
                          required
                          error={
                            stepError ||
                            (isOrphan
                              ? "Ảnh STEP cần chọn bước nấu hoặc chuyển loại ảnh."
                              : undefined)
                          }
                        >
                          <Select
                            id={stepFieldId}
                            value={img.stepClientKey}
                            invalid={Boolean(stepError || isOrphan)}
                            aria-describedby={getFormFieldDescribedBy(
                              stepFieldId,
                              { hasError: Boolean(stepError || isOrphan) },
                            )}
                            onChange={(event) =>
                              handleChangeStepKey(index, event.target.value)
                            }
                          >
                            <option value="">— Chọn bước nấu —</option>
                            {cookingSteps.map((step, sIdx) => (
                              <option key={step.clientKey} value={step.clientKey}>
                                {`Bước ${sIdx + 1}${
                                  step.title.trim()
                                    ? `: ${step.title.trim()}`
                                    : ""
                                }`}
                              </option>
                            ))}
                          </Select>
                        </FormField>
                      )}
                    </div>

                    <FormField
                      label="Mô tả thay thế (Alt text)"
                      htmlFor={altFieldId}
                      error={altError}
                    >
                      <Input
                        id={altFieldId}
                        value={img.altText}
                        invalid={Boolean(altError)}
                        aria-describedby={getFormFieldDescribedBy(altFieldId, {
                          hasError: Boolean(altError),
                        })}
                        maxLength={ADMIN_RECIPE_LIMITS.altTextMax}
                        placeholder="Mô tả ngắn nội dung ảnh (hỗ trợ SEO & truy cập)..."
                        onChange={(event) => {
                          const value = event.target.value;
                          onChangeImages(
                            images.map((item, idx) =>
                              idx === index ? { ...item, altText: value } : item,
                            ),
                          );
                        }}
                      />
                    </FormField>

                    <div className="pt-1">
                      <Checkbox
                        checked={img.primary}
                        label="Đặt làm ảnh chính (Primary)"
                        description="Tối đa 1 ảnh Primary; hệ thống ưu tiên Primary -> COVER -> ảnh đầu tiên."
                        onChange={(event) =>
                          handleTogglePrimary(index, event.target.checked)
                        }
                      />
                    </div>

                    {isOrphan && (
                      <p className="flex items-center gap-1.5 text-xs font-medium text-danger-ink">
                        <AlertTriangle className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />
                        <span>
                          Bước nấu liên kết không còn tồn tại; vui lòng chọn bước
                          mới hoặc đổi sang GALLERY/COVER để tiếp tục lưu.
                        </span>
                      </p>
                    )}
                  </div>
                </div>
              </div>
            );
          })}
        </div>
      )}
    </section>
  );
}
