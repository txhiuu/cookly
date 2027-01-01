export const DEFAULT_QUICK_TIMER_SECONDS = 300;
export const TIMER_INCREMENT_SECONDS = 60;
export const MAX_CONCURRENT_TIMERS = 12;
export const MIN_TIMER_DURATION_MS = 1_000;
export const MAX_TIMER_DURATION_MS = 24 * 60 * 60 * 1_000;

export type CookingTimerStatus = "IDLE" | "RUNNING" | "PAUSED" | "DONE";

export interface CookingTimerItem {
  readonly id: string;
  readonly label: string;
  readonly stepNumber: number | null;
  readonly initialDurationMs: number;
  readonly remainingMs: number;
  readonly status: CookingTimerStatus;
  readonly targetEndEpochMs: number | null;
  readonly completedAnnounced: boolean;
}

export interface CreateCookingTimerInput {
  id: string;
  label: string;
  durationSeconds: number;
  stepNumber?: number | null;
  autoStart?: boolean;
  nowMs?: number;
}

export function clampTimerDurationMs(rawDurationMs: number): number {
  if (!Number.isFinite(rawDurationMs)) {
    return DEFAULT_QUICK_TIMER_SECONDS * 1_000;
  }
  return Math.min(
    MAX_TIMER_DURATION_MS,
    Math.max(MIN_TIMER_DURATION_MS, Math.round(rawDurationMs)),
  );
}

export function createCookingTimer(
  input: CreateCookingTimerInput,
): CookingTimerItem {
  const nowMs = input.nowMs ?? Date.now();
  const initialDurationMs = clampTimerDurationMs(input.durationSeconds * 1_000);
  const autoStart = Boolean(input.autoStart);

  return {
    id: input.id,
    label: input.label.trim() || "Bộ đếm nấu ăn",
    stepNumber:
      typeof input.stepNumber === "number" && Number.isInteger(input.stepNumber)
        ? input.stepNumber
        : null,
    initialDurationMs,
    remainingMs: initialDurationMs,
    status: autoStart ? "RUNNING" : "IDLE",
    targetEndEpochMs: autoStart ? nowMs + initialDurationMs : null,
    completedAnnounced: false,
  };
}

/**
 * Computes authoritative remaining time relative to `targetEndEpochMs` when running.
 */
export function getRemainingMsAt(
  timer: CookingTimerItem,
  nowMs: number = Date.now(),
): number {
  if (timer.status === "RUNNING" && timer.targetEndEpochMs !== null) {
    return Math.max(0, timer.targetEndEpochMs - nowMs);
  }
  return Math.max(0, timer.remainingMs);
}

export function startOrResumeTimer(
  timer: CookingTimerItem,
  nowMs: number = Date.now(),
): CookingTimerItem {
  if (timer.status === "RUNNING") {
    return timer;
  }
  const effectiveRemaining =
    timer.status === "DONE" ? timer.initialDurationMs : timer.remainingMs;
  if (effectiveRemaining <= 0) {
    return timer;
  }
  return {
    ...timer,
    remainingMs: effectiveRemaining,
    status: "RUNNING",
    targetEndEpochMs: nowMs + effectiveRemaining,
    completedAnnounced: false,
  };
}

export function pauseTimer(
  timer: CookingTimerItem,
  nowMs: number = Date.now(),
): CookingTimerItem {
  if (timer.status !== "RUNNING" || timer.targetEndEpochMs === null) {
    return timer;
  }
  const remaining = Math.max(0, timer.targetEndEpochMs - nowMs);
  if (remaining === 0) {
    return {
      ...timer,
      remainingMs: 0,
      status: "DONE",
      targetEndEpochMs: null,
    };
  }
  return {
    ...timer,
    remainingMs: remaining,
    status: "PAUSED",
    targetEndEpochMs: null,
  };
}

export function resetTimer(timer: CookingTimerItem): CookingTimerItem {
  return {
    ...timer,
    remainingMs: timer.initialDurationMs,
    status: "IDLE",
    targetEndEpochMs: null,
    completedAnnounced: false,
  };
}

export function addTimeToTimer(
  timer: CookingTimerItem,
  deltaMs: number = TIMER_INCREMENT_SECONDS * 1_000,
  nowMs: number = Date.now(),
): CookingTimerItem {
  const safeDelta = Number.isFinite(deltaMs) && deltaMs > 0 ? Math.round(deltaMs) : 0;
  if (safeDelta <= 0) {
    return timer;
  }

  if (timer.status === "RUNNING" && timer.targetEndEpochMs !== null) {
    const currentRemaining = Math.max(0, timer.targetEndEpochMs - nowMs);
    const updatedRemaining = Math.min(
      MAX_TIMER_DURATION_MS,
      currentRemaining + safeDelta,
    );
    return {
      ...timer,
      remainingMs: updatedRemaining,
      targetEndEpochMs: nowMs + updatedRemaining,
      completedAnnounced: false,
    };
  }

  if (timer.status === "DONE") {
    const updatedRemaining = Math.min(MAX_TIMER_DURATION_MS, safeDelta);
    return {
      ...timer,
      remainingMs: updatedRemaining,
      status: "PAUSED",
      targetEndEpochMs: null,
      completedAnnounced: false,
    };
  }

  const updatedRemaining = Math.min(
    MAX_TIMER_DURATION_MS,
    Math.max(0, timer.remainingMs) + safeDelta,
  );
  return {
    ...timer,
    remainingMs: updatedRemaining,
    completedAnnounced: false,
  };
}

export interface SyncCookingTimersResult {
  readonly timers: CookingTimerItem[];
  readonly newlyCompleted: CookingTimerItem[];
  readonly hasChanged: boolean;
}

/**
 * Synchronizes all running timers against `nowMs` (`targetEndEpochMs - nowMs`).
 * Guarantees `RUNNING -> DONE` completion emits at most once per cycle even after
 * throttled background callbacks or visibility restoration.
 */
export function syncCookingTimers(
  timers: readonly CookingTimerItem[],
  nowMs: number = Date.now(),
): SyncCookingTimersResult {
  let hasChanged = false;
  const newlyCompleted: CookingTimerItem[] = [];

  const updated = timers.map((timer) => {
    if (timer.status !== "RUNNING" || timer.targetEndEpochMs === null) {
      return timer;
    }

    const remaining = Math.max(0, timer.targetEndEpochMs - nowMs);
    if (remaining === 0) {
      const doneTimer: CookingTimerItem = {
        ...timer,
        remainingMs: 0,
        status: "DONE",
        targetEndEpochMs: null,
        completedAnnounced: true,
      };
      hasChanged = true;
      if (!timer.completedAnnounced) {
        newlyCompleted.push(doneTimer);
      }
      return doneTimer;
    }

    if (remaining !== timer.remainingMs) {
      hasChanged = true;
      return {
        ...timer,
        remainingMs: remaining,
      };
    }

    return timer;
  });

  return {
    timers: updated,
    newlyCompleted,
    hasChanged,
  };
}

export function formatCountdownClock(remainingMs: number): string {
  const safeMs = Math.max(0, Number.isFinite(remainingMs) ? remainingMs : 0);
  const totalSeconds = Math.ceil(safeMs / 1_000);
  const hours = Math.floor(totalSeconds / 3_600);
  const minutes = Math.floor((totalSeconds % 3_600) / 60);
  const seconds = totalSeconds % 60;

  if (hours > 0) {
    return `${hours}:${String(minutes).padStart(2, "0")}:${String(seconds).padStart(2, "0")}`;
  }
  return `${String(minutes).padStart(2, "0")}:${String(seconds).padStart(2, "0")}`;
}
