"use client";

import { ImagePlus, Loader2, Sparkles, Trash2, UploadCloud } from "lucide-react";
import { useState } from "react";
import {
  useFieldArray,
  useWatch,
  type Control,
  type FieldErrors,
  type UseFormRegister,
  type UseFormSetValue,
} from "react-hook-form";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { CloudinaryImage } from "@/components/ui/cloudinary-image";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { Input } from "@/components/ui/input";
import type { MediaUploadResponse } from "@/features/media/media-api";
import {
  RECIPE_LIMITS,
  type RecipePublishFormValues,
  type UploadedImageDraftItem,
} from "@/features/recipes/recipe-publish-schemas";

export interface RecipeMediaSectionProps {
  control: Control<RecipePublishFormValues>;
  register: UseFormRegister<RecipePublishFormValues>;
  setValue: UseFormSetValue<RecipePublishFormValues>;
  errors: FieldErrors<RecipePublishFormValues>;
  disabled?: boolean;
  onUploadFile: (file: File) => Promise<MediaUploadResponse>;
  onDiscardStagedAsset: (assetId: string) => Promise<void>;
}

export function RecipeMediaSection({
  control,
  register,
  setValue,
  errors,
  disabled = false,
  onUploadFile,
  onDiscardStagedAsset,
}: RecipeMediaSectionProps) {
  const {
    fields: galleryFields,
    append: appendGallery,
    remove: removeGallery,
  } = useFieldArray({
    control,
    name: "galleryImages",
    keyName: "rhfKey",
  });

  const coverImage = useWatch({ control, name: "coverImage" });
  const galleryImages = useWatch({ control, name: "galleryImages" }) ?? [];
  const cookingSteps = useWatch({ control, name: "cookingSteps" }) ?? [];

  const [uploadingCover, setUploadingCover] = useState(false);
  const [uploadingGallery, setUploadingGallery] = useState(false);
  const [mediaError, setMediaError] = useState<string | null>(null);

  const stepImagesCount = cookingSteps.filter((s) => s.stepImage !== null).length;
  const totalImagesCount =
    (coverImage ? 1 : 0) + galleryImages.length + stepImagesCount;
  const remainingSlots = RECIPE_LIMITS.imagesMax - totalImagesCount;

  const toDraftItem = (
    uploaded: MediaUploadResponse,
    defaultAlt: string,
  ): UploadedImageDraftItem => ({
    localId: `media-${uploaded.assetId}`,
    assetId: uploaded.assetId,
    publicId: uploaded.publicId,
    imageUrl: uploaded.imageUrl,
    altText: defaultAlt,
    format: uploaded.format,
    width: uploaded.width,
    height: uploaded.height,
    bytes: uploaded.bytes,
    scope: "RECIPE_IMAGE",
  });

  const handleCoverUpload = async (file: File | undefined) => {
    if (!file) return;
    if (!coverImage && remainingSlots <= 0) {
      setMediaError(
        `Đã đạt giới hạn tối đa ${RECIPE_LIMITS.imagesMax} ảnh cho một công thức.`,
      );
      return;
    }

    setMediaError(null);
    setUploadingCover(true);
    try {
      const previousAssetId = coverImage?.assetId;
      const uploaded = await onUploadFile(file);
      setValue(
        "coverImage",
        toDraftItem(uploaded, "Ảnh bìa món ăn"),
        { shouldDirty: true, shouldValidate: true },
      );
      if (previousAssetId) {
        await onDiscardStagedAsset(previousAssetId);
      }
    } catch (err) {
      setMediaError(
        err instanceof Error ? err.message : "Không thể tải ảnh bìa lên.",
      );
    } finally {
      setUploadingCover(false);
    }
  };

  const handleRemoveCover = async () => {
    const previousId = coverImage?.assetId;
    setValue("coverImage", null, { shouldDirty: true, shouldValidate: true });
    if (previousId) {
      await onDiscardStagedAsset(previousId);
    }
  };

  const handleGalleryUpload = async (file: File | undefined) => {
    if (!file) return;
    if (remainingSlots <= 0) {
      setMediaError(
        `Đã đạt giới hạn tối đa ${RECIPE_LIMITS.imagesMax} ảnh cho một công thức.`,
      );
      return;
    }

    setMediaError(null);
    setUploadingGallery(true);
    try {
      const uploaded = await onUploadFile(file);
      appendGallery(
        toDraftItem(uploaded, `Ảnh món ăn #${galleryFields.length + 1}`),
      );
    } catch (err) {
      setMediaError(
        err instanceof Error
          ? err.message
          : "Không thể tải ảnh thư viện lên.",
      );
    } finally {
      setUploadingGallery(false);
    }
  };

  const handleRemoveGallery = async (index: number) => {
    const target = galleryImages[index];
    removeGallery(index);
    if (target?.assetId) {
      await onDiscardStagedAsset(target.assetId);
    }
  };

  const galleryLimitError = errors.galleryImages?.message;

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div>
          <h2 className="typo-h2 text-text-primary">Hình ảnh món ăn</h2>
          <p className="mt-1 text-sm text-text-muted">
            Chấp nhận JPEG, PNG hoặc WebP tĩnh, tối đa 5 MB mỗi tệp. Ảnh được
            tải tạm an toàn lên Cloudinary và chỉ gắn chính thức khi lưu công thức.
          </p>
        </div>
        <Badge variant="outline" tabularNums>
          {totalImagesCount}/{RECIPE_LIMITS.imagesMax} ảnh
        </Badge>
      </div>

      {(mediaError || galleryLimitError) && (
        <FeedbackBanner
          tone="error"
          title="Lưu ý tải ảnh"
          message={(mediaError ?? galleryLimitError) || "Lỗi tải ảnh."}
        />
      )}

      <div className="grid gap-5 lg:grid-cols-12">
        {/* Cover Image Slot (single primary=true COVER asset) */}
        <Card variant="tint" className="lg:col-span-5">
          <CardContent className="space-y-3 p-4 sm:p-5">
            <div className="flex items-center justify-between gap-2">
              <span className="text-sm font-semibold text-text-primary">
                Ảnh bìa món ăn (COVER)
              </span>
              <Badge variant="sage">
                <Sparkles className="h-3 w-3" aria-hidden="true" />
                Ảnh đại diện chính
              </Badge>
            </div>

            {coverImage ? (
              <div className="space-y-3">
                <CloudinaryImage
                  src={coverImage.imageUrl}
                  alt={coverImage.altText || "Xem trước ảnh bìa món ăn"}
                  aspectRatio="4/3"
                  containerClassName="w-full"
                />
                <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-text-muted">
                  <span>
                    {coverImage.width}×{coverImage.height} •{" "}
                    {coverImage.bytes >= 1024
                      ? `${Math.round(coverImage.bytes / 1024)} KB`
                      : `${coverImage.bytes} B`}
                  </span>
                  <Badge variant="outline">STAGED</Badge>
                </div>
                <Input
                  type="text"
                  aria-label="Mô tả alt text cho ảnh bìa"
                  placeholder="Mô tả ảnh bìa (tùy chọn)"
                  disabled={disabled}
                  {...register("coverImage.altText")}
                />
                <div className="flex flex-wrap gap-2">
                  <label
                    htmlFor="cover-image-replace-input"
                    className="inline-flex min-h-9 cursor-pointer items-center justify-center gap-1.5 rounded-[var(--radius-control)] border border-border bg-surface px-3 py-1.5 text-xs font-semibold text-text-primary hover:bg-surface-tint"
                  >
                    <UploadCloud className="h-3.5 w-3.5" aria-hidden="true" />
                    Thay ảnh bìa
                    <input
                      id="cover-image-replace-input"
                      type="file"
                      accept="image/jpeg,image/png,image/webp"
                      disabled={disabled || uploadingCover}
                      className="sr-only"
                      onChange={(event) => {
                        const file = event.target.files?.[0];
                        event.target.value = "";
                        void handleCoverUpload(file);
                      }}
                    />
                  </label>
                  <Button
                    type="button"
                    variant="ghost"
                    size="sm"
                    disabled={disabled || uploadingCover}
                    onClick={() => void handleRemoveCover()}
                    className="text-danger-ink hover:bg-danger-tint"
                  >
                    <Trash2 className="h-3.5 w-3.5" aria-hidden="true" />
                    Gỡ ảnh bìa
                  </Button>
                </div>
              </div>
            ) : (
              <label
                htmlFor="cover-image-upload-input"
                className="flex min-h-48 cursor-pointer flex-col items-center justify-center gap-2 rounded-[var(--radius-control)] border border-dashed border-border bg-surface p-5 text-center transition-colors hover:border-sage hover:bg-sage-tint/30"
              >
                {uploadingCover ? (
                  <>
                    <Loader2
                      className="h-6 w-6 animate-spin text-sage-ink"
                      aria-hidden="true"
                    />
                    <span className="text-sm font-medium text-text-primary">
                      Đang kiểm tra và tải ảnh bìa...
                    </span>
                  </>
                ) : (
                  <>
                    <UploadCloud
                      className="h-7 w-7 text-sage-ink"
                      aria-hidden="true"
                    />
                    <span className="text-sm font-semibold text-text-primary">
                      Chọn ảnh bìa món ăn
                    </span>
                    <span className="text-xs text-text-muted">
                      JPEG, PNG, WebP tĩnh • Tối đa 5 MB
                    </span>
                  </>
                )}
                <input
                  id="cover-image-upload-input"
                  type="file"
                  accept="image/jpeg,image/png,image/webp"
                  disabled={disabled || uploadingCover}
                  className="sr-only"
                  onChange={(event) => {
                    const file = event.target.files?.[0];
                    event.target.value = "";
                    void handleCoverUpload(file);
                  }}
                />
              </label>
            )}
          </CardContent>
        </Card>

        {/* Gallery Images Slot */}
        <Card variant="tint" className="lg:col-span-7">
          <CardContent className="space-y-3 p-4 sm:p-5">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <span className="text-sm font-semibold text-text-primary">
                Thư viện ảnh thành phẩm (GALLERY)
              </span>

              <label
                htmlFor="gallery-image-upload-input"
                className="inline-flex min-h-9 cursor-pointer items-center justify-center gap-1.5 rounded-[var(--radius-control)] border border-border bg-surface px-3 py-1.5 text-xs font-semibold text-text-primary transition-colors hover:bg-surface-tint"
              >
                {uploadingGallery ? (
                  <>
                    <Loader2
                      className="h-3.5 w-3.5 animate-spin"
                      aria-hidden="true"
                    />
                    <span>Đang tải ảnh...</span>
                  </>
                ) : (
                  <>
                    <ImagePlus className="h-3.5 w-3.5" aria-hidden="true" />
                    <span>Thêm ảnh thư viện</span>
                  </>
                )}
                <input
                  id="gallery-image-upload-input"
                  type="file"
                  accept="image/jpeg,image/png,image/webp"
                  disabled={disabled || uploadingGallery || remainingSlots <= 0}
                  className="sr-only"
                  onChange={(event) => {
                    const file = event.target.files?.[0];
                    event.target.value = "";
                    void handleGalleryUpload(file);
                  }}
                />
              </label>
            </div>

            {galleryFields.length === 0 ? (
              <div className="flex min-h-48 items-center justify-center rounded-[var(--radius-control)] border border-dashed border-border bg-surface px-4 py-8 text-center text-xs text-text-muted">
                Chưa có ảnh thư viện. Bạn có thể thêm nhiều góc chụp món ăn
                hoặc để trống nếu không cần.
              </div>
            ) : (
              <div className="grid gap-3 sm:grid-cols-2">
                {galleryFields.map((field, index) => {
                  const item = galleryImages[index] ?? field;
                  return (
                    <div
                      key={field.rhfKey}
                      className="space-y-2 rounded-[var(--radius-control)] border border-border bg-surface p-3"
                    >
                      <CloudinaryImage
                        src={item.imageUrl}
                        alt={item.altText || `Ảnh thư viện ${index + 1}`}
                        aspectRatio="16/9"
                      />
                      <Input
                        type="text"
                        aria-label={`Mô tả ảnh thư viện ${index + 1}`}
                        placeholder="Mô tả ảnh (tùy chọn)"
                        disabled={disabled}
                        {...register(`galleryImages.${index}.altText`)}
                      />
                      <div className="flex items-center justify-between gap-2 text-xs text-text-muted">
                        <span>
                          {item.width}×{item.height}
                        </span>
                        <Button
                          type="button"
                          variant="ghost"
                          size="sm"
                          disabled={disabled}
                          aria-label={`Xóa ảnh thư viện ${index + 1}`}
                          onClick={() => void handleRemoveGallery(index)}
                          className="text-danger-ink hover:bg-danger-tint"
                        >
                          <Trash2 className="h-3.5 w-3.5" aria-hidden="true" />
                          Xóa
                        </Button>
                      </div>
                    </div>
                  );
                })}
              </div>
            )}
          </CardContent>
        </Card>
      </div>
    </div>
  );
}
