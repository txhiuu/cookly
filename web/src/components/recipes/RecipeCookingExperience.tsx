"use client";

import {
  Check,
  CheckCircle2,
  ChevronLeft,
  ChevronRight,
  Clock,
  Lightbulb,
  RotateCcw,
  Timer,
  Utensils,
} from "lucide-react";
import Link from "next/link";
import { useState } from "react";
import { Badge } from "@/components/ui/badge";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { Checkbox } from "@/components/ui/checkbox";
import { CloudinaryImage } from "@/components/ui/cloudinary-image";
import { EmptyState } from "@/components/ui/empty-state";
import { Heading, Text } from "@/components/ui/typography";
import {
  buildRecipeCookingModeHref,
  formatIngredientMeasurement,
  formatNumericMetric,
  formatStepDuration,
  getStepImages,
  groupIngredientsPreservingOrder,
  hasRenderableNutrition,
} from "@/features/recipes/recipe-detail-helpers";
import type { PublicRecipeDetail } from "@/features/recipes/types";
import { cn } from "@/lib/cn";

export interface RecipeCookingExperienceProps {
  recipe: PublicRecipeDetail;
}

export function RecipeCookingExperience({
  recipe,
}: RecipeCookingExperienceProps) {
  const [checkedIngredientIds, setCheckedIngredientIds] = useState<string[]>(
    [],
  );
  const [activeStepIndex, setActiveStepIndex] = useState<number>(0);
  const [completedStepIds, setCompletedStepIds] = useState<string[]>([]);

  const checkedSet = new Set(checkedIngredientIds);
  const completedSet = new Set(completedStepIds);

  const ingredientGroups = groupIngredientsPreservingOrder(recipe.ingredients);
  const totalIngredients = recipe.ingredients.length;
  const checkedCount = checkedIngredientIds.filter((id) =>
    recipe.ingredients.some((item) => item.id === id),
  ).length;

  const steps = recipe.cookingSteps;
  const totalSteps = steps.length;
  const safeActiveIndex =
    totalSteps > 0 ? Math.min(Math.max(activeStepIndex, 0), totalSteps - 1) : 0;
  const activeStep = totalSteps > 0 ? steps[safeActiveIndex] : null;
  const completedStepsCount = completedStepIds.filter((id) =>
    steps.some((step) => step.id === id),
  ).length;
  const progressPercent =
    totalSteps > 0 ? Math.round((completedStepsCount / totalSteps) * 100) : 0;

  const showNutrition = hasRenderableNutrition(recipe.nutrition);
  const hasDescription = Boolean(recipe.description?.trim());

  const nutritionRows = showNutrition
    ? [
        {
          label: "Năng lượng",
          value: formatNumericMetric(recipe.nutrition?.calories),
          unit: "kcal",
        },
        {
          label: "Chất đạm (Protein)",
          value: formatNumericMetric(recipe.nutrition?.proteinG),
          unit: "g",
        },
        {
          label: "Tinh bột (Carbs)",
          value: formatNumericMetric(recipe.nutrition?.carbsG),
          unit: "g",
        },
        {
          label: "Chất béo (Fat)",
          value: formatNumericMetric(recipe.nutrition?.fatG),
          unit: "g",
        },
        {
          label: "Chất xơ (Fiber)",
          value: formatNumericMetric(recipe.nutrition?.fiberG),
          unit: "g",
        },
        {
          label: "Đường (Sugar)",
          value: formatNumericMetric(recipe.nutrition?.sugarG),
          unit: "g",
        },
        {
          label: "Natri (Sodium)",
          value: formatNumericMetric(recipe.nutrition?.sodiumMg),
          unit: "mg",
        },
      ]
    : [];

  const toggleIngredient = (id: string) => {
    setCheckedIngredientIds((prev) =>
      prev.includes(id) ? prev.filter((item) => item !== id) : [...prev, id],
    );
  };

  const resetIngredients = () => {
    setCheckedIngredientIds([]);
  };

  const toggleStepCompleted = (stepId: string) => {
    setCompletedStepIds((prev) =>
      prev.includes(stepId)
        ? prev.filter((item) => item !== stepId)
        : [...prev, stepId],
    );
  };

  const resetCookingProgress = () => {
    setActiveStepIndex(0);
    setCompletedStepIds([]);
  };

  return (
    <div className="grid gap-8 lg:grid-cols-12 lg:items-start">
      {/* Left Sticky Column: Ingredients Checklist + Optional Nutrition */}
      <aside
        aria-label="Nguyên liệu và dinh dưỡng"
        className="space-y-6 lg:sticky lg:top-24 lg:col-span-4"
      >
        <section aria-labelledby="recipe-ingredients-heading">
          <Card variant="surface" className="overflow-hidden shadow-soft">
            <div className="border-b border-border bg-surface-tint px-5 py-4 sm:px-6">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="flex items-center gap-2">
                  <Utensils
                    className="h-4.5 w-4.5 text-sage-ink"
                    aria-hidden="true"
                  />
                  <Heading
                    as="h2"
                    variant="h2"
                    id="recipe-ingredients-heading"
                    className="scroll-mt-24"
                  >
                    Nguyên liệu
                  </Heading>
                </div>

                {totalIngredients > 0 && (
                  <Badge
                    variant={
                      checkedCount === totalIngredients && checkedCount > 0
                        ? "sage"
                        : "neutral"
                    }
                    tabularNums
                  >
                    Đã chuẩn bị {checkedCount}/{totalIngredients}
                  </Badge>
                )}
              </div>

              <div className="mt-2 flex flex-wrap items-center justify-between gap-2">
                <p className="text-xs text-text-muted tabular-nums">
                  Khẩu phần gốc: {recipe.servings} phần
                </p>
                {checkedCount > 0 && (
                  <button
                    type="button"
                    onClick={resetIngredients}
                    className="inline-flex min-h-8 items-center gap-1 rounded-[var(--radius-control)] px-2 text-xs font-semibold text-terracotta-ink transition-colors hover:bg-terracotta-tint cursor-pointer"
                  >
                    <RotateCcw className="h-3.5 w-3.5" aria-hidden="true" />
                    <span>Bỏ chọn tất cả</span>
                  </button>
                )}
              </div>
            </div>

            <CardContent className="p-5 sm:p-6">
              {totalIngredients === 0 ? (
                <p className="text-sm text-text-muted">
                  Công thức này chưa liệt kê nguyên liệu chi tiết.
                </p>
              ) : (
                <div className="space-y-6">
                  {ingredientGroups.map((group, groupIdx) => (
                    <div
                      key={group.groupName ?? `ungrouped-${groupIdx}`}
                      className="space-y-2.5"
                    >
                      {group.groupName && (
                        <h3 className="typo-section border-b border-border pb-1.5 text-sage-ink">
                          {group.groupName}
                        </h3>
                      )}

                      <ul className="space-y-2">
                        {group.items.map((item) => {
                          const isChecked = checkedSet.has(item.id);
                          const measurement = formatIngredientMeasurement(
                            item.quantity,
                            item.unit,
                          );

                          return (
                            <li key={item.id}>
                              <label
                                htmlFor={`ingredient-check-${item.id}`}
                                className={cn(
                                  "flex min-h-11 w-full cursor-pointer items-start justify-between gap-3 rounded-[var(--radius-control)] border px-3 py-2.5 transition-colors select-none",
                                  isChecked
                                    ? "border-sage/45 bg-sage-tint/45"
                                    : "border-border/80 bg-surface hover:border-sage/50 hover:bg-surface-tint",
                                )}
                              >
                                <span className="flex min-w-0 flex-1 items-start gap-3">
                                  <span className="pt-0.5">
                                    <Checkbox
                                      id={`ingredient-check-${item.id}`}
                                      checked={isChecked}
                                      onChange={() => toggleIngredient(item.id)}
                                      aria-label={`Đánh dấu nguyên liệu ${item.ingredientName}`}
                                    />
                                  </span>

                                  <span className="flex min-w-0 flex-col gap-0.5">
                                    <span
                                      className={cn(
                                        "text-sm font-medium leading-snug transition-colors",
                                        isChecked
                                          ? "text-text-muted line-through"
                                          : "text-text-primary",
                                      )}
                                    >
                                      {item.ingredientName}
                                    </span>
                                    {(item.preparationNote || item.optional) && (
                                      <span className="flex flex-wrap items-center gap-1.5 text-xs text-text-muted">
                                        {item.preparationNote && (
                                          <span>{item.preparationNote}</span>
                                        )}
                                        {item.optional && (
                                          <Badge
                                            variant="outline"
                                            className="px-2 py-0.5 text-[11px]"
                                          >
                                            Tùy chọn
                                          </Badge>
                                        )}
                                      </span>
                                    )}
                                  </span>
                                </span>

                                {measurement && (
                                  <span className="shrink-0 pt-0.5 text-right text-sm font-semibold text-text-primary tabular-nums">
                                    {measurement}
                                  </span>
                                )}
                              </label>
                            </li>
                          );
                        })}
                      </ul>
                    </div>
                  ))}
                </div>
              )}

              <p className="mt-5 border-t border-border pt-3.5 text-xs leading-relaxed text-text-muted">
                Đánh dấu tạm thời ngay trên trình duyệt để tiện đối chiếu khi sơ
                chế nguyên liệu (không lưu vào tài khoản hay danh sách đi chợ).
              </p>
            </CardContent>
          </Card>
        </section>

        {showNutrition && nutritionRows.length > 0 && (
          <section aria-labelledby="recipe-nutrition-heading">
            <Card variant="surface" className="overflow-hidden shadow-soft">
              <div className="border-b border-border bg-surface-tint px-5 py-4 sm:px-6">
                <Heading as="h2" variant="h2" id="recipe-nutrition-heading" className="scroll-mt-24">
                  Thông tin dinh dưỡng
                </Heading>
                <p className="mt-1 text-xs text-text-muted">
                  {recipe.nutrition?.servingUnit?.trim()
                    ? `Định lượng tham chiếu: ${recipe.nutrition.servingUnit.trim()}`
                    : "Giá trị tham khảo theo dữ liệu công thức"}
                </p>
              </div>

              <CardContent className="p-5 sm:p-6">
                <dl className="divide-y divide-border text-sm tabular-nums">
                  {nutritionRows.map((row) => (
                    <div
                      key={row.label}
                      className="flex items-center justify-between gap-4 py-2.5 first:pt-0 last:pb-0"
                    >
                      <dt className="text-text-muted">{row.label}</dt>
                      {row.value !== null ? (
                        <dd className="font-semibold text-text-primary">
                          {row.value} {row.unit}
                        </dd>
                      ) : (
                        <dd className="text-xs text-text-muted">
                          Chưa có dữ liệu
                        </dd>
                      )}
                    </div>
                  ))}
                </dl>
              </CardContent>
            </Card>
          </section>
        )}
      </aside>

      {/* Right Column: Recipe Story + Cooking Step Experience */}
      <div className="space-y-6 lg:col-span-8">
        {hasDescription && (
          <section aria-labelledby="recipe-story-heading">
            <Card variant="surface" className="shadow-soft">
              <CardContent className="p-5 sm:p-7">
                <p className="typo-section text-sage-ink">
                  Câu chuyện &amp; Ghi chú món ăn
                </p>
                <Heading
                  as="h2"
                  variant="h2"
                  id="recipe-story-heading"
                  className="mt-1.5"
                >
                  Cảm hứng từ gian bếp
                </Heading>
                <Text
                  variant="body"
                  className="mt-3 whitespace-pre-line leading-relaxed text-text-primary"
                >
                  {recipe.description}
                </Text>
              </CardContent>
            </Card>
          </section>
        )}

        <section
          aria-labelledby="recipe-steps-heading"
          className="space-y-5"
        >
          <Card variant="surface" className="shadow-soft">
            <CardContent className="space-y-4 p-5 sm:p-6">
              <div className="flex flex-wrap items-center justify-between gap-3">
                <div>
                  <p className="typo-section text-terracotta-ink">
                    Trợ lý vào bếp
                  </p>
                  <Heading
                    as="h2"
                    variant="h2"
                    id="recipe-steps-heading"
                    className="mt-1 scroll-mt-24"
                  >
                    Các bước thực hiện
                  </Heading>
                </div>

                {totalSteps > 0 && (
                  <div className="flex flex-wrap items-center gap-2">
                    {buildRecipeCookingModeHref(recipe.slug) && (
                      <Link
                        href={buildRecipeCookingModeHref(recipe.slug)!}
                        className={buttonVariants({
                          variant: "primary",
                          size: "sm",
                          className: "min-h-11",
                        })}
                      >
                        <Timer className="h-3.5 w-3.5" aria-hidden="true" />
                        <span>Mở chế độ nấu tập trung</span>
                      </Link>
                    )}
                    <Badge variant="sage" tabularNums>
                      Bước {activeStep?.stepNumber ?? 1} / {totalSteps}
                    </Badge>
                    <Badge variant="neutral" tabularNums>
                      Hoàn thành {completedStepsCount}/{totalSteps}
                    </Badge>
                    {(completedStepsCount > 0 || safeActiveIndex > 0) && (
                      <Button
                        type="button"
                        variant="ghost"
                        size="sm"
                        leftIcon={<RotateCcw className="h-3.5 w-3.5" />}
                        onClick={resetCookingProgress}
                      >
                        Đặt lại tiến độ
                      </Button>
                    )}
                  </div>
                )}
              </div>

              {totalSteps > 0 && (
                <div className="space-y-1.5">
                  <div
                    role="progressbar"
                    aria-label="Tiến độ các bước thực hiện"
                    aria-valuemin={0}
                    aria-valuemax={totalSteps}
                    aria-valuenow={completedStepsCount}
                    className="h-2.5 w-full overflow-hidden rounded-full bg-border"
                  >
                    <div
                      className="h-full rounded-full bg-action-primary transition-all duration-200"
                      style={{ width: `${progressPercent}%` }}
                    />
                  </div>
                  <p className="text-xs text-text-muted tabular-nums">
                    Tiến độ tạm thời trong phiên hiện tại: {progressPercent}% (
                    {completedStepsCount}/{totalSteps} bước)
                  </p>
                </div>
              )}
            </CardContent>
          </Card>

          {totalSteps === 0 || !activeStep ? (
            <EmptyState
              title="Chưa có hướng dẫn từng bước"
              description="Công thức này hiện chưa có danh sách các bước thực hiện chi tiết."
            />
          ) : (
            <>
              {/* Active Step Focus Card */}
              <section
                aria-label={`Bước nấu đang tập trung: Bước ${activeStep.stepNumber}`}
                className="rounded-[var(--radius-panel)] border-2 border-terracotta/55 bg-surface-tint p-5 shadow-soft sm:p-7"
              >
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <span className="inline-flex items-center gap-2 rounded-full bg-terracotta-tint px-3 py-1 text-xs font-semibold text-terracotta-ink tabular-nums">
                    Bước {activeStep.stepNumber} / {totalSteps}
                  </span>

                  {formatStepDuration(activeStep.durationSeconds) && (
                    <Badge variant="butter" tabularNums>
                      <Clock className="h-3.5 w-3.5" aria-hidden="true" />
                      <span>
                        Thời lượng bước:{" "}
                        {formatStepDuration(activeStep.durationSeconds)}
                      </span>
                    </Badge>
                  )}
                </div>

                {activeStep.title && (
                  <Heading as="h3" variant="h2" className="mt-3">
                    {activeStep.title}
                  </Heading>
                )}

                <p className="mt-3 whitespace-pre-line text-base leading-relaxed text-text-primary sm:text-lg sm:leading-relaxed">
                  {activeStep.instruction}
                </p>

                {activeStep.tip?.trim() && (
                  <div className="mt-4 flex items-start gap-3 rounded-[var(--radius-control)] border border-butter/70 bg-butter-tint px-4 py-3 text-sm text-on-butter">
                    <Lightbulb
                      className="mt-0.5 h-4 w-4 shrink-0 text-terracotta-ink"
                      aria-hidden="true"
                    />
                    <p className="whitespace-pre-line leading-relaxed">
                      <span className="font-semibold">Mẹo đầu bếp: </span>
                      {activeStep.tip}
                    </p>
                  </div>
                )}

                {(() => {
                  const activeStepImages = getStepImages(
                    activeStep,
                    recipe.images,
                  );
                  if (activeStepImages.length === 0) {
                    return null;
                  }
                  return (
                    <div className="mt-5 grid gap-3 sm:grid-cols-2">
                      {activeStepImages.map((img, imgIdx) => (
                        <CloudinaryImage
                          key={img.id}
                          src={img.imageUrl}
                          alt={
                            img.altText?.trim() ||
                            `${recipe.title} — Bước ${activeStep.stepNumber} (Ảnh ${imgIdx + 1})`
                          }
                          aspectRatio="16/9"
                          sizes="(max-width: 768px) 100vw, 480px"
                          fallbackLabel={`Bước ${activeStep.stepNumber}`}
                        />
                      ))}
                    </div>
                  );
                })()}

                <div className="mt-6 flex flex-wrap items-center justify-between gap-3 border-t border-border pt-4">
                  <Button
                    type="button"
                    variant="outline"
                    size="md"
                    disabled={safeActiveIndex === 0}
                    leftIcon={<ChevronLeft className="h-4 w-4" />}
                    onClick={() =>
                      setActiveStepIndex((prev) => Math.max(0, prev - 1))
                    }
                  >
                    Bước trước
                  </Button>

                  <Button
                    type="button"
                    variant={
                      completedSet.has(activeStep.id) ? "primary" : "outline"
                    }
                    size="md"
                    aria-pressed={completedSet.has(activeStep.id)}
                    leftIcon={<Check className="h-4 w-4" />}
                    onClick={() => toggleStepCompleted(activeStep.id)}
                  >
                    {completedSet.has(activeStep.id)
                      ? `Đã xong bước ${activeStep.stepNumber}`
                      : `Đánh dấu xong bước ${activeStep.stepNumber}`}
                  </Button>

                  <Button
                    type="button"
                    variant="secondary"
                    size="md"
                    disabled={safeActiveIndex >= totalSteps - 1}
                    rightIcon={<ChevronRight className="h-4 w-4" />}
                    onClick={() =>
                      setActiveStepIndex((prev) =>
                        Math.min(totalSteps - 1, prev + 1),
                      )
                    }
                  >
                    Bước tiếp theo
                  </Button>
                </div>
              </section>

              {/* Full Sequential Steps List */}
              <ol
                aria-label="Danh sách đầy đủ các bước nấu"
                className="space-y-4"
              >
                {steps.map((step, index) => {
                  const isActive = index === safeActiveIndex;
                  const isDone = completedSet.has(step.id);
                  const stepDuration = formatStepDuration(step.durationSeconds);
                  const stepImages = getStepImages(step, recipe.images);

                  return (
                    <li
                      key={step.id}
                      aria-current={isActive ? "step" : undefined}
                      className={cn(
                        "rounded-[var(--radius-card)] border bg-surface p-5 transition-colors sm:p-6",
                        isActive
                          ? "border-terracotta shadow-soft"
                          : isDone
                            ? "border-sage/55 bg-sage-tint/25"
                            : "border-border",
                      )}
                    >
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <div className="flex flex-wrap items-center gap-2">
                          <button
                            type="button"
                            onClick={() => setActiveStepIndex(index)}
                            className={cn(
                              "inline-flex min-h-9 cursor-pointer items-center gap-2 rounded-full px-3 py-1 text-xs font-semibold transition-colors tabular-nums",
                              isActive
                                ? "bg-action-secondary text-on-action-secondary"
                                : "bg-surface-tint text-text-primary hover:bg-butter-tint",
                            )}
                          >
                            <span>Bước {step.stepNumber}</span>
                            {isActive && <span>• Đang xem</span>}
                          </button>

                          {stepDuration && (
                            <Badge variant="butter" tabularNums>
                              <Clock
                                className="h-3.5 w-3.5"
                                aria-hidden="true"
                              />
                              <span>{stepDuration}</span>
                            </Badge>
                          )}
                        </div>

                        <button
                          type="button"
                          aria-pressed={isDone}
                          onClick={() => toggleStepCompleted(step.id)}
                          className={cn(
                            "inline-flex min-h-9 cursor-pointer items-center gap-1.5 rounded-[var(--radius-control)] border px-3 py-1.5 text-xs font-semibold transition-colors",
                            isDone
                              ? "border-sage-hover/40 bg-action-primary text-on-action-primary"
                              : "border-border bg-surface text-text-primary hover:bg-surface-tint",
                          )}
                        >
                          <CheckCircle2
                            className="h-3.5 w-3.5"
                            aria-hidden="true"
                          />
                          <span>
                            {isDone
                              ? `Đã xong bước ${step.stepNumber}`
                              : `Hoàn thành bước ${step.stepNumber}`}
                          </span>
                        </button>
                      </div>

                      {step.title && (
                        <h3 className="mt-3 font-sans text-base font-semibold text-text-primary sm:text-lg">
                          {step.title}
                        </h3>
                      )}

                      <p className="mt-2 whitespace-pre-line text-base leading-relaxed text-text-primary">
                        {step.instruction}
                      </p>

                      {step.tip?.trim() && (
                        <div className="mt-3.5 flex items-start gap-2.5 rounded-[var(--radius-control)] border border-butter/60 bg-butter-tint px-3.5 py-2.5 text-xs leading-relaxed text-on-butter sm:text-sm">
                          <Lightbulb
                            className="mt-0.5 h-4 w-4 shrink-0 text-terracotta-ink"
                            aria-hidden="true"
                          />
                          <p className="whitespace-pre-line">
                            <span className="font-semibold">Mẹo: </span>
                            {step.tip}
                          </p>
                        </div>
                      )}

                      {stepImages.length > 0 && (
                        <div className="mt-4 grid gap-3 sm:grid-cols-2">
                          {stepImages.map((img, imgIdx) => (
                            <CloudinaryImage
                              key={img.id}
                              src={img.imageUrl}
                              alt={
                                img.altText?.trim() ||
                                `${recipe.title} — Hình bước ${step.stepNumber} (${imgIdx + 1})`
                              }
                              aspectRatio="16/9"
                              sizes="(max-width: 768px) 100vw, 420px"
                              fallbackLabel={`Ảnh minh họa bước ${step.stepNumber}`}
                            />
                          ))}
                        </div>
                      )}
                    </li>
                  );
                })}
              </ol>

              <p className="text-xs text-text-muted">
                Tiến độ các bước và danh sách nguyên liệu chỉ lưu tạm trong bộ
                nhớ phiên hiện tại của trình duyệt.
              </p>
            </>
          )}
        </section>
      </div>
    </div>
  );
}
