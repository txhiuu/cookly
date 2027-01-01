"use client";

import { KeyRound, RefreshCw, ShoppingBasket } from "lucide-react";
import {
  useId,
  useRef,
  useState,
  type FormEvent,
  type RefObject,
} from "react";
import { Button } from "@/components/ui/button";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { FormField } from "@/components/ui/form-field";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { validatePlannerDateRange } from "@/features/planner/date-utils";
import {
  buildGeneratePayloadSignature,
  generateShoppingIdempotencyKey,
  PLANNER_LIMITS,
} from "@/features/planner/planner-formatters";
import type {
  GenerateShoppingListOutcome,
  MealPlanSummaryResponse,
} from "@/features/planner/types";
import { useGenerateShoppingListMutation } from "@/features/planner/use-planner-query";
import { useRateLimitCooldown } from "@/features/planner/use-rate-limit-cooldown";
import {
  BACKEND_ERROR_CODES,
  getUserFriendlyErrorMessage,
  normalizeApiError,
} from "@/lib/errors";
import { validatePlainTextInput } from "@/lib/text-validation";
import { PlannerModal } from "./PlannerModal";

export interface GenerateShoppingListDialogProps {
  isOpen: boolean;
  mealPlans: MealPlanSummaryResponse[];
  defaultMealPlanId: string;
  defaultFromDate: string;
  defaultToDate: string;
  returnFocusRef?: RefObject<HTMLElement | null>;
  onClose: () => void;
  onSuccess: (outcome: GenerateShoppingListOutcome) => void;
}

export function GenerateShoppingListDialog({
  isOpen,
  mealPlans,
  defaultMealPlanId,
  defaultFromDate,
  defaultToDate,
  returnFocusRef,
  onClose,
  onSuccess,
}: GenerateShoppingListDialogProps) {
  const [mealPlanId, setMealPlanId] = useState(defaultMealPlanId);
  const [fromDate, setFromDate] = useState(defaultFromDate);
  const [toDate, setToDate] = useState(defaultToDate);
  const [name, setName] = useState("");
  const [fieldError, setFieldError] = useState<string | null>(null);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [keyMismatch, setKeyMismatch] = useState(false);

  // Holds the idempotencyKey for the currently active logical generation attempt so retries
  // with identical payload reuse the exact same key while altered payloads receive a fresh key.
  const pendingAttemptRef = useRef<{
    key: string;
    signature: string;
  } | null>(null);

  const planSelectId = useId();
  const fromInputId = useId();
  const toInputId = useId();
  const nameInputId = useId();

  const generateMutation = useGenerateShoppingListMutation();
  const rateLimit = useRateLimitCooldown();
  const isSubmitting = generateMutation.isPending;

  const submitGeneration = async (forceFreshKey = false) => {
    setFieldError(null);
    setSubmitError(null);
    setKeyMismatch(false);

    if (!mealPlanId) {
      setFieldError("Vui lòng chọn thực đơn nguồn.");
      return;
    }

    const rangeErr = validatePlannerDateRange(fromDate, toDate);
    if (rangeErr) {
      setFieldError(rangeErr);
      return;
    }

    const nameErr = validatePlainTextInput(name, {
      fieldLabel: "Tên danh sách đi chợ",
      required: false,
      maxLength: PLANNER_LIMITS.listNameMax,
    });
    if (nameErr) {
      setFieldError(nameErr);
      return;
    }

    const trimmedName = name.trim();
    const signature = buildGeneratePayloadSignature({
      mealPlanId,
      fromDate,
      toDate,
      name: trimmedName,
    });

    let idempotencyKey: string;
    if (
      !forceFreshKey &&
      pendingAttemptRef.current &&
      pendingAttemptRef.current.signature === signature
    ) {
      idempotencyKey = pendingAttemptRef.current.key;
    } else {
      idempotencyKey = generateShoppingIdempotencyKey();
      pendingAttemptRef.current = { key: idempotencyKey, signature };
    }

    try {
      const outcome = await generateMutation.mutateAsync({
        mealPlanId,
        fromDate,
        toDate,
        name: trimmedName || null,
        idempotencyKey,
      });
      pendingAttemptRef.current = null;
      onSuccess(outcome);
    } catch (error) {
      const apiError = normalizeApiError(error);
      if (
        apiError.errorCode ===
        BACKEND_ERROR_CODES.IDEMPOTENCY_KEY_PAYLOAD_MISMATCH
      ) {
        pendingAttemptRef.current = null;
        setKeyMismatch(true);
      } else if (
        apiError.errorCode === BACKEND_ERROR_CODES.RATE_LIMIT_EXCEEDED
      ) {
        rateLimit.startCooldown(apiError.retryAfter);
      }
      setSubmitError(getUserFriendlyErrorMessage(apiError));
    }
  };

  const handleSubmit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (isSubmitting || rateLimit.isCoolingDown) {
      return;
    }
    void submitGeneration(false);
  };

  const formId = "generate-shopping-list-form";

  return (
    <PlannerModal
      isOpen={isOpen}
      eyebrow="Tổng hợp thực đơn · Tạo danh sách đi chợ"
      title="Tạo danh sách đi chợ từ thực đơn"
      description="Hệ thống tổng hợp nguyên liệu từ các công thức PUBLISHED khả dụng (tách riêng khối lượng g, thể tích ml, đơn vị rời và giữ nguyên NULL)."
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
          {keyMismatch ? (
            <Button
              type="button"
              variant="secondary"
              isLoading={isSubmitting}
              disabled={rateLimit.isCoolingDown}
              leftIcon={<RefreshCw className="h-4 w-4" aria-hidden="true" />}
              onClick={() => void submitGeneration(true)}
            >
              Tạo lại với mã yêu cầu mới
            </Button>
          ) : (
            <Button
              type="submit"
              form={formId}
              variant="primary"
              isLoading={isSubmitting}
              loadingLabel="Đang tổng hợp..."
              disabled={rateLimit.isCoolingDown}
              leftIcon={<ShoppingBasket className="h-4 w-4" aria-hidden="true" />}
            >
              {rateLimit.isCoolingDown
                ? `Thử lại sau ${rateLimit.secondsRemaining}s`
                : "Tạo danh sách đi chợ"}
            </Button>
          )}
        </>
      }
    >
      <form id={formId} onSubmit={handleSubmit} className="space-y-4">
        {submitError && (
          <FeedbackBanner
            tone={keyMismatch ? "warning" : "error"}
            title={
              keyMismatch
                ? "Mã idempotency không khớp tham số mới"
                : "Không thể tạo danh sách đi chợ"
            }
            message={submitError}
          />
        )}

        {mealPlans.length > 1 && (
          <FormField htmlFor={planSelectId} label="Thực đơn nguồn" required>
            <Select
              id={planSelectId}
              value={mealPlanId}
              onChange={(e) => {
                setMealPlanId(e.target.value);
                setFieldError(null);
              }}
            >
              {mealPlans.map((plan) => (
                <option key={plan.id} value={plan.id}>
                  {plan.title}
                  {plan.defaultPlan ? " (Mặc định)" : ""}
                </option>
              ))}
            </Select>
          </FormField>
        )}

        <div className="grid gap-4 sm:grid-cols-2">
          <FormField
            htmlFor={fromInputId}
            label="Từ ngày (YYYY-MM-DD)"
            required
          >
            <Input
              id={fromInputId}
              type="date"
              value={fromDate}
              onChange={(e) => {
                setFromDate(e.target.value);
                setFieldError(null);
              }}
              className="tabular-nums"
            />
          </FormField>

          <FormField
            htmlFor={toInputId}
            label="Đến ngày (tối đa 31 ngày)"
            required
          >
            <Input
              id={toInputId}
              type="date"
              value={toDate}
              onChange={(e) => {
                setToDate(e.target.value);
                setFieldError(null);
              }}
              className="tabular-nums"
            />
          </FormField>
        </div>

        <FormField
          htmlFor={nameInputId}
          label="Tên danh sách (tùy chọn)"
          hint="Để trống nếu muốn hệ thống đặt tên tự động theo khoảng ngày."
        >
          <Input
            id={nameInputId}
            maxLength={PLANNER_LIMITS.listNameMax}
            value={name}
            onChange={(e) => {
              setName(e.target.value);
              setFieldError(null);
            }}
            placeholder="Ví dụ: Đi chợ tuần này"
          />
        </FormField>

        <p className="flex items-start gap-2 rounded-[var(--radius-control)] border border-border bg-surface-tint px-3 py-2.5 text-xs text-text-muted">
          <KeyRound className="mt-0.5 h-3.5 w-3.5 shrink-0 text-sage-ink" aria-hidden="true" />
          <span>
            Mỗi lần tạo danh sách gửi kèm một <code>idempotencyKey</code> duy
            nhất. Nếu gặp sự cố mạng và thử lại đúng cùng thông số, hệ thống
            khôi phục kết quả an toàn (HTTP 200) mà không tạo trùng danh sách.
          </span>
        </p>

        {fieldError && (
          <p role="alert" className="text-sm font-medium text-danger-ink">
            {fieldError}
          </p>
        )}
      </form>
    </PlannerModal>
  );
}
