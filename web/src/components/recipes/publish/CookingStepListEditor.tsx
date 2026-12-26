"use client";

import {
  ArrowDown,
  ArrowUp,
  ImagePlus,
  Loader2,
  Plus,
  Trash2,
} from "lucide-react";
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
import { FormField } from "@/components/ui/form-field";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import type { MediaUploadResponse } from "@/features/media/media-api";
import {
  RECIPE_LIMITS,
  type CookingStepFormRow,
  type RecipePublishFormValues,
  type UploadedImageDraftItem,
} from "@/features/recipes/recipe-publish-schemas";

export interface CookingStepListEditorProps {
  control: Control<RecipePublishFormValues>;
  register: UseFormRegister<RecipePublishFormValues>;
  setValue: UseFormSetValue<RecipePublishFormValues>;
  errors: FieldErrors<RecipePublishFormValues>;
  disabled?: boolean;
  onUploadFile: (file: File) => Promise<MediaUploadResponse>;
  onDiscardStagedAsset: (assetId: string) => Promise<void>;
}

export function createEmptyCookingStepRow(localId: string): CookingStepFormRow {
  return {
    localId,
    title: "",
    instruction: "",
    durationMinutes: "",
    tip: "",
    stepImage: null,
  };
}

export function CookingStepListEditor({
  control,
  register,
  setValue,
  errors,
  disabled = false,
  onUploadFile,
  onDiscardStagedAsset,
}: CookingStepListEditorProps) {
  const { fields, append, remove, move } = useFieldArray({
    control,
    name: "cookingSteps",
    keyName: "rhfKey",
  });

  const watchedSteps = useWatch({
    control,
    name: "cookingSteps",
    defaultValue: [],
  });

  const [uploadingKey, setUploadingKey] = useState<string | null>(null);
  const [stepUploadError, setStepUploadError] = useState<Record<string, string>>(
    {},
  );

  const arrayError =
    errors.cookingSteps?.message ?? errors.cookingSteps?.root?.message;

  const handleAdd = () => {
    if (fields.length >= RECIPE_LIMITS.stepsMax) {
      return;
    }
    append(createEmptyCookingStepRow(`step-${Date.now()}-${fields.length}`));
  };

  const handleRemoveStep = async (index: number) => {
    const stepImage = watchedSteps?.[index]?.stepImage;
    remove(index);
    if (stepImage?.assetId) {
      await onDiscardStagedAsset(stepImage.assetId);
    }
  };

  const handleStepImageSelect = async (
    index: number,
    localId: string,
    file: File | undefined,
  ) => {
    if (!file) return;
    setStepUploadError((prev) => {
      const next = { ...prev };
      delete next[localId];
      return next;
    });
    setUploadingKey(localId);

    try {
      const previous = watchedSteps?.[index]?.stepImage;
      const uploaded = await onUploadFile(file);
      const draftItem: UploadedImageDraftItem = {
        localId: `img-${uploaded.assetId}`,
        assetId: uploaded.assetId,
        publicId: uploaded.publicId,
        imageUrl: uploaded.imageUrl,
        altText: `Minh họa bước ${index + 1}`,
        format: uploaded.format,
        width: uploaded.width,
        height: uploaded.height,
        bytes: uploaded.bytes,
        scope: "RECIPE_IMAGE",
      };
      setValue(`cookingSteps.${index}.stepImage`, draftItem, {
        shouldDirty: true,
        shouldValidate: true,
      });
      if (previous?.assetId) {
        await onDiscardStagedAsset(previous.assetId);
      }
    } catch (err) {
      setStepUploadError((prev) => ({
        ...prev,
        [localId]:
          err instanceof Error
            ? err.message
            : "Chưa thể tải ảnh bước nấu lên lúc này.",
      }));
    } finally {
      setUploadingKey((prev) => (prev === localId ? null : prev));
    }
  };

  const handleRemoveStepImage = async (index: number) => {
    const current = watchedSteps?.[index]?.stepImage;
    setValue(`cookingSteps.${index}.stepImage`, null, {
      shouldDirty: true,
      shouldValidate: true,
    });
    if (current?.assetId) {
      await onDiscardStagedAsset(current.assetId);
    }
  };

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h2 className="typo-h2 text-text-primary">Các bước thực hiện</h2>
          <p className="mt-1 text-sm text-text-muted">
            Thứ tự bước được đánh số tự động liên tục (Bước 1, 2, ...). Tối đa{" "}
            {RECIPE_LIMITS.stepsMax} bước.
          </p>
        </div>

        <Button
          type="button"
          variant="outline"
          size="sm"
          disabled={disabled || fields.length >= RECIPE_LIMITS.stepsMax}
          leftIcon={<Plus className="h-4 w-4" />}
          onClick={handleAdd}
        >
          Thêm bước nấu
        </Button>
      </div>

      {arrayError && <FeedbackBanner tone="error" message={arrayError} />}

      {fields.length === 0 ? (
        <div className="rounded-[var(--radius-control)] border border-dashed border-border bg-surface-tint px-5 py-6 text-center">
          <p className="text-sm font-medium text-text-primary">
            Chưa có bước hướng dẫn nào.
          </p>
          <p className="mt-1 text-xs text-text-muted">
            Để gửi kiểm duyệt, công thức phải có ít nhất 1 bước thực hiện.
          </p>
          <div className="mt-4">
            <Button
              type="button"
              variant="outline"
              size="sm"
              disabled={disabled}
              leftIcon={<Plus className="h-4 w-4" />}
              onClick={handleAdd}
            >
              Thêm bước đầu tiên
            </Button>
          </div>
        </div>
      ) : (
        <div className="space-y-4">
          {fields.map((field, index) => {
            const liveStep = watchedSteps?.[index] ?? field;
            const stepErrors = errors.cookingSteps?.[index];
            const isUploading = uploadingKey === field.localId;
            const uploadErr = stepUploadError[field.localId];

            return (
              <Card key={field.rhfKey} variant="tint">
                <CardContent className="space-y-4 p-4 sm:p-5">
                  <div className="flex flex-wrap items-center justify-between gap-2 border-b border-border pb-3">
                    <div className="flex items-center gap-2">
                      <span className="inline-flex h-7 items-center rounded-full bg-sage-tint px-3 text-xs font-bold text-sage-ink tabular-nums">
                        Bước {index + 1}
                      </span>
                      {liveStep.stepImage && (
                        <Badge variant="outline">Có ảnh minh họa</Badge>
                      )}
                    </div>

                    <div className="flex items-center gap-1.5">
                      <Button
                        type="button"
                        variant="ghost"
                        size="sm"
                        disabled={disabled || index === 0}
                        aria-label={`Di chuyển bước ${index + 1} lên`}
                        onClick={() => move(index, index - 1)}
                      >
                        <ArrowUp className="h-3.5 w-3.5" aria-hidden="true" />
                      </Button>
                      <Button
                        type="button"
                        variant="ghost"
                        size="sm"
                        disabled={disabled || index === fields.length - 1}
                        aria-label={`Di chuyển bước ${index + 1} xuống`}
                        onClick={() => move(index, index + 1)}
                      >
                        <ArrowDown className="h-3.5 w-3.5" aria-hidden="true" />
                      </Button>
                      <Button
                        type="button"
                        variant="ghost"
                        size="sm"
                        disabled={disabled}
                        aria-label={`Xóa bước ${index + 1}`}
                        onClick={() => void handleRemoveStep(index)}
                        className="text-danger-ink hover:bg-danger-tint"
                      >
                        <Trash2 className="h-3.5 w-3.5" aria-hidden="true" />
                        <span className="sr-only sm:not-sr-only">Xóa</span>
                      </Button>
                    </div>
                  </div>

                  <div className="grid gap-4 md:grid-cols-12">
                    <div className="md:col-span-8">
                      <FormField
                        label="Tiêu đề bước (tùy chọn)"
                        htmlFor={`step-title-${field.localId}`}
                        error={stepErrors?.title?.message}
                      >
                        <Input
                          id={`step-title-${field.localId}`}
                          type="text"
                          placeholder="VD: Sơ chế và chần xương bò"
                          disabled={disabled}
                          invalid={Boolean(stepErrors?.title)}
                          {...register(`cookingSteps.${index}.title`)}
                        />
                      </FormField>
                    </div>

                    <div className="md:col-span-4">
                      <FormField
                        label="Thời lượng bước (phút)"
                        htmlFor={`step-duration-${field.localId}`}
                        error={stepErrors?.durationMinutes?.message}
                      >
                        <Input
                          id={`step-duration-${field.localId}`}
                          type="text"
                          inputMode="numeric"
                          placeholder="VD: 15"
                          disabled={disabled}
                          invalid={Boolean(stepErrors?.durationMinutes)}
                          {...register(`cookingSteps.${index}.durationMinutes`)}
                        />
                      </FormField>
                    </div>
                  </div>

                  <FormField
                    label="Hướng dẫn thực hiện"
                    htmlFor={`step-instruction-${field.localId}`}
                    required
                    error={stepErrors?.instruction?.message}
                  >
                    <Textarea
                      id={`step-instruction-${field.localId}`}
                      rows={3}
                      placeholder="Mô tả rõ thao tác, nhiệt độ lửa và dấu hiệu hoàn thành của bước này..."
                      disabled={disabled}
                      invalid={Boolean(stepErrors?.instruction)}
                      {...register(`cookingSteps.${index}.instruction`)}
                    />
                  </FormField>

                  <div className="grid gap-4 md:grid-cols-12 md:items-start">
                    <div className="md:col-span-7">
                      <FormField
                        label="Mẹo nhỏ khi nấu (tùy chọn)"
                        htmlFor={`step-tip-${field.localId}`}
                        error={stepErrors?.tip?.message}
                      >
                        <Input
                          id={`step-tip-${field.localId}`}
                          type="text"
                          placeholder="VD: Hớt bọt thường xuyên để nước dùng trong hơn"
                          disabled={disabled}
                          invalid={Boolean(stepErrors?.tip)}
                          {...register(`cookingSteps.${index}.tip`)}
                        />
                      </FormField>
                    </div>

                    <div className="md:col-span-5">
                      <p className="mb-1.5 text-sm font-semibold text-text-primary">
                        Ảnh bước {index + 1} (tùy chọn)
                      </p>

                      {liveStep.stepImage ? (
                        <div className="flex items-start gap-3 rounded-[var(--radius-control)] border border-border bg-surface p-2.5">
                          <CloudinaryImage
                            src={liveStep.stepImage.imageUrl}
                            alt={
                              liveStep.stepImage.altText ||
                              `Ảnh bước ${index + 1}`
                            }
                            aspectRatio="1/1"
                            width={64}
                            height={64}
                            containerClassName="h-16 w-16 shrink-0"
                          />
                          <div className="min-w-0 flex-1 space-y-1.5">
                            <Input
                              type="text"
                              aria-label={`Mô tả ảnh bước ${index + 1}`}
                              placeholder="Mô tả ngắn cho ảnh bước"
                              disabled={disabled}
                              {...register(
                                `cookingSteps.${index}.stepImage.altText`,
                              )}
                            />
                            <Button
                              type="button"
                              variant="ghost"
                              size="sm"
                              disabled={disabled}
                              onClick={() => void handleRemoveStepImage(index)}
                              className="text-danger-ink hover:bg-danger-tint"
                            >
                              Gỡ ảnh bước
                            </Button>
                          </div>
                        </div>
                      ) : (
                        <label
                          htmlFor={`step-image-input-${field.localId}`}
                          className="flex min-h-11 cursor-pointer items-center justify-center gap-2 rounded-[var(--radius-control)] border border-dashed border-border bg-surface px-3 py-2 text-xs font-medium text-text-primary transition-colors hover:border-sage hover:bg-sage-tint/35"
                        >
                          {isUploading ? (
                            <>
                              <Loader2
                                className="h-4 w-4 animate-spin"
                                aria-hidden="true"
                              />
                              <span>Đang tải ảnh...</span>
                            </>
                          ) : (
                            <>
                              <ImagePlus
                                className="h-4 w-4 text-sage-ink"
                                aria-hidden="true"
                              />
                              <span>Tải ảnh minh họa bước {index + 1}</span>
                            </>
                          )}
                          <input
                            id={`step-image-input-${field.localId}`}
                            type="file"
                            accept="image/jpeg,image/png,image/webp"
                            disabled={disabled || isUploading}
                            className="sr-only"
                            onChange={(event) => {
                              const file = event.target.files?.[0];
                              event.target.value = "";
                              void handleStepImageSelect(
                                index,
                                field.localId,
                                file,
                              );
                            }}
                          />
                        </label>
                      )}

                      {uploadErr && (
                        <p
                          role="alert"
                          className="mt-1.5 text-xs font-medium text-danger"
                        >
                          {uploadErr}
                        </p>
                      )}
                    </div>
                  </div>
                </CardContent>
              </Card>
            );
          })}
        </div>
      )}
    </div>
  );
}
