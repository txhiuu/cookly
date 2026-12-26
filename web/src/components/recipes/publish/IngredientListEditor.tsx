"use client";

import { ArrowDown, ArrowUp, Plus, Trash2 } from "lucide-react";
import {
  useFieldArray,
  useWatch,
  type Control,
  type FieldErrors,
  type UseFormRegister,
  type UseFormSetValue,
} from "react-hook-form";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { Checkbox } from "@/components/ui/checkbox";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { FormField } from "@/components/ui/form-field";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import type { IngredientSummaryResponse } from "@/features/recipes/ingredients-api";
import {
  RECIPE_LIMITS,
  type RecipePublishFormValues,
} from "@/features/recipes/recipe-publish-schemas";
import { IngredientCatalogPicker } from "./IngredientCatalogPicker";

export interface IngredientListEditorProps {
  control: Control<RecipePublishFormValues>;
  register: UseFormRegister<RecipePublishFormValues>;
  setValue: UseFormSetValue<RecipePublishFormValues>;
  errors: FieldErrors<RecipePublishFormValues>;
  disabled?: boolean;
}

export function createEmptyIngredientRow(localId: string) {
  return {
    localId,
    ingredientId: null,
    ingredientCode: null,
    ingredientName: "",
    allowedUnits: [] as string[],
    defaultUnit: null,
    groupName: "",
    quantity: "",
    unit: "",
    preparationNote: "",
    optional: false,
  };
}

export function IngredientListEditor({
  control,
  register,
  setValue,
  errors,
  disabled = false,
}: IngredientListEditorProps) {
  const { fields, append, remove, move } = useFieldArray({
    control,
    name: "ingredients",
    keyName: "rhfKey",
  });

  const watchedIngredients = useWatch({
    control,
    name: "ingredients",
    defaultValue: [],
  });

  const arrayError =
    errors.ingredients?.message ?? errors.ingredients?.root?.message;

  const handleAdd = () => {
    if (fields.length >= RECIPE_LIMITS.ingredientsMax) {
      return;
    }
    append(createEmptyIngredientRow(`ing-${Date.now()}-${fields.length}`));
  };

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h2 className="typo-h2 text-text-primary">Nguyên liệu món ăn</h2>
          <p className="mt-1 text-sm text-text-muted">
            Chọn từ danh mục chuẩn Cookly hoặc nhập tên nguyên liệu tự do.
            Tối đa {RECIPE_LIMITS.ingredientsMax} dòng.
          </p>
        </div>

        <Button
          type="button"
          variant="outline"
          size="sm"
          disabled={disabled || fields.length >= RECIPE_LIMITS.ingredientsMax}
          leftIcon={<Plus className="h-4 w-4" />}
          onClick={handleAdd}
        >
          Thêm nguyên liệu
        </Button>
      </div>

      {arrayError && <FeedbackBanner tone="error" message={arrayError} />}

      {fields.length === 0 ? (
        <div className="rounded-[var(--radius-control)] border border-dashed border-border bg-surface-tint px-5 py-6 text-center">
          <p className="text-sm font-medium text-text-primary">
            Chưa có nguyên liệu nào.
          </p>
          <p className="mt-1 text-xs text-text-muted">
            Bạn có thể lưu bản nháp trước hoặc thêm ít nhất 1 nguyên liệu để gửi
            kiểm duyệt.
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
              Thêm nguyên liệu đầu tiên
            </Button>
          </div>
        </div>
      ) : (
        <div className="space-y-3.5">
          {fields.map((field, index) => {
            const liveRow = watchedIngredients?.[index] ?? field;
            const rowErrors = errors.ingredients?.[index];

            const unitCandidates = Array.from(
              new Set(
                [liveRow.defaultUnit, ...(liveRow.allowedUnits ?? [])].filter(
                  (u): u is string => Boolean(u && u.trim()),
                ),
              ),
            );
            const hasRestrictedCatalogUnits =
              Boolean(liveRow.ingredientId) && unitCandidates.length > 0;

            return (
              <Card key={field.rhfKey} variant="tint">
                <CardContent className="space-y-4 p-4 sm:p-5">
                  <div className="flex flex-wrap items-center justify-between gap-2 border-b border-border pb-3">
                    <span className="text-xs font-semibold uppercase tracking-wide text-text-muted tabular-nums">
                      Nguyên liệu #{index + 1}
                    </span>
                    <div className="flex items-center gap-1.5">
                      <Button
                        type="button"
                        variant="ghost"
                        size="sm"
                        disabled={disabled || index === 0}
                        aria-label={`Di chuyển nguyên liệu ${index + 1} lên`}
                        onClick={() => move(index, index - 1)}
                      >
                        <ArrowUp className="h-3.5 w-3.5" aria-hidden="true" />
                      </Button>
                      <Button
                        type="button"
                        variant="ghost"
                        size="sm"
                        disabled={disabled || index === fields.length - 1}
                        aria-label={`Di chuyển nguyên liệu ${index + 1} xuống`}
                        onClick={() => move(index, index + 1)}
                      >
                        <ArrowDown className="h-3.5 w-3.5" aria-hidden="true" />
                      </Button>
                      <Button
                        type="button"
                        variant="ghost"
                        size="sm"
                        disabled={disabled}
                        aria-label={`Xóa nguyên liệu ${index + 1}`}
                        onClick={() => remove(index)}
                        className="text-danger-ink hover:bg-danger-tint"
                      >
                        <Trash2 className="h-3.5 w-3.5" aria-hidden="true" />
                        <span className="sr-only sm:not-sr-only">Xóa</span>
                      </Button>
                    </div>
                  </div>

                  <div className="grid gap-4 md:grid-cols-12">
                    <div className="md:col-span-6">
                      <FormField
                        label="Tên nguyên liệu"
                        htmlFor={`ingredient-name-${field.localId}`}
                        required
                        error={rowErrors?.ingredientName?.message}
                      >
                        <IngredientCatalogPicker
                          inputId={`ingredient-name-${field.localId}`}
                          value={liveRow.ingredientName ?? ""}
                          selectedIngredientId={liveRow.ingredientId ?? null}
                          selectedCode={liveRow.ingredientCode ?? null}
                          disabled={disabled}
                          invalid={Boolean(rowErrors?.ingredientName)}
                          errorId={
                            rowErrors?.ingredientName
                              ? `ingredient-name-${field.localId}-error`
                              : undefined
                          }
                          onNameChange={(newName) => {
                            setValue(
                              `ingredients.${index}.ingredientName`,
                              newName,
                              { shouldDirty: true, shouldValidate: true },
                            );
                            if (liveRow.ingredientId) {
                              setValue(`ingredients.${index}.ingredientId`, null);
                              setValue(`ingredients.${index}.ingredientCode`, null);
                              setValue(`ingredients.${index}.allowedUnits`, []);
                              setValue(`ingredients.${index}.defaultUnit`, null);
                            }
                          }}
                          onSelectCatalog={(item: IngredientSummaryResponse) => {
                            setValue(
                              `ingredients.${index}.ingredientId`,
                              item.id,
                              { shouldDirty: true },
                            );
                            setValue(
                              `ingredients.${index}.ingredientCode`,
                              item.code,
                            );
                            setValue(
                              `ingredients.${index}.ingredientName`,
                              item.name,
                              { shouldDirty: true, shouldValidate: true },
                            );
                            setValue(
                              `ingredients.${index}.allowedUnits`,
                              item.allowedUnits,
                            );
                            setValue(
                              `ingredients.${index}.defaultUnit`,
                              item.defaultUnit,
                            );
                            const nextUnit =
                              item.defaultUnit ?? item.allowedUnits[0] ?? "";
                            if (nextUnit) {
                              setValue(`ingredients.${index}.unit`, nextUnit, {
                                shouldDirty: true,
                                shouldValidate: true,
                              });
                            }
                          }}
                          onClearCatalog={() => {
                            setValue(`ingredients.${index}.ingredientId`, null);
                            setValue(`ingredients.${index}.ingredientCode`, null);
                            setValue(`ingredients.${index}.allowedUnits`, []);
                            setValue(`ingredients.${index}.defaultUnit`, null);
                          }}
                        />
                      </FormField>
                    </div>

                    <div className="md:col-span-3">
                      <FormField
                        label="Định lượng"
                        htmlFor={`ingredient-qty-${field.localId}`}
                        error={rowErrors?.quantity?.message}
                      >
                        <Input
                          id={`ingredient-qty-${field.localId}`}
                          type="text"
                          inputMode="decimal"
                          placeholder="VD: 250"
                          disabled={disabled}
                          invalid={Boolean(rowErrors?.quantity)}
                          {...register(`ingredients.${index}.quantity`)}
                        />
                      </FormField>
                    </div>

                    <div className="md:col-span-3">
                      <FormField
                        label="Đơn vị"
                        htmlFor={`ingredient-unit-${field.localId}`}
                        error={rowErrors?.unit?.message}
                      >
                        {hasRestrictedCatalogUnits ? (
                          <Select
                            id={`ingredient-unit-${field.localId}`}
                            disabled={disabled}
                            invalid={Boolean(rowErrors?.unit)}
                            options={[
                              { label: "Không rõ / vừa đủ", value: "" },
                              ...unitCandidates.map((u) => ({
                                label: u,
                                value: u,
                              })),
                            ]}
                            {...register(`ingredients.${index}.unit`)}
                          />
                        ) : (
                          <Input
                            id={`ingredient-unit-${field.localId}`}
                            type="text"
                            placeholder="VD: g, ml, muỗng"
                            disabled={disabled}
                            invalid={Boolean(rowErrors?.unit)}
                            {...register(`ingredients.${index}.unit`)}
                          />
                        )}
                      </FormField>
                    </div>
                  </div>

                  <div className="grid gap-4 md:grid-cols-12 md:items-end">
                    <div className="md:col-span-4">
                      <FormField
                        label="Nhóm (tùy chọn)"
                        htmlFor={`ingredient-group-${field.localId}`}
                        error={rowErrors?.groupName?.message}
                      >
                        <Input
                          id={`ingredient-group-${field.localId}`}
                          type="text"
                          placeholder="VD: Phần nước dùng"
                          disabled={disabled}
                          invalid={Boolean(rowErrors?.groupName)}
                          {...register(`ingredients.${index}.groupName`)}
                        />
                      </FormField>
                    </div>

                    <div className="md:col-span-5">
                      <FormField
                        label="Ghi chú sơ chế (tùy chọn)"
                        htmlFor={`ingredient-prep-${field.localId}`}
                        error={rowErrors?.preparationNote?.message}
                      >
                        <Input
                          id={`ingredient-prep-${field.localId}`}
                          type="text"
                          placeholder="VD: Băm nhuyễn hoặc thái lát mỏng"
                          disabled={disabled}
                          invalid={Boolean(rowErrors?.preparationNote)}
                          {...register(`ingredients.${index}.preparationNote`)}
                        />
                      </FormField>
                    </div>

                    <div className="md:col-span-3 md:pb-2">
                      <Checkbox
                        label="Nguyên liệu tùy chọn"
                        disabled={disabled}
                        checked={Boolean(liveRow.optional)}
                        onChange={(event) => {
                          setValue(
                            `ingredients.${index}.optional`,
                            event.target.checked,
                            { shouldDirty: true },
                          );
                        }}
                      />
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
