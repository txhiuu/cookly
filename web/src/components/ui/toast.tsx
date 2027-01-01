"use client";

import { AlertCircle, CheckCircle2, Info, TriangleAlert } from "lucide-react";
import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useRef,
  useState,
  type ReactNode,
} from "react";
import { cn } from "@/lib/cn";
import type { FeedbackTone } from "./feedback-banner";
import { IconButton } from "./icon-button";

export interface ToastPayload {
  title?: string;
  message: string;
  tone?: FeedbackTone;
  durationMs?: number;
}

interface ToastItem extends Required<Pick<ToastPayload, "message" | "tone">> {
  id: string;
  title?: string;
}

interface ToastContextValue {
  pushToast: (payload: ToastPayload) => void;
  dismissToast: (id: string) => void;
  clearToasts: () => void;
}

const ToastContext = createContext<ToastContextValue | null>(null);

const TOAST_CLASSES: Record<FeedbackTone, string> = {
  success: "border-sage/40 bg-surface text-text-primary",
  warning: "border-butter bg-surface text-text-primary",
  error: "border-danger/45 bg-surface text-text-primary",
  info: "border-border bg-surface text-text-primary",
};

const ICON_CLASSES: Record<FeedbackTone, string> = {
  success: "text-sage-ink",
  warning: "text-terracotta-ink",
  error: "text-danger-ink",
  info: "text-text-primary",
};

function ToastGlyph({ tone }: { tone: FeedbackTone }) {
  const cls = cn("h-4.5 w-4.5 shrink-0", ICON_CLASSES[tone]);
  switch (tone) {
    case "success":
      return <CheckCircle2 className={cls} aria-hidden="true" />;
    case "warning":
      return <TriangleAlert className={cls} aria-hidden="true" />;
    case "error":
      return <AlertCircle className={cls} aria-hidden="true" />;
    case "info":
      return <Info className={cls} aria-hidden="true" />;
  }
}

export function ToastProvider({ children }: { children: ReactNode }) {
  const [toasts, setToasts] = useState<ToastItem[]>([]);
  const timersRef = useRef<Map<string, ReturnType<typeof setTimeout>>>(new Map());
  const counterRef = useRef(0);

  const dismissToast = useCallback((id: string) => {
    const timer = timersRef.current.get(id);
    if (timer) {
      clearTimeout(timer);
      timersRef.current.delete(id);
    }
    setToasts((prev) => prev.filter((item) => item.id !== id));
  }, []);

  const pushToast = useCallback(
    ({ title, message, tone = "info", durationMs = 4500 }: ToastPayload) => {
      counterRef.current += 1;
      const id = `cookly-toast-${counterRef.current}`;
      setToasts((prev) => [...prev.slice(-3), { id, title, message, tone }]);

      if (durationMs > 0) {
        const timer = setTimeout(() => dismissToast(id), durationMs);
        timersRef.current.set(id, timer);
      }
    },
    [dismissToast],
  );

  const clearToasts = useCallback(() => {
    for (const timer of timersRef.current.values()) {
      clearTimeout(timer);
    }
    timersRef.current.clear();
    setToasts([]);
  }, []);

  useEffect(() => {
    const activeTimers = timersRef.current;
    return () => {
      for (const timer of activeTimers.values()) {
        clearTimeout(timer);
      }
      activeTimers.clear();
    };
  }, []);

  const value = useMemo(
    () => ({ pushToast, dismissToast, clearToasts }),
    [pushToast, dismissToast, clearToasts],
  );

  return (
    <ToastContext.Provider value={value}>
      {children}
      <div
        aria-live="polite"
        aria-label="Thông báo hệ thống"
        className="pointer-events-none fixed inset-x-4 bottom-4 z-50 flex flex-col gap-2.5 sm:left-auto sm:right-4 sm:w-full sm:max-w-sm"
      >
        {toasts.map((item) => (
          <div
            key={item.id}
            role={item.tone === "error" ? "alert" : "status"}
            className={cn(
              "pointer-events-auto flex items-start justify-between gap-3 rounded-[var(--radius-card)] border px-4 py-3 shadow-elevated",
              TOAST_CLASSES[item.tone],
            )}
          >
            <div className="flex items-start gap-2.5 pt-0.5">
              <ToastGlyph tone={item.tone} />
              <div className="text-sm">
                {item.title && (
                  <p className="font-semibold text-text-primary">{item.title}</p>
                )}
                <p className="leading-relaxed text-text-muted">{item.message}</p>
              </div>
            </div>
            <IconButton
              preset="close"
              size="sm"
              variant="ghost"
              aria-label="Đóng thông báo"
              onClick={() => dismissToast(item.id)}
            />
          </div>
        ))}
      </div>
    </ToastContext.Provider>
  );
}

export function useToast(): ToastContextValue {
  const ctx = useContext(ToastContext);
  if (!ctx) {
    throw new Error("useToast must be used within a ToastProvider");
  }
  return ctx;
}

export function useOptionalToast(): ToastContextValue | null {
  return useContext(ToastContext);
}
