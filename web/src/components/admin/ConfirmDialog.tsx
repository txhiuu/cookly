"use client";

import { AlertTriangle, X } from "lucide-react";
import { useEffect, useId, useRef, type ReactNode, type RefObject } from "react";
import { Button, type ButtonVariant } from "@/components/ui/button";
import { cn } from "@/lib/cn";
import {
  isTopActiveOverlay,
  pushActiveOverlay,
  removeActiveOverlay,
  trapOverlayFocus,
} from "./overlay-stack";

export type ConfirmDialogTone = "danger" | "warning" | "neutral";

export interface ConfirmDialogProps {
  isOpen: boolean;
  title: string;
  description?: string;
  children?: ReactNode;
  confirmLabel: string;
  confirmLoadingLabel?: string;
  cancelLabel?: string;
  tone?: ConfirmDialogTone;
  role?: "alertdialog" | "dialog";
  isConfirming?: boolean;
  confirmDisabled?: boolean;
  returnFocusRef?: RefObject<HTMLElement | null>;
  onCancel: () => void;
  onConfirm: () => void;
}

const CONFIRM_VARIANT_MAP: Record<ConfirmDialogTone, ButtonVariant> = {
  danger: "danger",
  warning: "secondary",
  neutral: "primary",
};

const ICON_TONE_CLASSES: Record<ConfirmDialogTone, string> = {
  danger: "bg-danger-tint text-danger-ink border border-danger/25",
  warning: "bg-butter-tint text-on-butter border border-butter/70",
  neutral: "bg-sage-tint text-sage-ink border border-sage/30",
};

/**
 * Accessible confirmation dialog supporting `role="alertdialog"`, focus trapping,
 * focus restoration, Escape cancellation, and async mutation pending locks.
 */
export function ConfirmDialog({
  isOpen,
  title,
  description,
  children,
  confirmLabel,
  confirmLoadingLabel = "Đang xử lý...",
  cancelLabel = "Đóng",
  tone = "danger",
  role = "alertdialog",
  isConfirming = false,
  confirmDisabled = false,
  returnFocusRef,
  onCancel,
  onConfirm,
}: ConfirmDialogProps) {
  const titleId = useId();
  const descriptionId = useId();
  const panelRef = useRef<HTMLDivElement | null>(null);
  const cancelButtonRef = useRef<HTMLButtonElement | null>(null);
  const fallbackReturnFocusRef = useRef<HTMLElement | null>(null);
  const overlayTokenRef = useRef<symbol | null>(null);
  const isConfirmingRef = useRef(isConfirming);
  const onCancelRef = useRef(onCancel);

  useEffect(() => {
    isConfirmingRef.current = isConfirming;
    onCancelRef.current = onCancel;
  }, [isConfirming, onCancel]);

  useEffect(() => {
    if (!isOpen) {
      if (overlayTokenRef.current) {
        removeActiveOverlay(overlayTokenRef.current);
        overlayTokenRef.current = null;
      }
      const target =
        returnFocusRef?.current ?? fallbackReturnFocusRef.current;
      fallbackReturnFocusRef.current = null;
      if (target && target.isConnected) {
        target.focus();
      }
      return;
    }

    if (!returnFocusRef?.current && document.activeElement instanceof HTMLElement) {
      fallbackReturnFocusRef.current = document.activeElement;
    }

    const token = Symbol("ConfirmDialog");
    overlayTokenRef.current = token;
    pushActiveOverlay(token);

    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";

    cancelButtonRef.current?.focus();

    const handleKeyDown = (event: KeyboardEvent) => {
      if (!isTopActiveOverlay(token)) {
        return;
      }
      if (event.key === "Escape") {
        event.preventDefault();
        if (!isConfirmingRef.current) {
          onCancelRef.current();
        }
        return;
      }
      trapOverlayFocus(event, panelRef.current);
    };

    window.addEventListener("keydown", handleKeyDown);
    return () => {
      document.body.style.overflow = previousOverflow;
      window.removeEventListener("keydown", handleKeyDown);
      removeActiveOverlay(token);
      overlayTokenRef.current = null;
    };
  }, [isOpen, returnFocusRef]);

  if (!isOpen) {
    return null;
  }

  return (
    <div
      className="fixed inset-0 z-[60] flex items-center justify-center p-4"
      role="presentation"
    >
      <div
        aria-hidden="true"
        onClick={() => {
          if (!isConfirming) {
            onCancel();
          }
        }}
        className="fixed inset-0 bg-[#302D27]/45 backdrop-blur-[2px]"
      />

      <div
        ref={panelRef}
        role={role}
        aria-modal="true"
        aria-labelledby={titleId}
        aria-describedby={description ? descriptionId : undefined}
        className="relative z-10 flex max-h-[90vh] w-full max-w-[500px] flex-col overflow-hidden rounded-[var(--radius-panel)] border border-border bg-surface shadow-elevated"
      >
        <div className="flex items-start justify-between gap-3 border-b border-border px-5 py-4 sm:px-6">
          <div className="flex items-start gap-3">
            <span
              aria-hidden="true"
              className={cn(
                "mt-0.5 flex h-9 w-9 shrink-0 items-center justify-center rounded-full",
                ICON_TONE_CLASSES[tone],
              )}
            >
              <AlertTriangle className="h-4.5 w-4.5" />
            </span>
            <div>
              <h2
                id={titleId}
                className="font-serif text-lg font-semibold leading-snug text-text-primary sm:text-xl"
              >
                {title}
              </h2>
              {description && (
                <p
                  id={descriptionId}
                  className="mt-1 text-sm leading-relaxed text-text-muted"
                >
                  {description}
                </p>
              )}
            </div>
          </div>

          <button
            type="button"
            disabled={isConfirming}
            aria-label="Đóng hộp thoại"
            onClick={onCancel}
            className="inline-flex h-11 w-11 shrink-0 items-center justify-center rounded-[var(--radius-control)] border border-transparent text-text-secondary transition-colors hover:bg-surface-tint hover:text-text-primary cursor-pointer disabled:cursor-not-allowed disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta"
          >
            <X className="h-5 w-5" aria-hidden="true" />
          </button>
        </div>

        {children && (
          <div className="overflow-y-auto px-5 py-4 sm:px-6">{children}</div>
        )}

        <div className="flex flex-wrap items-center justify-end gap-2.5 border-t border-border bg-surface-tint px-5 py-3.5 sm:px-6">
          <Button
            ref={cancelButtonRef}
            type="button"
            variant="outline"
            size="md"
            disabled={isConfirming}
            onClick={onCancel}
          >
            {cancelLabel}
          </Button>
          <Button
            type="button"
            variant={CONFIRM_VARIANT_MAP[tone]}
            size="md"
            disabled={confirmDisabled || isConfirming}
            isLoading={isConfirming}
            loadingLabel={confirmLoadingLabel}
            onClick={onConfirm}
          >
            {confirmLabel}
          </Button>
        </div>
      </div>
    </div>
  );
}
