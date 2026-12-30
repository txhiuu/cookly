"use client";

import { Check, ChevronDown, ChevronUp } from "lucide-react";
import { useState } from "react";
import { Badge, StatusBadge, type StatusKind } from "@/components/ui/badge";
import { formatAdminRecipeDateTime } from "@/components/admin/admin-recipe-ui";
import {
  IMPORT_ACTION_META,
  IMPORT_BATCH_STATUS_META,
  IMPORT_ITEM_STATUS_META,
} from "@/features/admin/admin-imports-api";
import type {
  ImportBatchAction,
  ImportBatchDetailResponse,
  ImportBatchItemStatus,
  ImportBatchStatus,
  ImportIssue,
} from "@/features/admin/types";
import { cn } from "@/lib/cn";

export type ImportWizardStepId = 1 | 2 | 3 | 4;

export function ImportBatchStatusBadge({
  status,
  className,
}: {
  status: ImportBatchStatus;
  className?: string;
}) {
  return (
    <StatusBadge
      status={status as StatusKind}
      label={IMPORT_BATCH_STATUS_META[status]?.label ?? status}
      className={className}
    />
  );
}

export function ImportActionBadge({
  action,
  className,
}: {
  action: ImportBatchAction;
  className?: string;
}) {
  const meta = IMPORT_ACTION_META[action] ?? {
    label: action,
    variant: "outline" as const,
  };
  return (
    <Badge variant={meta.variant} className={className}>
      {meta.label}
    </Badge>
  );
}

export function ImportItemStatusBadge({
  status,
  className,
}: {
  status: ImportBatchItemStatus;
  className?: string;
}) {
  const meta = IMPORT_ITEM_STATUS_META[status] ?? {
    label: status,
    variant: "outline" as const,
  };
  return (
    <Badge variant={meta.variant} className={className}>
      {meta.label}
    </Badge>
  );
}

export function formatImportTimestamp(iso: string | null | undefined): string {
  return formatAdminRecipeDateTime(iso);
}

export function abbreviateBatchId(batchId: string): string {
  if (!batchId || batchId.length <= 13) {
    return batchId;
  }
  return `${batchId.slice(0, 8)}…${batchId.slice(-4)}`;
}

export function canStepBeVisited(
  stepId: ImportWizardStepId,
  batch: ImportBatchDetailResponse | null,
): boolean {
  if (stepId === 1) {
    return true;
  }
  if (!batch) {
    return false;
  }
  if (stepId === 2) {
    return true;
  }
  if (stepId === 3) {
    return batch.canConfirm && batch.status === "PREVIEWED";
  }
  return (
    batch.result !== null ||
    batch.status === "COMPLETED" ||
    batch.status === "FAILED" ||
    batch.status === "CANCELLED" ||
    batch.status === "EXPIRED" ||
    batch.status === "CONFIRMING"
  );
}

export function resolveDefaultStepForBatch(
  batch: ImportBatchDetailResponse,
): ImportWizardStepId {
  if (
    batch.status === "COMPLETED" ||
    batch.status === "FAILED" ||
    batch.status === "CANCELLED" ||
    batch.status === "EXPIRED" ||
    batch.status === "CONFIRMING"
  ) {
    return 4;
  }
  return 2;
}

const WIZARD_STEPS: readonly {
  id: ImportWizardStepId;
  title: string;
  subtitle: string;
}[] = [
  { id: 1, title: "Tải tệp ZIP & Mẫu", subtitle: "Chọn gói nén 4 sheet" },
  { id: 2, title: "Kiểm tra Preview", subtitle: "Rà soát lỗi & cảnh báo" },
  { id: 3, title: "Xác nhận Import", subtitle: "Cam kết & chạy giao dịch" },
  { id: 4, title: "Kết quả", subtitle: "Báo cáo & mở công thức" },
] as const;

export function ImportWizardStepper({
  currentStep,
  activeBatch,
  onSelectStep,
}: {
  currentStep: ImportWizardStepId;
  activeBatch: ImportBatchDetailResponse | null;
  onSelectStep: (step: ImportWizardStepId) => void;
}) {
  return (
    <nav
      aria-label="Tiến trình 4 bước Import Excel/ZIP"
      className="rounded-[var(--radius-card)] border border-border bg-surface p-3 shadow-soft sm:p-4"
    >
      <ol className="grid grid-cols-1 gap-2 sm:grid-cols-2 xl:grid-cols-4">
        {WIZARD_STEPS.map((step) => {
          const isCurrent = currentStep === step.id;
          const isCompleted =
            step.id < currentStep ||
            (currentStep === 4 && activeBatch?.status === "COMPLETED");
          const enabled = canStepBeVisited(step.id, activeBatch);

          return (
            <li key={step.id} className="min-w-0">
              <button
                type="button"
                disabled={!enabled}
                aria-current={isCurrent ? "step" : undefined}
                onClick={() => {
                  if (enabled) {
                    onSelectStep(step.id);
                  }
                }}
                className={cn(
                  "flex min-h-11 w-full items-center gap-3 rounded-[var(--radius-control)] border px-3 py-2.5 text-left transition-colors",
                  "focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta",
                  "disabled:cursor-not-allowed disabled:opacity-55",
                  isCurrent
                    ? "border-sage bg-sage-tint text-sage-ink"
                    : enabled
                      ? "border-border bg-surface text-text-primary hover:bg-surface-tint"
                      : "border-border/70 bg-surface-tint/60 text-text-muted",
                )}
              >
                <span
                  aria-hidden="true"
                  className={cn(
                    "flex h-7 w-7 shrink-0 items-center justify-center rounded-full text-xs font-bold tabular-nums",
                    isCurrent
                      ? "bg-action-primary text-on-action-primary"
                      : isCompleted
                        ? "border border-sage/40 bg-sage-tint text-sage-ink"
                        : "border border-border bg-surface text-text-secondary",
                  )}
                >
                  {isCompleted && !isCurrent ? (
                    <Check className="h-3.5 w-3.5" />
                  ) : (
                    step.id
                  )}
                </span>
                <span className="min-w-0 flex-1">
                  <span className="block truncate text-sm font-semibold">
                    {step.title}
                  </span>
                  <span className="block truncate text-xs text-text-muted">
                    {step.subtitle}
                  </span>
                </span>
              </button>
            </li>
          );
        })}
      </ol>
    </nav>
  );
}

export function formatIssueLocation(issue: ImportIssue): string {
  const parts: string[] = [issue.sheet];
  if (typeof issue.rowNumber === "number" && issue.rowNumber > 0) {
    parts.push(`Dòng ${issue.rowNumber}`);
  }
  if (issue.column) {
    parts.push(`Cột ${issue.column}`);
  }
  return parts.join(" • ");
}

export function ImportIssueList({
  issues,
  tone,
  collapsibleThreshold = 6,
}: {
  issues: readonly ImportIssue[];
  tone: "error" | "warning";
  collapsibleThreshold?: number;
}) {
  const [expanded, setExpanded] = useState(false);

  if (issues.length === 0) {
    return null;
  }

  const shouldCollapse = issues.length > collapsibleThreshold;
  const visibleIssues =
    shouldCollapse && !expanded
      ? issues.slice(0, collapsibleThreshold)
      : issues;

  return (
    <div className="space-y-2">
      <ul className="space-y-1.5">
        {visibleIssues.map((issue, idx) => (
          <li
            key={`${issue.code}-${issue.sheet}-${issue.rowNumber ?? "x"}-${issue.column ?? "c"}-${idx}`}
            className={cn(
              "rounded-[var(--radius-control)] border px-3 py-2 text-xs leading-relaxed",
              tone === "error"
                ? "border-danger/25 bg-danger-tint/70 text-danger-ink"
                : "border-butter/70 bg-butter-tint/80 text-on-butter",
            )}
          >
            <div className="flex flex-wrap items-center gap-1.5">
              <span className="font-mono font-semibold">
                {formatIssueLocation(issue)}
              </span>
              <code className="rounded bg-surface/80 px-1.5 py-0.5 text-[11px] font-medium text-text-primary">
                {issue.code}
              </code>
            </div>
            <p className="mt-1 break-words text-xs">{issue.message}</p>
          </li>
        ))}
      </ul>

      {shouldCollapse && (
        <button
          type="button"
          onClick={() => setExpanded((prev) => !prev)}
          className="inline-flex min-h-11 items-center gap-1.5 rounded-[var(--radius-control)] border border-border bg-surface px-3 py-1.5 text-xs font-semibold text-text-primary hover:bg-surface-tint focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta"
        >
          {expanded ? (
            <>
              <ChevronUp className="h-3.5 w-3.5" aria-hidden="true" />
              <span>Thu gọn bớt</span>
            </>
          ) : (
            <>
              <ChevronDown className="h-3.5 w-3.5" aria-hidden="true" />
              <span>
                Xem thêm {issues.length - collapsibleThreshold}{" "}
                {tone === "error" ? "lỗi" : "cảnh báo"}
              </span>
            </>
          )}
        </button>
      )}
    </div>
  );
}
