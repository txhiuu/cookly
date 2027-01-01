"use client";

import {
  AlarmClockPlus,
  ArrowLeft,
  Check,
  ChevronLeft,
  ChevronRight,
  Lightbulb,
  Moon,
  RotateCcw,
  Sun,
  Users,
  Utensils,
  Volume2,
  VolumeX,
} from "lucide-react";
import Link from "next/link";
import { useCallback, useMemo, useState } from "react";
import { Badge } from "@/components/ui/badge";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { Checkbox } from "@/components/ui/checkbox";
import { CloudinaryImage } from "@/components/ui/cloudinary-image";
import { Container } from "@/components/ui/container";
import { EmptyState } from "@/components/ui/empty-state";
import { Select } from "@/components/ui/select";
import { useToast } from "@/components/ui/toast";
import { Heading } from "@/components/ui/typography";
import {
  buildServingsOptions,
  formatScaledIngredientMeasurement,
} from "@/features/cooking/cooking-scaling";
import {
  formatCountdownClock,
  type CookingTimerItem,
} from "@/features/cooking/cooking-timer-engine";
import { useCookingTimers } from "@/features/cooking/use-cooking-timers";
import { useScreenWakeLock } from "@/features/cooking/use-wake-lock";
import {
  buildRecipeDetailHref,
  groupIngredientsPreservingOrder,
  sanitizePublicMediaUrl,
} from "@/features/recipes/recipe-detail-helpers";
import type { CookingModeResponse } from "@/features/recipes/types";
import { cn } from "@/lib/cn";
import { CookingTimerDock } from "./CookingTimerDock";

export interface CookingModeViewProps {
  cookingMode: CookingModeResponse;
  /** Allows disabling initial auto-request or overriding behavior in specialized callers. */
  autoRequestWakeLock?: boolean;
}

export function CookingModeView({
  cookingMode,
  autoRequestWakeLock = true,
}: CookingModeViewProps) {
  const { pushToast } = useToast();
  const baseServings =
    cookingMode.servings >= 1 ? Math.round(cookingMode.servings) : 1;

  const servingsOptions = useMemo(
    () => buildServingsOptions(baseServings),
    [baseServings],
  );

  const [selectedServings, setSelectedServings] = useState<number>(baseServings);
  const [checkedIngredientIds, setCheckedIngredientIds] = useState<string[]>([]);
  const [activeStepIndex, setActiveStepIndex] = useState<number>(0);
  const [completedStepIds, setCompletedStepIds] = useState<string[]>([]);
  const [timerAnnouncement, setTimerAnnouncement] = useState<string>("");
  const [timerLimitWarning, setTimerLimitWarning] = useState<string | null>(null);

  const handleTimerCompleted = useCallback(
    (completedTimer: CookingTimerItem) => {
      setTimerAnnouncement(`Đã hết giờ cho ${completedTimer.label}`);
      pushToast({
        tone: "warning",
        title: "Hết giờ nấu",
        message: `${completedTimer.label} đã hoàn tất.`,
        durationMs: 7000,
      });
    },
    [pushToast],
  );

  const {
    timers,
    soundMuted,
    addTimer,
    addQuickTimer,
    startTimerById,
    pauseTimerById,
    resetTimerById,
    addMinuteById,
    deleteTimerById,
    toggleSoundMuted,
  } = useCookingTimers({
    onTimerCompleted: handleTimerCompleted,
  });

  const wakeLock = useScreenWakeLock({
    active: true,
    defaultEnabled: autoRequestWakeLock,
  });

  const steps = cookingMode.steps;
  const totalSteps = steps.length;
  const safeActiveIndex =
    totalSteps > 0 ? Math.min(Math.max(activeStepIndex, 0), totalSteps - 1) : 0;
  const activeStep = totalSteps > 0 ? steps[safeActiveIndex] : null;

  const ingredientGroups = useMemo(
    () => groupIngredientsPreservingOrder(cookingMode.ingredients),
    [cookingMode.ingredients],
  );

  const checkedSet = useMemo(
    () => new Set(checkedIngredientIds),
    [checkedIngredientIds],
  );
  const completedSet = useMemo(
    () => new Set(completedStepIds),
    [completedStepIds],
  );

  const detailHref =
    buildRecipeDetailHref(cookingMode.slug) ??
    buildRecipeDetailHref(cookingMode.recipeId) ??
    "/explore";

  const toggleIngredient = (id: string) => {
    setCheckedIngredientIds((prev) =>
      prev.includes(id) ? prev.filter((item) => item !== id) : [...prev, id],
    );
  };

  const toggleStepCompleted = (stepId: string) => {
    setCompletedStepIds((prev) =>
      prev.includes(stepId)
        ? prev.filter((item) => item !== stepId)
        : [...prev, stepId],
    );
  };

  const handleAddStepTimer = () => {
    if (
      !activeStep ||
      typeof activeStep.durationSeconds !== "number" ||
      activeStep.durationSeconds <= 0
    ) {
      return;
    }
    const label = activeStep.title?.trim()
      ? `Bước ${activeStep.stepNumber} · ${activeStep.title.trim()}`
      : `Bước ${activeStep.stepNumber}`;
    const result = addTimer({
      label,
      durationSeconds: activeStep.durationSeconds,
      stepNumber: activeStep.stepNumber,
      autoStart: true,
    });
    if (!result.ok) {
      setTimerLimitWarning(result.reason);
      return;
    }
    setTimerLimitWarning(null);
    setTimerAnnouncement(`Đã bắt đầu bộ đếm ${label}`);
  };

  const handleAddQuickTimer = () => {
    const result = addQuickTimer(300, "Hẹn giờ nhanh 5 phút");
    if (!result.ok) {
      setTimerLimitWarning(result.reason);
      return;
    }
    setTimerLimitWarning(null);
    setTimerAnnouncement("Đã thêm bộ đếm Hẹn giờ nhanh 5 phút");
  };

  const wakeLockLabel =
    wakeLock.status === "UNSUPPORTED"
      ? "Không hỗ trợ Wake Lock"
      : wakeLock.status === "ACTIVE"
        ? "Đang giữ sáng màn hình"
        : wakeLock.status === "REQUESTING"
          ? "Đang bật giữ sáng..."
          : wakeLock.status === "DENIED"
            ? "Chưa cấp quyền Wake Lock"
            : "Giữ sáng màn hình";

  return (
    <div className="bg-background py-6 sm:py-10">
      <Container>
        <div className="rounded-[var(--radius-panel)] border border-border bg-surface p-5 shadow-soft sm:p-7">
          {/* Header Bar */}
          <header className="flex flex-col gap-4 border-b border-border pb-5 lg:flex-row lg:items-end lg:justify-between">
            <div className="min-w-0">
              <p className="typo-section text-sage-ink">
                TRỢ LÝ VÀO BẾP · HẸN GIỜ ĐỘC LẬP
              </p>
              <Heading as="h1" variant="h1" className="mt-1.5">
                Chế độ Nấu Tập Trung: {cookingMode.title}
              </Heading>
              <p className="mt-1.5 text-sm text-text-muted tabular-nums">
                {cookingMode.totalTimeMinutes > 0
                  ? `Tổng thời gian ${cookingMode.totalTimeMinutes} phút · `
                  : ""}
                {totalSteps} bước nấu · Tải từ máy chủ Cookly
              </p>
            </div>

            <div className="flex flex-wrap items-center gap-2.5">
              <div className="flex items-center gap-2">
                <label
                  htmlFor="cooking-mode-servings"
                  className="inline-flex items-center gap-1.5 text-xs font-semibold whitespace-nowrap text-text-primary"
                >
                  <Users className="h-3.5 w-3.5 text-sage-ink" aria-hidden="true" />
                  <span>Khẩu phần</span>
                </label>
                <div className="w-28">
                  <Select
                    id="cooking-mode-servings"
                    value={String(selectedServings)}
                    onChange={(event) => {
                      const nextVal = Number(event.target.value);
                      if (Number.isFinite(nextVal) && nextVal >= 1) {
                        setSelectedServings(nextVal);
                      }
                    }}
                    className="min-h-11 py-2 text-xs font-semibold tabular-nums"
                  >
                    {servingsOptions.map((option) => (
                      <option key={option} value={String(option)}>
                        {option} phần
                      </option>
                    ))}
                  </Select>
                </div>
              </div>

              <Button
                type="button"
                variant={wakeLock.isActive ? "primary" : "outline"}
                size="sm"
                className="min-h-11"
                disabled={!wakeLock.isSupported}
                aria-pressed={wakeLock.isSupported ? wakeLock.isPreferredOn : undefined}
                leftIcon={
                  wakeLock.isActive ? (
                    <Sun className="h-4 w-4" />
                  ) : (
                    <Moon className="h-4 w-4" />
                  )
                }
                onClick={wakeLock.toggleWakeLock}
              >
                {wakeLockLabel}
              </Button>

              <Button
                type="button"
                variant="outline"
                size="sm"
                className="min-h-11"
                aria-pressed={soundMuted}
                leftIcon={
                  soundMuted ? (
                    <VolumeX className="h-4 w-4" />
                  ) : (
                    <Volume2 className="h-4 w-4" />
                  )
                }
                onClick={toggleSoundMuted}
              >
                {soundMuted ? "Đã tắt chuông" : "Bật chuông"}
              </Button>

              <Link
                href={detailHref}
                className={buttonVariants({
                  variant: "outline",
                  size: "sm",
                  className: "min-h-11",
                })}
              >
                <ArrowLeft className="h-4 w-4" aria-hidden="true" />
                <span>Thoát chế độ nấu</span>
              </Link>
            </div>
          </header>

          {wakeLock.errorMessage && (
            <div
              role="status"
              className="mt-4 rounded-[var(--radius-control)] border border-butter bg-butter-tint px-4 py-2.5 text-xs text-on-butter"
            >
              {wakeLock.errorMessage}
            </div>
          )}

          {/* 2-Column Cooking Workspace */}
          <div className="mt-6 grid gap-6 lg:grid-cols-[340px_minmax(0,1fr)] lg:items-start">
            {/* Left Sticky Ingredients Column */}
            <aside aria-label="Nguyên liệu theo khẩu phần">
              <Card variant="tint" className="lg:sticky lg:top-24">
                <CardContent className="space-y-4 p-5">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div className="flex items-center gap-2">
                      <Utensils
                        className="h-4.5 w-4.5 text-sage-ink"
                        aria-hidden="true"
                      />
                      <h2 className="font-serif text-lg font-semibold text-text-primary tabular-nums">
                        Nguyên liệu ({selectedServings} phần)
                      </h2>
                    </div>

                    {checkedIngredientIds.length > 0 && (
                      <Button
                        type="button"
                        variant="ghost"
                        size="sm"
                        className="min-h-11"
                        leftIcon={<RotateCcw className="h-3.5 w-3.5" />}
                        onClick={() => setCheckedIngredientIds([])}
                      >
                        Bỏ chọn
                      </Button>
                    )}
                  </div>

                  {cookingMode.ingredients.length === 0 ? (
                    <p className="text-sm text-text-muted">
                      Công thức chưa liệt kê nguyên liệu.
                    </p>
                  ) : (
                    <div className="space-y-4">
                      {ingredientGroups.map((group, idx) => (
                        <div
                          key={group.groupName ?? `cook-group-${idx}`}
                          className="space-y-2"
                        >
                          {group.groupName && (
                            <p className="typo-section border-b border-border pb-1 text-sage-ink">
                              {group.groupName}
                            </p>
                          )}
                          <ul className="space-y-2">
                            {group.items.map((item) => {
                              const isChecked = checkedSet.has(item.id);
                              const formattedQty =
                                formatScaledIngredientMeasurement(
                                  item.quantity,
                                  item.unit,
                                  baseServings,
                                  selectedServings,
                                );

                              return (
                                <li key={item.id}>
                                  <label
                                    htmlFor={`cooking-ing-${item.id}`}
                                    className={cn(
                                      "flex min-h-11 w-full cursor-pointer items-start justify-between gap-2.5 rounded-[var(--radius-control)] border px-3 py-2.5 transition-colors select-none",
                                      isChecked
                                        ? "border-sage/45 bg-sage-tint/55"
                                        : "border-border bg-surface hover:border-sage/50",
                                    )}
                                  >
                                    <span className="flex min-w-0 flex-1 items-start gap-2.5">
                                      <span className="pt-0.5">
                                        <Checkbox
                                          id={`cooking-ing-${item.id}`}
                                          checked={isChecked}
                                          onChange={() =>
                                            toggleIngredient(item.id)
                                          }
                                          aria-label={`Đã chuẩn bị ${item.ingredientName}`}
                                        />
                                      </span>
                                      <span className="min-w-0 text-sm leading-snug">
                                        <span
                                          className={cn(
                                            "font-medium",
                                            isChecked
                                              ? "text-text-muted line-through"
                                              : "text-text-primary",
                                          )}
                                        >
                                          {item.ingredientName}
                                        </span>
                                        {item.optional && (
                                          <span className="ml-1.5 text-xs text-text-muted">
                                            (tùy ý)
                                          </span>
                                        )}
                                      </span>
                                    </span>

                                    <span className="shrink-0 text-right text-sm font-semibold text-text-primary tabular-nums">
                                      {formattedQty ?? "tùy ý"}
                                    </span>
                                  </label>
                                </li>
                              );
                            })}
                          </ul>
                        </div>
                      ))}
                    </div>
                  )}
                </CardContent>
              </Card>
            </aside>

            {/* Right Main Focus Step + Client Timer Dock */}
            <div className="min-w-0 space-y-5">
              {totalSteps === 0 || !activeStep ? (
                <EmptyState
                  title="Công thức chưa có hướng dẫn từng bước"
                  description="Bạn vẫn có thể sử dụng bộ đếm thời gian độc lập bên dưới trong quá trình nấu."
                />
              ) : (
                <section
                  aria-label={`Bước ${activeStep.stepNumber} trên ${totalSteps}`}
                >
                  <Card variant="surface" className="border-2 border-terracotta/45">
                    <CardContent className="space-y-4 p-5 sm:p-6">
                      <div className="flex flex-wrap items-center justify-between gap-2.5">
                        <div className="flex flex-wrap items-center gap-2">
                          <Badge variant="sage" tabularNums>
                            Bước {activeStep.stepNumber}/{totalSteps}
                          </Badge>
                          {completedSet.has(activeStep.id) && (
                            <Badge variant="butter">Đã xong</Badge>
                          )}
                        </div>

                        {typeof activeStep.durationSeconds === "number" &&
                          activeStep.durationSeconds > 0 && (
                            <Button
                              type="button"
                              variant="secondary"
                              size="sm"
                              className="min-h-11 tabular-nums"
                              leftIcon={<AlarmClockPlus className="h-4 w-4" />}
                              onClick={handleAddStepTimer}
                            >
                              + Đặt hẹn giờ bước {activeStep.stepNumber} (
                              {formatCountdownClock(
                                activeStep.durationSeconds * 1_000,
                              )}
                              )
                            </Button>
                          )}
                      </div>

                      {activeStep.title && (
                        <h2 className="font-serif text-xl font-semibold text-text-primary sm:text-2xl">
                          {activeStep.title}
                        </h2>
                      )}

                      <p className="whitespace-pre-line font-serif text-lg leading-relaxed text-text-primary sm:text-xl">
                        {activeStep.instruction}
                      </p>

                      {activeStep.tip?.trim() && (
                        <div className="flex items-start gap-2.5 rounded-[var(--radius-control)] border border-sage/35 bg-sage-tint px-4 py-3 text-sm leading-relaxed text-sage-ink">
                          <Lightbulb
                            className="mt-0.5 h-4 w-4 shrink-0"
                            aria-hidden="true"
                          />
                          <p className="whitespace-pre-line">
                            <strong className="font-semibold">Mẹo bếp:</strong>{" "}
                            {activeStep.tip}
                          </p>
                        </div>
                      )}

                      {activeStep.images.length > 0 && (
                        <div className="grid gap-3 sm:grid-cols-2">
                          {activeStep.images
                            .filter((img) => Boolean(sanitizePublicMediaUrl(img.imageUrl)))
                            .map((img, idx) => (
                              <CloudinaryImage
                                key={img.id}
                                src={img.imageUrl}
                                alt={
                                  img.altText?.trim() ||
                                  `${cookingMode.title} — Bước ${activeStep.stepNumber} (${idx + 1})`
                                }
                                aspectRatio="16/9"
                                sizes="(max-width: 768px) 100vw, 400px"
                                fallbackLabel={`Ảnh bước ${activeStep.stepNumber}`}
                              />
                            ))}
                        </div>
                      )}

                      <div className="flex flex-wrap items-center justify-between gap-2.5 border-t border-border pt-4">
                        <Button
                          type="button"
                          variant="outline"
                          size="md"
                          className="min-h-11"
                          disabled={safeActiveIndex <= 0}
                          leftIcon={<ChevronLeft className="h-4 w-4" />}
                          onClick={() =>
                            setActiveStepIndex((prev) => Math.max(0, prev - 1))
                          }
                        >
                          Bước trước
                        </Button>

                        <Button
                          type="button"
                          variant={
                            completedSet.has(activeStep.id)
                              ? "primary"
                              : "outline"
                          }
                          size="md"
                          className="min-h-11"
                          aria-pressed={completedSet.has(activeStep.id)}
                          leftIcon={<Check className="h-4 w-4" />}
                          onClick={() => toggleStepCompleted(activeStep.id)}
                        >
                          {completedSet.has(activeStep.id)
                            ? "Đã hoàn thành bước"
                            : "Đánh dấu xong bước"}
                        </Button>

                        <Button
                          type="button"
                          variant="primary"
                          size="md"
                          className="min-h-11"
                          disabled={safeActiveIndex >= totalSteps - 1}
                          rightIcon={<ChevronRight className="h-4 w-4" />}
                          onClick={() =>
                            setActiveStepIndex((prev) =>
                              Math.min(totalSteps - 1, prev + 1),
                            )
                          }
                        >
                          Bước tiếp theo
                        </Button>
                      </div>
                    </CardContent>
                  </Card>
                </section>
              )}

              <CookingTimerDock
                timers={timers}
                announcement={timerAnnouncement}
                limitWarning={timerLimitWarning}
                onAddQuickTimer={handleAddQuickTimer}
                onStartOrResume={startTimerById}
                onPause={pauseTimerById}
                onAddMinute={addMinuteById}
                onReset={resetTimerById}
                onDelete={deleteTimerById}
              />
            </div>
          </div>
        </div>
      </Container>
    </div>
  );
}
