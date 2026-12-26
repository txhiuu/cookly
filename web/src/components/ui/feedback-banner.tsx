import { AlertCircle, CheckCircle2, Info, TriangleAlert } from "lucide-react";
import type { ReactNode } from "react";
import { cn } from "@/lib/cn";

export type FeedbackTone = "success" | "warning" | "error" | "info";

const TONE_CLASSES: Record<FeedbackTone, string> = {
  success: "border-sage/35 bg-sage-tint text-sage-ink",
  warning: "border-butter/80 bg-butter-tint text-on-butter",
  error: "border-danger/30 bg-danger-tint text-danger-ink",
  info: "border-border bg-surface-tint text-text-primary",
};

function ToneIcon({ tone }: { tone: FeedbackTone }) {
  switch (tone) {
    case "success":
      return <CheckCircle2 className="h-4.5 w-4.5 shrink-0" aria-hidden="true" />;
    case "warning":
      return <TriangleAlert className="h-4.5 w-4.5 shrink-0" aria-hidden="true" />;
    case "error":
      return <AlertCircle className="h-4.5 w-4.5 shrink-0" aria-hidden="true" />;
    case "info":
      return <Info className="h-4.5 w-4.5 shrink-0" aria-hidden="true" />;
  }
}

export interface FeedbackBannerProps {
  tone?: FeedbackTone;
  title?: string;
  message: string;
  action?: ReactNode;
  className?: string;
}

export function FeedbackBanner({
  tone = "info",
  title,
  message,
  action,
  className,
}: FeedbackBannerProps) {
  const role = tone === "error" || tone === "warning" ? "alert" : "status";

  return (
    <div
      role={role}
      className={cn(
        "flex flex-col gap-3 rounded-[var(--radius-control)] border px-4 py-3 text-sm sm:flex-row sm:items-center sm:justify-between",
        TONE_CLASSES[tone],
        className,
      )}
    >
      <div className="flex items-start gap-2.5">
        <span className="pt-0.5">
          <ToneIcon tone={tone} />
        </span>
        <div>
          {title && <p className="font-semibold">{title}</p>}
          <p className="leading-relaxed">{message}</p>
        </div>
      </div>
      {action && <div className="shrink-0">{action}</div>}
    </div>
  );
}
