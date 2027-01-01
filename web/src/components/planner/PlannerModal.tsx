"use client";

import { X } from "lucide-react";
import {
  useCallback,
  useEffect,
  useId,
  useRef,
  type ReactNode,
  type RefObject,
} from "react";
import {
  getFocusableElements,
  isTopActiveOverlay,
  pushActiveOverlay,
  removeActiveOverlay,
  trapOverlayFocus,
} from "@/components/admin/overlay-stack";
import { cn } from "@/lib/cn";

export interface PlannerModalProps {
  isOpen: boolean;
  eyebrow?: string;
  title: string;
  description?: string;
  isBusy?: boolean;
  returnFocusRef?: RefObject<HTMLElement | null>;
  onClose: () => void;
  footer?: ReactNode;
  children: ReactNode;
  maxWidthClassName?: string;
}

/**
 * Shared accessible modal dialog for Meal Planner & Shopping List flows.
 * Reuses Cookly's overlay stack for focus trapping, Escape cancellation,
 * scroll locking, and focus restoration across desktop, tablet, and mobile.
 */
export function PlannerModal({
  isOpen,
  eyebrow,
  title,
  description,
  isBusy = false,
  returnFocusRef,
  onClose,
  footer,
  children,
  maxWidthClassName = "max-w-xl",
}: PlannerModalProps) {
  const titleId = useId();
  const descriptionId = useId();
  const panelRef = useRef<HTMLDivElement | null>(null);
  const closeButtonRef = useRef<HTMLButtonElement | null>(null);
  const fallbackReturnFocusRef = useRef<HTMLElement | null>(null);
  const overlayTokenRef = useRef<symbol | null>(null);
  const isBusyRef = useRef(isBusy);
  const onCloseRef = useRef(onClose);

  useEffect(() => {
    isBusyRef.current = isBusy;
    onCloseRef.current = onClose;
  }, [isBusy, onClose]);

  const handleClose = useCallback(() => {
    if (!isBusyRef.current) {
      onCloseRef.current();
    }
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

    const token = Symbol("PlannerModal");
    overlayTokenRef.current = token;
    pushActiveOverlay(token);

    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";

    const panel = panelRef.current;
    if (panel) {
      const focusables = getFocusableElements(panel);
      const firstInteractive = focusables.find(
        (el) => el !== closeButtonRef.current,
      );
      (firstInteractive ?? closeButtonRef.current ?? panel).focus();
    }

    const handleKeyDown = (event: KeyboardEvent) => {
      if (!isTopActiveOverlay(token)) {
        return;
      }
      if (event.key === "Escape") {
        event.preventDefault();
        handleClose();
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
  }, [handleClose, isOpen, returnFocusRef]);

  if (!isOpen) {
    return null;
  }

  return (
    <div
      className="fixed inset-0 z-[60] flex items-end justify-center p-2 sm:items-center sm:p-4"
      role="presentation"
    >
      <div
        aria-hidden="true"
        onClick={handleClose}
        className="fixed inset-0 bg-text-primary/45 backdrop-blur-[2px]"
      />
      <div
        ref={panelRef}
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        aria-describedby={description ? descriptionId : undefined}
        tabIndex={-1}
        className={cn(
          "relative z-10 flex max-h-[90vh] w-full flex-col overflow-hidden rounded-[var(--radius-panel)] border border-border bg-surface shadow-elevated",
          maxWidthClassName,
        )}
      >
        <div className="flex items-start justify-between gap-3 border-b border-border bg-background/70 px-4 py-3.5 sm:px-6 sm:py-4">
          <div className="min-w-0 space-y-1">
            {eyebrow && <p className="typo-eyebrow text-sage-ink">{eyebrow}</p>}
            <h2
              id={titleId}
              className="font-serif text-lg font-semibold leading-snug text-text-primary sm:text-xl"
            >
              {title}
            </h2>
            {description && (
              <p
                id={descriptionId}
                className="text-sm leading-relaxed text-text-muted"
              >
                {description}
              </p>
            )}
          </div>
          <button
            ref={closeButtonRef}
            type="button"
            disabled={isBusy}
            onClick={handleClose}
            aria-label="Đóng hộp thoại"
            className="inline-flex h-11 w-11 shrink-0 items-center justify-center rounded-[var(--radius-control)] border border-border bg-surface text-text-primary transition-colors hover:bg-surface-tint disabled:cursor-not-allowed disabled:opacity-50"
          >
            <X className="h-4.5 w-4.5" aria-hidden="true" />
          </button>
        </div>

        <div className="flex-1 overflow-y-auto px-4 py-4 sm:px-6 sm:py-5">
          {children}
        </div>

        {footer && (
          <div className="flex flex-wrap items-center justify-end gap-2.5 border-t border-border bg-surface-tint px-4 py-3.5 sm:px-6">
            {footer}
          </div>
        )}
      </div>
    </div>
  );
}
