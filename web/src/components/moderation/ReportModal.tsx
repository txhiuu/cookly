"use client";

import { CheckCircle2, Flag, LogIn, ShieldAlert, X } from "lucide-react";
import Link from "next/link";
import { usePathname } from "next/navigation";
import {
  useCallback,
  useEffect,
  useId,
  useRef,
  useState,
  type FormEvent,
  type RefObject,
} from "react";
import {
  isTopActiveOverlay,
  pushActiveOverlay,
  removeActiveOverlay,
  trapOverlayFocus,
} from "@/components/admin/overlay-stack";
import { useOptionalAuth } from "@/components/providers/AuthProvider";
import { Button, buttonVariants } from "@/components/ui/button";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { Select } from "@/components/ui/select";
import { Textarea } from "@/components/ui/textarea";
import {
  createContentReport,
  mapReportSubmissionError,
  MAX_REPORT_DETAIL_LENGTH,
  validateReportReasonDetail,
} from "@/features/moderation/report-api";
import {
  REPORT_REASON_LABELS,
  REPORT_REASON_TYPE_OPTIONS,
  REPORT_TARGET_TYPE_LABELS,
  type ReportReasonType,
  type ReportReceiptResponse,
  type ReportTargetType,
} from "@/features/moderation/types";

export interface ReportModalProps {
  isOpen: boolean;
  targetType: ReportTargetType;
  targetId: string;
  targetLabel: string;
  returnFocusRef?: RefObject<HTMLElement | null>;
  onClose: () => void;
}

export function ReportModal({
  isOpen,
  targetType,
  targetId,
  targetLabel,
  returnFocusRef,
  onClose,
}: ReportModalProps) {
  const auth = useOptionalAuth();
  const pathname = usePathname();
  const isAuthenticated = Boolean(auth?.isAuthenticated && auth.user);

  const titleId = useId();
  const reasonSelectId = useId();
  const detailInputId = useId();
  const detailErrorId = useId();
  const panelRef = useRef<HTMLDivElement | null>(null);
  const closeBtnRef = useRef<HTMLButtonElement | null>(null);
  const fallbackReturnFocusRef = useRef<HTMLElement | null>(null);
  const overlayTokenRef = useRef<symbol | null>(null);

  const [reasonType, setReasonType] = useState<ReportReasonType>("SPAM");
  const [reasonDetail, setReasonDetail] = useState("");
  const [fieldError, setFieldError] = useState<string | null>(null);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [requiresLoginError, setRequiresLoginError] = useState(false);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [receipt, setReceipt] = useState<ReportReceiptResponse | null>(null);

  const isSubmittingRef = useRef(isSubmitting);
  const onCloseRef = useRef(onClose);

  useEffect(() => {
    isSubmittingRef.current = isSubmitting;
    onCloseRef.current = onClose;
  }, [isSubmitting, onClose]);

  const resetOnClose = useCallback(() => {
    if (isSubmittingRef.current) {
      return;
    }
    setFieldError(null);
    setSubmitError(null);
    setRequiresLoginError(false);
    setReceipt(null);
    setReasonType("SPAM");
    setReasonDetail("");
    onCloseRef.current();
  }, []);

  useEffect(() => {
    if (!isOpen) {
      if (overlayTokenRef.current) {
        removeActiveOverlay(overlayTokenRef.current);
        overlayTokenRef.current = null;
      }
      const focusTarget =
        returnFocusRef?.current ?? fallbackReturnFocusRef.current;
      fallbackReturnFocusRef.current = null;
      if (focusTarget && focusTarget.isConnected) {
        focusTarget.focus();
      }
      return;
    }

    if (
      !returnFocusRef?.current &&
      document.activeElement instanceof HTMLElement
    ) {
      fallbackReturnFocusRef.current = document.activeElement;
    }

    const token = Symbol("ReportModal");
    overlayTokenRef.current = token;
    pushActiveOverlay(token);

    const prevOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    const focusTimer = window.setTimeout(() => {
      closeBtnRef.current?.focus();
    }, 0);

    const handleKeyDown = (event: KeyboardEvent) => {
      if (!isTopActiveOverlay(token)) {
        return;
      }
      if (event.key === "Escape") {
        if (!isSubmittingRef.current) {
          event.preventDefault();
          resetOnClose();
        }
        return;
      }
      if (event.key === "Tab" && panelRef.current) {
        trapOverlayFocus(event, panelRef.current);
      }
    };

    window.addEventListener("keydown", handleKeyDown);
    return () => {
      window.clearTimeout(focusTimer);
      window.removeEventListener("keydown", handleKeyDown);
      document.body.style.overflow = prevOverflow;
      if (overlayTokenRef.current) {
        removeActiveOverlay(overlayTokenRef.current);
        overlayTokenRef.current = null;
      }
    };
  }, [isOpen, resetOnClose, returnFocusRef]);

  if (!isOpen) {
    return null;
  }

  const currentSearch =
    typeof window !== "undefined" ? window.location.search : "";
  const currentUrl = `${pathname || "/"}${currentSearch}`;
  const loginHref = `/login?redirect=${encodeURIComponent(currentUrl)}`;
  const targetTypeLabel = REPORT_TARGET_TYPE_LABELS[targetType];

  const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (isSubmitting) {
      return;
    }

    const validationErr = validateReportReasonDetail(reasonDetail);
    if (validationErr) {
      setFieldError(validationErr);
      return;
    }

    setFieldError(null);
    setSubmitError(null);
    setRequiresLoginError(false);
    setIsSubmitting(true);

    try {
      const created = await createContentReport({
        targetType,
        targetId,
        reasonType,
        reasonDetail: reasonDetail.trim() || null,
      });
      setReceipt(created);
    } catch (error) {
      const mapped = mapReportSubmissionError(error);
      setSubmitError(mapped.message);
      setRequiresLoginError(mapped.requiresLogin);
    } finally {
      setIsSubmitting(false);
    }
  };

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-text-primary/45 p-4 backdrop-blur-[2px]"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget && !isSubmitting) {
          resetOnClose();
        }
      }}
    >
      <div
        ref={panelRef}
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        className="w-full max-w-lg rounded-[var(--radius-panel)] border border-border bg-surface p-5 shadow-soft sm:p-6"
      >
        <div className="flex items-start justify-between gap-3 border-b border-border pb-4">
          <div className="flex items-start gap-3">
            <span
              aria-hidden="true"
              className="flex h-10 w-10 shrink-0 items-center justify-center rounded-full border border-terracotta/30 bg-terracotta-tint text-terracotta-ink"
            >
              <Flag className="h-4.5 w-4.5" />
            </span>
            <div>
              <p className="text-xs font-semibold uppercase tracking-wide text-text-muted">
                Báo cáo vi phạm • {targetTypeLabel}
              </p>
              <h2
                id={titleId}
                className="mt-0.5 font-serif text-lg font-semibold text-text-primary"
              >
                {targetLabel}
              </h2>
            </div>
          </div>

          <button
            ref={closeBtnRef}
            type="button"
            onClick={resetOnClose}
            disabled={isSubmitting}
            aria-label="Đóng hộp thoại báo cáo"
            className="inline-flex h-11 w-11 shrink-0 items-center justify-center rounded-[var(--radius-control)] border border-transparent text-text-muted transition-colors hover:border-border hover:bg-surface-tint hover:text-text-primary disabled:opacity-50"
          >
            <X className="h-4.5 w-4.5" aria-hidden="true" />
          </button>
        </div>

        {receipt ? (
          <div className="mt-5 space-y-4">
            <div className="rounded-[var(--radius-card)] border border-sage/35 bg-sage-tint/70 p-4 text-sm text-sage-ink">
              <div className="flex items-start gap-2.5">
                <CheckCircle2
                  className="mt-0.5 h-5 w-5 shrink-0"
                  aria-hidden="true"
                />
                <div className="space-y-1.5">
                  <p className="font-semibold">
                    Đã gửi báo cáo tới Quản trị viên
                  </p>
                  <p className="leading-relaxed">
                    Cảm ơn bạn đã đóng góp giữ gìn cộng đồng Cookly. Nội dung vẫn
                    được giữ nguyên trạng thái hiện tại cho tới khi Quản trị
                    viên kiểm duyệt và có kết luận chính thức.
                  </p>
                  <p className="text-xs text-text-muted tabular-nums">
                    Mã tiếp nhận: <code>{receipt.id}</code> · Trạng thái:{" "}
                    <strong>{receipt.status}</strong>
                  </p>
                </div>
              </div>
            </div>

            <div className="flex justify-end">
              <Button
                type="button"
                variant="primary"
                onClick={resetOnClose}
                className="min-h-11"
              >
                Đóng
              </Button>
            </div>
          </div>
        ) : !isAuthenticated ? (
          <div className="mt-5 space-y-4">
            <FeedbackBanner
              tone="info"
              title="Cần đăng nhập để gửi báo cáo"
              message="Tính năng báo cáo vi phạm chỉ dành cho thành viên đã đăng nhập nhằm ghi nhận đúng người gửi và chống spam."
            />
            <div className="flex flex-wrap items-center justify-end gap-2.5">
              <Button
                type="button"
                variant="outline"
                onClick={resetOnClose}
                className="min-h-11"
              >
                Đóng
              </Button>
              <Link
                href={loginHref}
                className={buttonVariants({
                  variant: "primary",
                  className: "min-h-11",
                })}
              >
                <LogIn className="h-4 w-4" aria-hidden="true" />
                <span>Đăng nhập để báo cáo</span>
              </Link>
            </div>
          </div>
        ) : (
          <form onSubmit={handleSubmit} className="mt-5 space-y-4" noValidate>
            <div className="rounded-[var(--radius-control)] border border-border bg-surface-tint px-3.5 py-2.5 text-xs leading-relaxed text-text-muted">
              <span className="inline-flex items-center gap-1.5 font-semibold text-text-primary">
                <ShieldAlert className="h-3.5 w-3.5 text-sage-ink" aria-hidden="true" />
                Quy trình kiểm duyệt minh bạch:
              </span>{" "}
              Báo cáo của bạn được lưu bằng chứng tại thời điểm gửi để Quản trị
              viên xem xét; nội dung không bị tự động ẩn trước khi kiểm duyệt.
            </div>

            {submitError && (
              <FeedbackBanner
                tone="error"
                title="Không thể gửi báo cáo"
                message={submitError}
                action={
                  requiresLoginError ? (
                    <Link
                      href={loginHref}
                      className={buttonVariants({ variant: "outline", size: "sm" })}
                    >
                      Đăng nhập lại
                    </Link>
                  ) : undefined
                }
              />
            )}

            <div className="space-y-1.5">
              <label
                htmlFor={reasonSelectId}
                className="block text-sm font-medium text-text-primary"
              >
                Lý do vi phạm <span className="text-danger">*</span>
              </label>
              <Select
                id={reasonSelectId}
                value={reasonType}
                disabled={isSubmitting}
                onChange={(event) => {
                  setReasonType(event.target.value as ReportReasonType);
                  setSubmitError(null);
                }}
                options={REPORT_REASON_TYPE_OPTIONS.map((value) => ({
                  value,
                  label: REPORT_REASON_LABELS[value],
                }))}
              />
            </div>

            <div className="space-y-1.5">
              <div className="flex items-center justify-between gap-2">
                <label
                  htmlFor={detailInputId}
                  className="block text-sm font-medium text-text-primary"
                >
                  Chi tiết bổ sung (tùy chọn)
                </label>
                <span className="text-xs text-text-muted tabular-nums">
                  {reasonDetail.length}/{MAX_REPORT_DETAIL_LENGTH}
                </span>
              </div>
              <Textarea
                id={detailInputId}
                value={reasonDetail}
                disabled={isSubmitting}
                maxLength={MAX_REPORT_DETAIL_LENGTH}
                invalid={Boolean(fieldError)}
                aria-describedby={fieldError ? detailErrorId : undefined}
                placeholder="Mô tả rõ điểm vi phạm (không nhập thẻ HTML)..."
                onChange={(event) => {
                  setReasonDetail(event.target.value);
                  setFieldError(null);
                  setSubmitError(null);
                }}
              />
              {fieldError && (
                <p
                  id={detailErrorId}
                  role="alert"
                  className="text-xs font-medium text-danger-ink"
                >
                  {fieldError}
                </p>
              )}
            </div>

            <div className="flex flex-wrap items-center justify-end gap-2.5 border-t border-border pt-4">
              <Button
                type="button"
                variant="outline"
                disabled={isSubmitting}
                onClick={resetOnClose}
                className="min-h-11"
              >
                Hủy
              </Button>
              <Button
                type="submit"
                variant="primary"
                isLoading={isSubmitting}
                loadingLabel="Đang gửi báo cáo..."
                className="min-h-11"
              >
                Gửi báo cáo
              </Button>
            </div>
          </form>
        )}
      </div>
    </div>
  );
}
