"use client";

import { AlarmClock, Play, Pause, Plus, RotateCcw, Trash2 } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import {
  formatCountdownClock,
  type CookingTimerItem,
} from "@/features/cooking/cooking-timer-engine";
import { cn } from "@/lib/cn";

export interface CookingTimerDockProps {
  timers: readonly CookingTimerItem[];
  announcement: string;
  limitWarning?: string | null;
  onAddQuickTimer: () => void;
  onStartOrResume: (id: string) => void;
  onPause: (id: string) => void;
  onAddMinute: (id: string) => void;
  onReset: (id: string) => void;
  onDelete: (id: string) => void;
}

function getTimerStatusBadge(timer: CookingTimerItem): {
  label: string;
  variant: "butter" | "sage" | "outline";
} {
  switch (timer.status) {
    case "DONE":
      return { label: "Hoàn tất!", variant: "butter" };
    case "RUNNING":
      return { label: "Đang chạy", variant: "sage" };
    case "PAUSED":
      return { label: "Tạm dừng", variant: "outline" };
    case "IDLE":
      return { label: "Sẵn sàng", variant: "outline" };
  }
}

export function CookingTimerDock({
  timers,
  announcement,
  limitWarning,
  onAddQuickTimer,
  onStartOrResume,
  onPause,
  onAddMinute,
  onReset,
  onDelete,
}: CookingTimerDockProps) {
  return (
    <section aria-labelledby="cooking-timer-dock-heading">
      <Card variant="tint" className="shadow-soft">
        <CardContent className="space-y-4 p-5 sm:p-6">
          <div className="flex flex-wrap items-start justify-between gap-3">
            <div className="min-w-0">
              <div className="flex items-center gap-2">
                <AlarmClock
                  className="h-4.5 w-4.5 shrink-0 text-terracotta-ink"
                  aria-hidden="true"
                />
                <h2
                  id="cooking-timer-dock-heading"
                  className="font-sans text-base font-semibold text-text-primary"
                >
                  Bộ đếm thời gian độc lập (Client-Side Time-Based)
                </h2>
              </div>
              <p className="mt-1 text-xs leading-relaxed text-text-muted">
                Chạy hoàn toàn trên trình duyệt, dùng mốc tuyệt đối{" "}
                <code className="rounded bg-surface px-1.5 py-0.5 text-[11px] text-text-primary">
                  targetEndEpochMs
                </code>{" "}
                nên không bị trễ khi chuyển tab nền.
              </p>
            </div>

            <Button
              type="button"
              variant="outline"
              size="sm"
              className="min-h-11 shrink-0"
              leftIcon={<Plus className="h-4 w-4" />}
              onClick={onAddQuickTimer}
            >
              Timer 5 phút
            </Button>
          </div>

          <p className="rounded-[var(--radius-control)] border border-border bg-surface px-3.5 py-2.5 text-xs leading-relaxed text-text-muted">
            <strong className="text-text-primary">Lưu ý nền tảng Web:</strong>{" "}
            Âm báo hoàn tất chỉ kích hoạt một lần và chỉ bảo đảm khi
            tab/trình duyệt còn mở (trình duyệt hoặc hệ điều hành có thể tắt âm
            thanh nếu tab bị đóng hoặc dừng tiến trình nền).
          </p>

          {limitWarning && (
            <p
              role="status"
              className="rounded-[var(--radius-control)] border border-butter bg-butter-tint px-3.5 py-2 text-xs font-medium text-on-butter"
            >
              {limitWarning}
            </p>
          )}

          <div
            role="status"
            aria-live="polite"
            className="sr-only"
          >
            {announcement}
          </div>

          {timers.length === 0 ? (
            <p className="rounded-[var(--radius-control)] border border-dashed border-border bg-surface/65 px-4 py-4 text-sm text-text-muted">
              Chưa có bộ đếm nào. Nhấn nút{" "}
              <span className="font-medium text-text-primary">
                + Đặt hẹn giờ bước
              </span>{" "}
              trên bước nấu hoặc{" "}
              <span className="font-medium text-text-primary">
                Timer 5 phút
              </span>{" "}
              để bắt đầu.
            </p>
          ) : (
            <div
              data-testid="cooking-timer-grid"
              className="grid grid-cols-[repeat(auto-fit,minmax(250px,1fr))] gap-3"
            >
              {timers.map((timer) => {
                const isDone = timer.status === "DONE";
                const isRunning = timer.status === "RUNNING";
                const statusMeta = getTimerStatusBadge(timer);
                const startButtonLabel =
                  timer.status === "PAUSED" ? "Tiếp tục" : "Bắt đầu";

                return (
                  <div
                    key={timer.id}
                    data-timer-id={timer.id}
                    data-timer-status={timer.status}
                    className={cn(
                      "flex flex-col justify-between gap-3 rounded-[var(--radius-control)] border p-4 transition-colors",
                      isDone
                        ? "border-butter bg-butter-tint"
                        : isRunning
                          ? "border-sage/55 bg-surface shadow-soft"
                          : "border-border bg-surface",
                    )}
                  >
                    <div className="flex items-start justify-between gap-2">
                      <strong className="line-clamp-2 text-sm font-semibold text-text-primary">
                        {timer.label}
                      </strong>
                      <Badge variant={statusMeta.variant} className="shrink-0">
                        {statusMeta.label}
                      </Badge>
                    </div>

                    <div
                      data-testid={`timer-clock-${timer.id}`}
                      className="font-sans text-3xl font-bold tracking-tight text-text-primary tabular-nums"
                    >
                      {formatCountdownClock(timer.remainingMs)}
                    </div>

                    <div className="flex flex-wrap items-center gap-2">
                      {isRunning ? (
                        <Button
                          type="button"
                          variant="outline"
                          size="sm"
                          className="min-h-11"
                          leftIcon={<Pause className="h-3.5 w-3.5" />}
                          onClick={() => onPause(timer.id)}
                          aria-label={`Tạm dừng ${timer.label}`}
                        >
                          Tạm dừng
                        </Button>
                      ) : (
                        <Button
                          type="button"
                          variant="primary"
                          size="sm"
                          className="min-h-11"
                          leftIcon={<Play className="h-3.5 w-3.5" />}
                          onClick={() => onStartOrResume(timer.id)}
                          aria-label={`${startButtonLabel} ${timer.label}`}
                        >
                          {startButtonLabel}
                        </Button>
                      )}

                      <Button
                        type="button"
                        variant="outline"
                        size="sm"
                        className="min-h-11 tabular-nums"
                        onClick={() => onAddMinute(timer.id)}
                        aria-label={`Cộng 1 phút cho ${timer.label}`}
                      >
                        +1 phút
                      </Button>

                      <Button
                        type="button"
                        variant="outline"
                        size="sm"
                        className="min-h-11"
                        leftIcon={<RotateCcw className="h-3.5 w-3.5" />}
                        onClick={() => onReset(timer.id)}
                        aria-label={`Đặt lại ${timer.label}`}
                      >
                        Đặt lại
                      </Button>

                      <Button
                        type="button"
                        variant="outline"
                        size="sm"
                        className="min-h-11 border-danger/35 text-danger-ink hover:bg-danger-tint"
                        leftIcon={<Trash2 className="h-3.5 w-3.5" />}
                        onClick={() => onDelete(timer.id)}
                        aria-label={`Xóa đồng hồ ${timer.label}`}
                      >
                        Xóa
                      </Button>
                    </div>
                  </div>
                );
              })}
            </div>
          )}
        </CardContent>
      </Card>
    </section>
  );
}
