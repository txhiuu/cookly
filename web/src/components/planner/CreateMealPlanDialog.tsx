"use client";

import { CalendarPlus } from "lucide-react";
import { useId, useState, type FormEvent, type RefObject } from "react";
import { Button } from "@/components/ui/button";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { FormField } from "@/components/ui/form-field";
import { Input } from "@/components/ui/input";
import { validatePlannerDateRange } from "@/features/planner/date-utils";
import { PLANNER_LIMITS } from "@/features/planner/planner-formatters";
import type { MealPlanSummaryResponse } from "@/features/planner/types";
import { useCreateMealPlanMutation } from "@/features/planner/use-planner-query";
import { getUserFriendlyErrorMessage } from "@/lib/errors";
import { validatePlainTextInput } from "@/lib/text-validation";
import { PlannerModal } from "./PlannerModal";

export interface CreateMealPlanDialogProps {
  isOpen: boolean;
  returnFocusRef?: RefObject<HTMLElement | null>;
  onClose: () => void;
  onCreated: (plan: MealPlanSummaryResponse) => void;
}

export function CreateMealPlanDialog({
  isOpen,
  returnFocusRef,
  onClose,
  onCreated,
}: CreateMealPlanDialogProps) {
  const [title, setTitle] = useState("");
  const [startDate, setStartDate] = useState("");
  const [endDate, setEndDate] = useState("");
  const [fieldError, setFieldError] = useState<string | null>(null);
  const [submitError, setSubmitError] = useState<string | null>(null);

  const titleInputId = useId();
  const startInputId = useId();
  const endInputId = useId();

  const createMutation = useCreateMealPlanMutation();

  const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (createMutation.isPending) {
      return;
    }
    setFieldError(null);
    setSubmitError(null);

    const titleErr = validatePlainTextInput(title, {
      fieldLabel: "Tên thực đơn",
      required: true,
      maxLength: PLANNER_LIMITS.planTitleMax,
    });
    if (titleErr) {
      setFieldError(titleErr);
      return;
    }

    if (startDate.trim() || endDate.trim()) {
      const rangeErr = validatePlannerDateRange(startDate, endDate);
      if (rangeErr) {
        setFieldError(rangeErr);
        return;
      }
    }

    try {
      const created = await createMutation.mutateAsync({
        title: title.trim(),
        startDate: startDate.trim() || null,
        endDate: endDate.trim() || null,
      });
      onCreated(created);
      onClose();
    } catch (error) {
      setSubmitError(getUserFriendlyErrorMessage(error));
    }
  };

  const formId = "create-meal-plan-form";

  return (
    <PlannerModal
      isOpen={isOpen}
      eyebrow="Thực đơn tùy chỉnh"
      title="Tạo thực đơn mới"
      description="Tạo thêm bảng thực đơn riêng (ví dụ: thực đơn dịp lễ, tiệc cuối tuần) bên cạnh thực đơn tuần mặc định."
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
          >
            <CalendarPlus className="h-4 w-4" aria-hidden="true" />
            Tạo thực đơn
          </Button>
        </>
      }
    >
      <form id={formId} onSubmit={(e) => void handleSubmit(e)} className="space-y-4">
        {submitError && (
          <FeedbackBanner
            tone="error"
            title="Không thể tạo thực đơn"
            message={submitError}
          />
        )}

        <FormField htmlFor={titleInputId} label="Tên thực đơn" required>
          <Input
            id={titleInputId}
            maxLength={PLANNER_LIMITS.planTitleMax}
            value={title}
            onChange={(e) => {
              setTitle(e.target.value);
              setFieldError(null);
            }}
            placeholder="Ví dụ: Thực đơn gia đình cuối năm"
          />
        </FormField>

        <div className="grid gap-4 sm:grid-cols-2">
          <FormField htmlFor={startInputId} label="Ngày bắt đầu (tùy chọn)">
            <Input
              id={startInputId}
              type="date"
              value={startDate}
              onChange={(e) => {
                setStartDate(e.target.value);
                setFieldError(null);
              }}
              className="tabular-nums"
            />
          </FormField>

          <FormField htmlFor={endInputId} label="Ngày kết thúc (tùy chọn)">
            <Input
              id={endInputId}
              type="date"
              value={endDate}
              onChange={(e) => {
                setEndDate(e.target.value);
                setFieldError(null);
              }}
              className="tabular-nums"
            />
          </FormField>
        </div>

        {fieldError && (
          <p role="alert" className="text-sm font-medium text-danger-ink">
            {fieldError}
          </p>
        )}
      </form>
    </PlannerModal>
  );
}
