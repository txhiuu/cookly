"use client";

import { ArrowDown, ArrowUp, Plus, Trash2 } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { FormField, getFormFieldDescribedBy } from "@/components/ui/form-field";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import {
  ADMIN_RECIPE_LIMITS,
  createEmptyAdminCookingStepDraft,
  moveArrayItem,
  removeCookingStepFromDraft,
  type AdminCookingStepDraft,
  type AdminRecipeImageDraft,
} from "@/features/admin/admin-recipe-schemas";

export interface AdminRecipeStepsSectionProps {
  cookingSteps: AdminCookingStepDraft[];
  images: AdminRecipeImageDraft[];
  errors: Record<string, string>;
  onUpdateStepsAndImages: (
    nextSteps: AdminCookingStepDraft[],
    nextImages?: AdminRecipeImageDraft[],
  ) => void;
  onAnnounce: (message: string) => void;
}

export function AdminRecipeStepsSection({
  cookingSteps,
  images,
  errors,
  onUpdateStepsAndImages,
  onAnnounce,
}: AdminRecipeStepsSectionProps) {
  function handleMoveStep(index: number, direction: "up" | "down") {
    const movedStep = cookingSteps[index];
    if (!movedStep) {
      return;
    }
    const targetIndex = direction === "up" ? index - 1 : index + 1;
    if (targetIndex < 0 || targetIndex >= cookingSteps.length) {
      return;
    }

    const nextSteps = moveArrayItem(cookingSteps, index, direction);
    onUpdateStepsAndImages(nextSteps);
    onAnnounce(
      `Đã di chuyển Bước ${index + 1} thành Bước ${targetIndex + 1}.`,
    );

    requestAnimationFrame(() => {
      const targetDir =
        direction === "up" && targetIndex === 0 && nextSteps.length > 1
          ? "down"
          : direction === "down" &&
              targetIndex === nextSteps.length - 1 &&
              nextSteps.length > 1
            ? "up"
            : direction;
      const focusTarget = document.getElementById(
        `step-move-${movedStep.clientKey}-${targetDir}`,
      );
      focusTarget?.focus();
    });
  }

  function handleRemoveStep(index: number) {
    const result = removeCookingStepFromDraft(cookingSteps, images, index);
    onUpdateStepsAndImages(result.cookingSteps, result.images);

    if (result.affectedImageCount > 0) {
      onAnnounce(
        `Đã xóa Bước ${index + 1}. ${result.affectedImageCount} ảnh STEP được giữ lại nhưng cần gán bước nấu mới hoặc đổi loại ảnh.`,
      );
    } else {
      onAnnounce(`Đã xóa Bước ${index + 1}.`);
    }
  }

  function handleAddStep() {
    if (cookingSteps.length >= ADMIN_RECIPE_LIMITS.stepsMax) {
      return;
    }
    const nextSteps = [...cookingSteps, createEmptyAdminCookingStepDraft()];
    onUpdateStepsAndImages(nextSteps);
    onAnnounce(`Đã thêm Bước ${nextSteps.length}.`);
  }

  function updateStepField(
    index: number,
    patch: Partial<AdminCookingStepDraft>,
  ) {
    const nextSteps = cookingSteps.map((step, idx) =>
      idx === index ? { ...step, ...patch } : step,
    );
    onUpdateStepsAndImages(nextSteps);
  }

  return (
    <section
      aria-labelledby="recipe-steps-heading"
      className="space-y-4 rounded-[var(--radius-panel)] border border-border bg-surface p-5 shadow-soft sm:p-6"
    >
      <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
        <div>
          <h2
            id="recipe-steps-heading"
            className="font-serif text-xl font-semibold text-text-primary"
          >
            Các bước nấu ({cookingSteps.length}/{ADMIN_RECIPE_LIMITS.stepsMax})
          </h2>
          <p className="mt-1 text-xs leading-relaxed text-text-muted">
            Thứ tự bước được đánh số liên tục 1..N. Mọi ảnh STEP liên kết sẽ tự
            cập nhật theo bước tương ứng khi đổi thứ tự.
          </p>
        </div>

        <Button
          type="button"
          variant="secondary"
          size="md"
          className="min-h-11 shrink-0"
          disabled={cookingSteps.length >= ADMIN_RECIPE_LIMITS.stepsMax}
          leftIcon={<Plus className="h-4 w-4" />}
          onClick={handleAddStep}
        >
          Thêm bước nấu
        </Button>
      </div>

      {errors.cookingSteps && (
        <FeedbackBanner
          tone="error"
          title="Lỗi danh sách bước nấu"
          message={errors.cookingSteps}
        />
      )}

      {cookingSteps.length === 0 ? (
        <div className="rounded-[var(--radius-control)] border border-dashed border-border bg-surface-tint px-4 py-6 text-center text-sm text-text-muted">
          Chưa có bước nấu nào. Bản nháp có thể để trống, nhưng công thức ở
          trạng thái Chờ duyệt hoặc Đã xuất bản yêu cầu ít nhất 1 bước nấu.
        </div>
      ) : (
        <ol className="space-y-4">
          {cookingSteps.map((step, index) => {
            const linkedImageCount = images.filter(
              (img) =>
                img.imageType === "STEP" && img.stepClientKey === step.clientKey,
            ).length;
            const titleId = `step-${step.clientKey}-title`;
            const durationId = `step-${step.clientKey}-duration`;
            const instructionId = `step-${step.clientKey}-instruction`;
            const tipId = `step-${step.clientKey}-tip`;

            const titleErr = errors[`cookingSteps.${index}.title`];
            const durationErr = errors[`cookingSteps.${index}.durationSeconds`];
            const instructionErr = errors[`cookingSteps.${index}.instruction`];
            const tipErr = errors[`cookingSteps.${index}.tip`];

            return (
              <li
                key={step.clientKey}
                className="rounded-[var(--radius-control)] border border-border bg-surface-tint/55 p-4"
              >
                <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="inline-flex h-8 min-w-8 items-center justify-center rounded-full bg-sage-tint px-3 text-xs font-bold tabular-nums text-sage-ink">
                      Bước {index + 1}
                    </span>
                    {linkedImageCount > 0 && (
                      <Badge variant="outline">
                        {linkedImageCount} ảnh STEP đính kèm
                      </Badge>
                    )}
                  </div>

                  <div className="flex flex-wrap items-center gap-1.5">
                    <Button
                      id={`step-move-${step.clientKey}-up`}
                      type="button"
                      variant="outline"
                      size="sm"
                      className="h-11 w-11 p-0"
                      aria-label={`Di chuyển Bước ${index + 1} lên`}
                      disabled={index === 0}
                      onClick={() => handleMoveStep(index, "up")}
                    >
                      <ArrowUp className="h-4 w-4" aria-hidden="true" />
                    </Button>
                    <Button
                      id={`step-move-${step.clientKey}-down`}
                      type="button"
                      variant="outline"
                      size="sm"
                      className="h-11 w-11 p-0"
                      aria-label={`Di chuyển Bước ${index + 1} xuống`}
                      disabled={index === cookingSteps.length - 1}
                      onClick={() => handleMoveStep(index, "down")}
                    >
                      <ArrowDown className="h-4 w-4" aria-hidden="true" />
                    </Button>
                    <Button
                      type="button"
                      variant="danger"
                      size="sm"
                      className="h-11 w-11 p-0"
                      aria-label={`Xóa Bước ${index + 1}`}
                      onClick={() => handleRemoveStep(index)}
                    >
                      <Trash2 className="h-4 w-4" aria-hidden="true" />
                    </Button>
                  </div>
                </div>

                <div className="grid gap-3 sm:grid-cols-[minmax(0,1fr)_180px]">
                  <FormField
                    label="Tiêu đề bước (tùy chọn)"
                    htmlFor={titleId}
                    error={titleErr}
                  >
                    <Input
                      id={titleId}
                      value={step.title}
                      invalid={Boolean(titleErr)}
                      aria-describedby={getFormFieldDescribedBy(titleId, {
                        hasError: Boolean(titleErr),
                      })}
                      maxLength={ADMIN_RECIPE_LIMITS.stepTitleMax}
                      placeholder="Vd: Ninh xương lấy nước dùng..."
                      onChange={(event) =>
                        updateStepField(index, { title: event.target.value })
                      }
                    />
                  </FormField>

                  <FormField
                    label="Thời lượng (giây)"
                    htmlFor={durationId}
                    error={durationErr}
                  >
                    <Input
                      id={durationId}
                      type="number"
                      min={0}
                      step={1}
                      inputMode="numeric"
                      value={step.durationSeconds}
                      invalid={Boolean(durationErr)}
                      aria-describedby={getFormFieldDescribedBy(durationId, {
                        hasError: Boolean(durationErr),
                      })}
                      placeholder="Vd: 180"
                      onChange={(event) =>
                        updateStepField(index, {
                          durationSeconds: event.target.value,
                        })
                      }
                    />
                  </FormField>
                </div>

                <div className="mt-3 grid gap-3">
                  <FormField
                    label="Hướng dẫn thực hiện"
                    htmlFor={instructionId}
                    required
                    error={instructionErr}
                  >
                    <Textarea
                      id={instructionId}
                      rows={3}
                      value={step.instruction}
                      invalid={Boolean(instructionErr)}
                      aria-describedby={getFormFieldDescribedBy(instructionId, {
                        hasError: Boolean(instructionErr),
                      })}
                      maxLength={ADMIN_RECIPE_LIMITS.stepInstructionMax}
                      placeholder="Mô tả rõ thao tác, nhiệt độ, dấu hiệu nhận biết đạt yêu cầu..."
                      onChange={(event) =>
                        updateStepField(index, {
                          instruction: event.target.value,
                        })
                      }
                    />
                  </FormField>

                  <FormField
                    label="Mẹo thực hiện (tùy chọn)"
                    htmlFor={tipId}
                    error={tipErr}
                  >
                    <Input
                      id={tipId}
                      value={step.tip}
                      invalid={Boolean(tipErr)}
                      aria-describedby={getFormFieldDescribedBy(tipId, {
                        hasError: Boolean(tipErr),
                      })}
                      maxLength={ADMIN_RECIPE_LIMITS.stepTipMax}
                      placeholder="Lưu ý giúp món ngon hơn hoặc tránh lỗi thường gặp..."
                      onChange={(event) =>
                        updateStepField(index, { tip: event.target.value })
                      }
                    />
                  </FormField>
                </div>
              </li>
            );
          })}
        </ol>
      )}
    </section>
  );
}
