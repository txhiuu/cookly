"use client";

import { Plus } from "lucide-react";
import { useId, useState, type FormEvent, type RefObject } from "react";
import { Button } from "@/components/ui/button";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { FormField } from "@/components/ui/form-field";
import { Input } from "@/components/ui/input";
import { PLANNER_LIMITS } from "@/features/planner/planner-formatters";
import type { ShoppingListDetailResponse } from "@/features/planner/types";
import { useCreateManualShoppingListMutation } from "@/features/planner/use-planner-query";
import { useRateLimitCooldown } from "@/features/planner/use-rate-limit-cooldown";
import {
  BACKEND_ERROR_CODES,
  getUserFriendlyErrorMessage,
  normalizeApiError,
} from "@/lib/errors";
import { validatePlainTextInput } from "@/lib/text-validation";
import { PlannerModal } from "./PlannerModal";

export interface CreateShoppingListDialogProps {
  isOpen: boolean;
  returnFocusRef?: RefObject<HTMLElement | null>;
  onClose: () => void;
  onCreated: (created: ShoppingListDetailResponse) => void;
}

export function CreateShoppingListDialog({
  isOpen,
  returnFocusRef,
  onClose,
  onCreated,
}: CreateShoppingListDialogProps) {
  const [name, setName] = useState("");
  const [fieldError, setFieldError] = useState<string | null>(null);
  const [submitError, setSubmitError] = useState<string | null>(null);

  const nameInputId = useId();
  const createMutation = useCreateManualShoppingListMutation();
  const rateLimit = useRateLimitCooldown();

  const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (createMutation.isPending || rateLimit.isCoolingDown) {
      return;
    }
    setFieldError(null);
    setSubmitError(null);

    const err = validatePlainTextInput(name, {
      fieldLabel: "Tên danh sách đi chợ",
      required: true,
      maxLength: PLANNER_LIMITS.listNameMax,
    });
    if (err) {
      setFieldError(err);
      return;
    }

    try {
      const created = await createMutation.mutateAsync({ name: name.trim() });
      onCreated(created);
    } catch (error) {
      const apiError = normalizeApiError(error);
      if (apiError.errorCode === BACKEND_ERROR_CODES.RATE_LIMIT_EXCEEDED) {
        rateLimit.startCooldown(apiError.retryAfter);
      }
      setSubmitError(getUserFriendlyErrorMessage(apiError));
    }
  };

  const formId = "create-manual-shopping-list-form";

  return (
    <PlannerModal
      isOpen={isOpen}
      eyebrow="Danh sách đi chợ thủ công"
      title="Tạo danh sách đi chợ mới"
      description="Tạo danh sách độc lập không gắn thực đơn để ghi chú nhanh các đồ dùng gia đình cần mua."
      isBusy={createMutation.isPending}
      returnFocusRef={returnFocusRef}
      onClose={onClose}
      footer={
        <>
          <Button
            type="button"
            variant="outline"
            disabled={createMutation.isPending}
            onClick={onClose}
          >
            Hủy
          </Button>
          <Button
            type="submit"
            form={formId}
            variant="primary"
            isLoading={createMutation.isPending}
            loadingLabel="Đang tạo..."
            disabled={rateLimit.isCoolingDown}
          >
            <Plus className="h-4 w-4" aria-hidden="true" />
            <span>
              {rateLimit.isCoolingDown
                ? `Thử lại sau ${rateLimit.secondsRemaining}s`
                : "Tạo danh sách"}
            </span>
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
            title="Không thể tạo danh sách"
            message={submitError}
          />
        )}

        <FormField htmlFor={nameInputId} label="Tên danh sách" required>
          <Input
            id={nameInputId}
            maxLength={PLANNER_LIMITS.listNameMax}
            value={name}
            onChange={(e) => {
              setName(e.target.value);
              setFieldError(null);
            }}
            placeholder="Ví dụ: Đồ dùng bếp cuối tuần"
          />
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
