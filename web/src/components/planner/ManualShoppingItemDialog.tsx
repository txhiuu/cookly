"use client";

import { Plus, Save } from "lucide-react";
import { useId, useState, type FormEvent, type RefObject } from "react";
import { Button } from "@/components/ui/button";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { FormField } from "@/components/ui/form-field";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import {
  INGREDIENT_GROUP_OPTIONS,
  PLANNER_LIMITS,
} from "@/features/planner/planner-formatters";
import type { ShoppingListItemResponse } from "@/features/planner/types";
import {
  useAddManualShoppingItemMutation,
  useUpdateShoppingItemMutation,
} from "@/features/planner/use-planner-query";
import { getUserFriendlyErrorMessage } from "@/lib/errors";
import { validatePlainTextInput } from "@/lib/text-validation";
import { PlannerModal } from "./PlannerModal";

const UNIT_SUGGESTIONS = [
  "g",
  "kg",
  "mg",
  "lạng",
  "ml",
  "l",
  "quả",
  "củ",
  "nhánh",
  "bó",
  "cuộn",
  "gói",
  "hộp",
] as const;

export interface ManualShoppingItemDialogProps {
  isOpen: boolean;
  listId: string;
  editingItem?: ShoppingListItemResponse | null;
  returnFocusRef?: RefObject<HTMLElement | null>;
  onClose: () => void;
  onSaved: (message: string) => void;
}

export function ManualShoppingItemDialog({
  isOpen,
  listId,
  editingItem = null,
  returnFocusRef,
  onClose,
  onSaved,
}: ManualShoppingItemDialogProps) {
  const isEditing = Boolean(editingItem);

  const [ingredientName, setIngredientName] = useState(
    editingItem?.ingredientName ?? "",
  );
  const [quantityText, setQuantityText] = useState(
    editingItem?.quantity !== null && editingItem?.quantity !== undefined
      ? String(editingItem.quantity)
      : "",
  );
  const [unit, setUnit] = useState(editingItem?.unit ?? "");
  const [ingredientGroup, setIngredientGroup] = useState(
    editingItem?.ingredientGroup ?? "OTHER",
  );
  const [fieldError, setFieldError] = useState<string | null>(null);
  const [submitError, setSubmitError] = useState<string | null>(null);

  const nameInputId = useId();
  const qtyInputId = useId();
  const unitInputId = useId();
  const unitDatalistId = useId();
  const groupSelectId = useId();

  const addMutation = useAddManualShoppingItemMutation(listId);
  const updateMutation = useUpdateShoppingItemMutation(listId);
  const isSubmitting = addMutation.isPending || updateMutation.isPending;

  const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (isSubmitting) {
      return;
    }
    setFieldError(null);
    setSubmitError(null);

    const nameErr = validatePlainTextInput(ingredientName, {
      fieldLabel: "Tên mục nguyên liệu",
      required: true,
      maxLength: PLANNER_LIMITS.itemNameMax,
    });
    if (nameErr) {
      setFieldError(nameErr);
      return;
    }

    const trimmedQty = quantityText.trim();
    let parsedQuantity: number | null = null;
    if (trimmedQty !== "") {
      parsedQuantity = Number(trimmedQty);
      if (
        !Number.isFinite(parsedQuantity) ||
        parsedQuantity <= 0 ||
        parsedQuantity > PLANNER_LIMITS.itemQuantityMax
      ) {
        setFieldError(
          "Số lượng phải lớn hơn 0 (hoặc để trống nếu chưa rõ định lượng).",
        );
        return;
      }
    }

    const unitErr = validatePlainTextInput(unit, {
      fieldLabel: "Đơn vị",
      required: false,
      maxLength: PLANNER_LIMITS.itemUnitMax,
    });
    if (unitErr) {
      setFieldError(unitErr);
      return;
    }

    try {
      if (isEditing && editingItem) {
        const hadQty = editingItem.quantity !== null;
        const hadUnit = Boolean(editingItem.unit);
        const trimmedUnit = unit.trim();
        const saved = await updateMutation.mutateAsync({
          itemId: editingItem.id,
          payload: {
            ingredientName: ingredientName.trim(),
            ingredientGroup,
            quantity: parsedQuantity,
            unit: trimmedUnit || null,
            clearQuantity: hadQty && parsedQuantity === null,
            clearUnit: hadUnit && !trimmedUnit,
          },
        });
        onSaved(`Đã cập nhật mục thủ công "${saved.ingredientName}".`);
      } else {
        const saved = await addMutation.mutateAsync({
          ingredientName: ingredientName.trim(),
          ingredientGroup,
          quantity: parsedQuantity,
          unit: unit.trim() || null,
        });
        onSaved(`Đã thêm mục thủ công "${saved.ingredientName}" vào danh sách.`);
      }
      onClose();
    } catch (error) {
      setSubmitError(getUserFriendlyErrorMessage(error));
    }
  };

  const formId = `manual-shopping-item-form-${editingItem?.id ?? "new"}`;

  return (
    <PlannerModal
      isOpen={isOpen}
      eyebrow="Mục thủ công (MANUAL)"
      title={
        isEditing ? "Chỉnh sửa mục thủ công" : "Thêm mục đi chợ thủ công"
      }
      description="Các mục MANUAL luôn được bảo toàn nguyên vẹn mỗi khi bạn cập nhật lại danh sách từ Thực đơn."
      isBusy={isSubmitting}
      returnFocusRef={returnFocusRef}
      onClose={onClose}
      footer={
        <>
          <Button
            type="button"
            variant="outline"
            disabled={isSubmitting}
            onClick={onClose}
          >
            Hủy
          </Button>
          <Button
            type="submit"
            form={formId}
            variant="primary"
            isLoading={isSubmitting}
            loadingLabel="Đang lưu..."
          >
            {isEditing ? (
              <Save className="h-4 w-4" aria-hidden="true" />
            ) : (
              <Plus className="h-4 w-4" aria-hidden="true" />
            )}
            <span>{isEditing ? "Lưu thay đổi" : "Thêm vào danh sách"}</span>
          </Button>
        </>
      }
    >
      <form
        id={formId}
        onSubmit={(e) => void handleSubmit(e)}
        className="space-y-4"
      >
        {submitError && (
          <FeedbackBanner
            tone="error"
            title="Không thể lưu mục đi chợ"
            message={submitError}
          />
        )}

        <FormField htmlFor={nameInputId} label="Tên nguyên liệu / mặt hàng" required>
          <Input
            id={nameInputId}
            maxLength={PLANNER_LIMITS.itemNameMax}
            value={ingredientName}
            onChange={(e) => {
              setIngredientName(e.target.value);
              setFieldError(null);
            }}
            placeholder="Ví dụ: Khăn giấy bếp, Hành ngò tươi..."
          />
        </FormField>

        <div className="grid gap-4 sm:grid-cols-2">
          <FormField
            htmlFor={qtyInputId}
            label="Số lượng (để trống = chưa rõ)"
            hint="Để trống nếu chưa xác định định lượng (lưu NULL, không lưu 0)."
          >
            <Input
              id={qtyInputId}
              type="number"
              step="any"
              min="0.001"
              value={quantityText}
              onChange={(e) => {
                setQuantityText(e.target.value);
                setFieldError(null);
              }}
              placeholder="Ví dụ: 200"
              className="tabular-nums"
            />
          </FormField>

          <FormField
            htmlFor={unitInputId}
            label="Đơn vị (tùy chọn)"
            hint="Ví dụ: g, ml, quả, cuộn, bó..."
          >
            <Input
              id={unitInputId}
              list={unitDatalistId}
              maxLength={PLANNER_LIMITS.itemUnitMax}
              value={unit}
              onChange={(e) => {
                setUnit(e.target.value);
                setFieldError(null);
              }}
              placeholder="g, ml, quả, bó..."
            />
            <datalist id={unitDatalistId}>
              {UNIT_SUGGESTIONS.map((u) => (
                <option key={u} value={u} />
              ))}
            </datalist>
          </FormField>
        </div>

        <FormField htmlFor={groupSelectId} label="Nhóm nguyên liệu">
          <Select
            id={groupSelectId}
            value={ingredientGroup}
            onChange={(e) => setIngredientGroup(e.target.value)}
          >
            {INGREDIENT_GROUP_OPTIONS.map((opt) => (
              <option key={opt.value} value={opt.value}>
                {opt.label}
              </option>
            ))}
          </Select>
        </FormField>

        {fieldError && (
          <p role="alert" className="text-sm font-medium text-danger-ink">
            {fieldError}
          </p>
        )}
      </form>
    </PlannerModal>
  );
}
