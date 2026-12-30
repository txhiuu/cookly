"use client";

import { X } from "lucide-react";
import {
  useCallback,
  useEffect,
  useId,
  useRef,
  useState,
  type ReactNode,
  type RefObject,
} from "react";
import { cn } from "@/lib/cn";
import { ConfirmDialog } from "./ConfirmDialog";
import {
  getFocusableElements,
  isTopActiveOverlay,
  pushActiveOverlay,
  removeActiveOverlay,
  trapOverlayFocus,
} from "./overlay-stack";

export interface SlideOverDrawerProps {
  isOpen: boolean;
  eyebrow?: string;
  title: string;
  description?: string;
  isDirty?: boolean;
  isSubmitting?: boolean;
  dirtyConfirmTitle?: string;
  dirtyConfirmDescription?: string;
  returnFocusRef?: RefObject<HTMLElement | null>;
  onClose: () => void;
  footer?: ReactNode | ((helpers: { requestClose: () => void }) => ReactNode);
  children: ReactNode;
  className?: string;
}

interface SlideOverDrawerDialogProps
  extends Omit<SlideOverDrawerProps, "isOpen" | "returnFocusRef"> {
  initialReturnFocus: HTMLElement | null;
  returnFocusRef?: RefObject<HTMLElement | null>;
}

function SlideOverDrawerDialog({
  eyebrow,
  title,
  description,
  isDirty = false,
  isSubmitting = false,
  dirtyConfirmTitle = "Hủy các thay đổi chưa lưu?",
  dirtyConfirmDescription = "Dữ liệu bạn đang chỉnh sửa chưa được lưu. Nếu đóng ngay lúc này, các thay đổi và tệp ảnh tạm vừa tải lên sẽ bị loại bỏ.",
  initialReturnFocus,
  returnFocusRef,
  onClose,
  footer,
  children,
  className,
}: SlideOverDrawerDialogProps) {
  const titleId = useId();
  const descriptionId = useId();
  const panelRef = useRef<HTMLDivElement | null>(null);
  const closeButtonRef = useRef<HTMLButtonElement | null>(null);
  const [showDirtyConfirm, setShowDirtyConfirm] = useState(false);

  const requestClose = useCallback(() => {
    if (isSubmitting) {
      return;
    }
    if (isDirty) {
      setShowDirtyConfirm(true);
      return;
    }
    onClose();
  }, [isDirty, isSubmitting, onClose]);

  const requestCloseRef = useRef(requestClose);
  useEffect(() => {
    requestCloseRef.current = requestClose;
  }, [requestClose]);

  const returnFocusRefLatest = useRef(returnFocusRef);
  const initialReturnFocusRef = useRef(initialReturnFocus);
  useEffect(() => {
    returnFocusRefLatest.current = returnFocusRef;
    initialReturnFocusRef.current = initialReturnFocus;
  }, [initialReturnFocus, returnFocusRef]);

  useEffect(() => {
    const token = Symbol("SlideOverDrawer");
    pushActiveOverlay(token);

    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";

    const panel = panelRef.current;
    if (panel) {
      const focusables = getFocusableElements(panel);
      const firstField = focusables.find((el) => el !== closeButtonRef.current);
      (firstField ?? closeButtonRef.current ?? panel).focus();
    }

    const handleKeyDown = (event: KeyboardEvent) => {
      if (!isTopActiveOverlay(token)) {
        return;
      }
      if (event.key === "Escape") {
        event.preventDefault();
        requestCloseRef.current();
        return;
      }
      trapOverlayFocus(event, panelRef.current);
    };

    window.addEventListener("keydown", handleKeyDown);
    return () => {
      document.body.style.overflow = previousOverflow;
      window.removeEventListener("keydown", handleKeyDown);
      removeActiveOverlay(token);
      const target =
        returnFocusRefLatest.current?.current ?? initialReturnFocusRef.current;
      if (target && target.isConnected) {
        target.focus();
      }
    };
  }, []);

  return (
    <>
      <div
        className="fixed inset-0 z-40 flex justify-end"
        role="presentation"
      >
        <div
          aria-hidden="true"
          onClick={requestClose}
          className="fixed inset-0 bg-[#302D27]/35 backdrop-blur-[2px]"
        />

        <div
          ref={panelRef}
          role="dialog"
          aria-modal="true"
          aria-labelledby={titleId}
          aria-describedby={description ? descriptionId : undefined}
          className={cn(
            "relative z-10 flex h-full w-full flex-col bg-surface shadow-elevated sm:max-w-[520px] sm:border-l sm:border-border",
            className,
          )}
        >
          <div className="flex items-start justify-between gap-3 border-b border-border px-5 py-4 sm:px-6">
            <div className="min-w-0">
              {eyebrow && (
                <p className="font-mono text-[11px] font-semibold tracking-wider uppercase text-sage-ink">
                  {eyebrow}
                </p>
              )}
              <h2
                id={titleId}
                className="mt-0.5 font-serif text-xl font-semibold leading-snug text-text-primary sm:text-[1.375rem]"
              >
                {title}
              </h2>
              {description && (
                <p
                  id={descriptionId}
                  className="mt-1 text-xs leading-relaxed text-text-muted"
                >
                  {description}
                </p>
              )}
            </div>

            <button
              ref={closeButtonRef}
              type="button"
              disabled={isSubmitting}
              aria-label={`Đóng ${title}`}
              onClick={requestClose}
              className="inline-flex h-11 w-11 shrink-0 items-center justify-center rounded-[var(--radius-control)] border border-border bg-surface text-text-primary transition-colors hover:bg-surface-tint cursor-pointer disabled:cursor-not-allowed disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta"
            >
              <X className="h-5 w-5" aria-hidden="true" />
            </button>
          </div>

          <div className="min-h-0 flex-1 overflow-y-auto px-5 py-5 sm:px-6">
            {children}
          </div>

          {footer && (
            <div className="flex flex-wrap items-center justify-end gap-2.5 border-t border-border bg-surface-tint px-5 py-3.5 sm:px-6">
              {typeof footer === "function" ? footer({ requestClose }) : footer}
            </div>
          )}
        </div>
      </div>

      <ConfirmDialog
        isOpen={showDirtyConfirm}
        title={dirtyConfirmTitle}
        description={dirtyConfirmDescription}
        confirmLabel="Hủy thay đổi"
        cancelLabel="Quay lại chỉnh sửa"
        tone="warning"
        role="alertdialog"
        returnFocusRef={closeButtonRef}
        onCancel={() => setShowDirtyConfirm(false)}
        onConfirm={() => {
          setShowDirtyConfirm(false);
          onClose();
        }}
      />
    </>
  );
}

/**
 * Responsive right-aligned slide-over drawer (`520px` desktop, full-screen mobile)
 * with focus containment, scroll lock, Escape handling, and dirty-form discard guard.
 */
export function SlideOverDrawer({ isOpen, ...props }: SlideOverDrawerProps) {
  if (!isOpen) {
    return null;
  }

  const activeFallback =
    typeof document !== "undefined" && document.activeElement instanceof HTMLElement
      ? document.activeElement
      : null;

  return <SlideOverDrawerDialog initialReturnFocus={activeFallback} {...props} />;
}
