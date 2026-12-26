"use client";

import { ChevronDown, ChevronUp, Plus, Tag, X } from "lucide-react";
import { useState } from "react";
import {
  useWatch,
  type Control,
  type FieldErrors,
  type UseFormRegister,
  type UseFormSetValue,
} from "react-hook-form";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { FormField } from "@/components/ui/form-field";
import { Input } from "@/components/ui/input";
import {
  containsHtmlMarkup,
  generateTagSlugPreview,
  RECIPE_LIMITS,
  type RecipePublishFormValues,
} from "@/features/recipes/recipe-publish-schemas";

export interface TagsAndNutritionSectionProps {
  control: Control<RecipePublishFormValues>;
  register: UseFormRegister<RecipePublishFormValues>;
  setValue: UseFormSetValue<RecipePublishFormValues>;
  errors: FieldErrors<RecipePublishFormValues>;
  disabled?: boolean;
}

export function TagsAndNutritionSection({
  control,
  register,
  setValue,
  errors,
  disabled = false,
}: TagsAndNutritionSectionProps) {
  const [tagInput, setTagInput] = useState("");
  const [tagError, setTagError] = useState<string | null>(null);
  const [nutritionOpen, setNutritionOpen] = useState(false);

  const tags = useWatch({ control, name: "tags", defaultValue: [] }) ?? [];

  const handleAddTag = () => {
    const collapsed = tagInput.trim().replace(/\s+/g, " ");
    if (!collapsed) {
      setTagError("Vui lòng nhập nội dung thẻ trước khi thêm.");
      return;
    }
    if (collapsed.length > RECIPE_LIMITS.tagNameMax) {
      setTagError(`Mỗi thẻ tối đa ${RECIPE_LIMITS.tagNameMax} ký tự.`);
      return;
    }
    if (containsHtmlMarkup(collapsed)) {
      setTagError("Thẻ không được chứa thẻ HTML.");
      return;
    }
    if (tags.length >= RECIPE_LIMITS.tagsMax) {
      setTagError(`Mỗi công thức tối đa ${RECIPE_LIMITS.tagsMax} thẻ.`);
      return;
    }

    const lower = collapsed.toLowerCase();
    const slug = generateTagSlugPreview(collapsed);
    if (!slug) {
      setTagError("Thẻ cần chứa ít nhất một chữ cái hoặc chữ số hợp lệ.");
      return;
    }

    for (const existing of tags) {
      if (existing.toLowerCase() === lower) {
        setTagError("Thẻ này đã tồn tại trong danh sách.");
        return;
      }
      if (generateTagSlugPreview(existing) === slug) {
        setTagError(
          `Thẻ "${collapsed}" trùng slug với thẻ "${existing}" đã thêm.`,
        );
        return;
      }
    }

    setTagError(null);
    setValue("tags", [...tags, collapsed], {
      shouldDirty: true,
      shouldValidate: true,
    });
    setTagInput("");
  };

  const handleRemoveTag = (indexToRemove: number) => {
    setTagError(null);
    setValue(
      "tags",
      tags.filter((_, idx) => idx !== indexToRemove),
      { shouldDirty: true, shouldValidate: true },
    );
  };

  const schemaTagError = errors.tags?.message;
  const nutritionErrors = errors.nutrition;

  return (
    <div className="space-y-6">
      {/* Tags */}
      <Card variant="tint">
        <CardContent className="space-y-4 p-4 sm:p-5">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div>
              <h2 className="typo-h3 text-text-primary">Thẻ phân loại (Tags)</h2>
              <p className="mt-0.5 text-xs text-text-muted">
                Tối đa {RECIPE_LIMITS.tagsMax} thẻ, hỗ trợ tìm kiếm và phân nhóm
                công thức (ví dụ: món sáng, phở bò, thanh đạm).
              </p>
            </div>
            <Badge variant="outline" tabularNums>
              {tags.length}/{RECIPE_LIMITS.tagsMax} thẻ
            </Badge>
          </div>

          {(tagError || schemaTagError) && (
            <FeedbackBanner
              tone="error"
              message={(tagError ?? schemaTagError) || "Thẻ chưa hợp lệ."}
            />
          )}

          <div className="flex flex-col gap-2.5 sm:flex-row sm:items-center">
            <div className="min-w-0 flex-1">
              <Input
                id="recipe-tag-input"
                type="text"
                aria-label="Nhập thẻ phân loại mới"
                value={tagInput}
                disabled={disabled || tags.length >= RECIPE_LIMITS.tagsMax}
                placeholder="Nhập thẻ và nhấn Thêm thẻ (tối đa 60 ký tự)"
                leftIcon={<Tag className="h-4 w-4" />}
                onChange={(event) => {
                  setTagInput(event.target.value);
                  if (tagError) setTagError(null);
                }}
                onKeyDown={(event) => {
                  if (event.key === "Enter") {
                    event.preventDefault();
                    handleAddTag();
                  }
                }}
              />
            </div>
            <Button
              type="button"
              variant="outline"
              size="md"
              disabled={disabled || tags.length >= RECIPE_LIMITS.tagsMax}
              leftIcon={<Plus className="h-4 w-4" />}
              onClick={handleAddTag}
            >
              Thêm thẻ
            </Button>
          </div>

          {tags.length > 0 && (
            <ul className="flex flex-wrap gap-2" aria-label="Danh sách thẻ đã chọn">
              {tags.map((tag, index) => (
                <li key={tag.toLowerCase()}>
                  <span className="inline-flex items-center gap-1.5 rounded-full border border-sage/35 bg-sage-tint px-3 py-1 text-xs font-semibold text-sage-ink">
                    <span>#{tag}</span>
                    <button
                      type="button"
                      disabled={disabled}
                      aria-label={`Xóa thẻ ${tag}`}
                      onClick={() => handleRemoveTag(index)}
                      className="inline-flex h-4 w-4 items-center justify-center rounded-full hover:bg-sage/25 focus-visible:outline-2 focus-visible:outline-terracotta"
                    >
                      <X className="h-3 w-3" aria-hidden="true" />
                    </button>
                  </span>
                </li>
              ))}
            </ul>
          )}
        </CardContent>
      </Card>

      {/* Optional Nutrition */}
      <Card variant="tint">
        <CardContent className="p-4 sm:p-5">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div>
              <h2 className="typo-h3 text-text-primary">
                Thông tin dinh dưỡng (tùy chọn)
              </h2>
              <p className="mt-0.5 text-xs text-text-muted">
                Bổ sung giá trị dinh dưỡng ước tính trên mỗi khẩu phần nếu có.
              </p>
            </div>
            <Button
              type="button"
              variant="ghost"
              size="sm"
              aria-expanded={nutritionOpen}
              onClick={() => setNutritionOpen((prev) => !prev)}
              rightIcon={
                nutritionOpen ? (
                  <ChevronUp className="h-4 w-4" />
                ) : (
                  <ChevronDown className="h-4 w-4" />
                )
              }
            >
              {nutritionOpen ? "Thu gọn" : "Mở rộng"}
            </Button>
          </div>

          {nutritionOpen && (
            <div className="mt-4 grid gap-4 border-t border-border pt-4 sm:grid-cols-2 lg:grid-cols-4">
              <FormField
                label="Năng lượng (kcal)"
                htmlFor="nutrition-calories"
                error={nutritionErrors?.calories?.message}
              >
                <Input
                  id="nutrition-calories"
                  type="text"
                  inputMode="numeric"
                  placeholder="VD: 450"
                  disabled={disabled}
                  invalid={Boolean(nutritionErrors?.calories)}
                  {...register("nutrition.calories")}
                />
              </FormField>

              <FormField
                label="Đơn vị khẩu phần"
                htmlFor="nutrition-serving-unit"
                error={nutritionErrors?.servingUnit?.message}
              >
                <Input
                  id="nutrition-serving-unit"
                  type="text"
                  placeholder="VD: 1 tô"
                  disabled={disabled}
                  invalid={Boolean(nutritionErrors?.servingUnit)}
                  {...register("nutrition.servingUnit")}
                />
              </FormField>

              <FormField
                label="Chất đạm (g)"
                htmlFor="nutrition-protein"
                error={nutritionErrors?.proteinG?.message}
              >
                <Input
                  id="nutrition-protein"
                  type="text"
                  inputMode="decimal"
                  placeholder="VD: 28.5"
                  disabled={disabled}
                  invalid={Boolean(nutritionErrors?.proteinG)}
                  {...register("nutrition.proteinG")}
                />
              </FormField>

              <FormField
                label="Tinh bột (g)"
                htmlFor="nutrition-carbs"
                error={nutritionErrors?.carbsG?.message}
              >
                <Input
                  id="nutrition-carbs"
                  type="text"
                  inputMode="decimal"
                  placeholder="VD: 54.0"
                  disabled={disabled}
                  invalid={Boolean(nutritionErrors?.carbsG)}
                  {...register("nutrition.carbsG")}
                />
              </FormField>

              <FormField
                label="Chất béo (g)"
                htmlFor="nutrition-fat"
                error={nutritionErrors?.fatG?.message}
              >
                <Input
                  id="nutrition-fat"
                  type="text"
                  inputMode="decimal"
                  placeholder="VD: 12.2"
                  disabled={disabled}
                  invalid={Boolean(nutritionErrors?.fatG)}
                  {...register("nutrition.fatG")}
                />
              </FormField>

              <FormField
                label="Chất xơ (g)"
                htmlFor="nutrition-fiber"
                error={nutritionErrors?.fiberG?.message}
              >
                <Input
                  id="nutrition-fiber"
                  type="text"
                  inputMode="decimal"
                  placeholder="VD: 4.5"
                  disabled={disabled}
                  invalid={Boolean(nutritionErrors?.fiberG)}
                  {...register("nutrition.fiberG")}
                />
              </FormField>

              <FormField
                label="Đường (g)"
                htmlFor="nutrition-sugar"
                error={nutritionErrors?.sugarG?.message}
              >
                <Input
                  id="nutrition-sugar"
                  type="text"
                  inputMode="decimal"
                  placeholder="VD: 5.0"
                  disabled={disabled}
                  invalid={Boolean(nutritionErrors?.sugarG)}
                  {...register("nutrition.sugarG")}
                />
              </FormField>

              <FormField
                label="Natri (mg)"
                htmlFor="nutrition-sodium"
                error={nutritionErrors?.sodiumMg?.message}
              >
                <Input
                  id="nutrition-sodium"
                  type="text"
                  inputMode="decimal"
                  placeholder="VD: 720"
                  disabled={disabled}
                  invalid={Boolean(nutritionErrors?.sodiumMg)}
                  {...register("nutrition.sodiumMg")}
                />
              </FormField>
            </div>
          )}
        </CardContent>
      </Card>
    </div>
  );
}
