"use client";

import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import {
  addTimeToTimer,
  createCookingTimer,
  DEFAULT_QUICK_TIMER_SECONDS,
  MAX_CONCURRENT_TIMERS,
  pauseTimer,
  resetTimer,
  startOrResumeTimer,
  syncCookingTimers,
  TIMER_INCREMENT_SECONDS,
  type CookingTimerItem,
} from "./cooking-timer-engine";

const TIMER_TICK_INTERVAL_MS = 250;

export interface AddTimerParams {
  label: string;
  durationSeconds: number;
  stepNumber?: number | null;
  autoStart?: boolean;
}

export interface UseCookingTimersOptions {
  onTimerCompleted?: (completedTimer: CookingTimerItem) => void;
}

function getAudioContextConstructor(): (new () => AudioContext) | null {
  if (typeof window === "undefined") {
    return null;
  }
  const win = window as Window & { webkitAudioContext?: typeof AudioContext };
  return window.AudioContext ?? win.webkitAudioContext ?? null;
}

export function useCookingTimers(options: UseCookingTimersOptions = {}) {
  const [timers, setTimers] = useState<CookingTimerItem[]>([]);
  const [soundMuted, setSoundMuted] = useState(false);

  const timersRef = useRef<CookingTimerItem[]>([]);
  const soundMutedRef = useRef(false);
  const counterRef = useRef(0);
  const onTimerCompletedRef = useRef(options.onTimerCompleted);
  const audioContextRef = useRef<AudioContext | null>(null);
  const baseTitleRef = useRef<string | null>(null);

  useEffect(() => {
    onTimerCompletedRef.current = options.onTimerCompleted;
  }, [options.onTimerCompleted]);

  useEffect(() => {
    soundMutedRef.current = soundMuted;
  }, [soundMuted]);

  const commitTimers = useCallback((nextTimers: CookingTimerItem[]) => {
    timersRef.current = nextTimers;
    setTimers(nextTimers);
  }, []);

  const restoreDocumentTitleIfIdle = useCallback((list: readonly CookingTimerItem[]) => {
    if (typeof document === "undefined") {
      return;
    }
    const anyDone = list.some((t) => t.status === "DONE");
    if (!anyDone && baseTitleRef.current !== null) {
      document.title = baseTitleRef.current;
      baseTitleRef.current = null;
    }
  }, []);

  const playCompletionChime = useCallback(() => {
    if (soundMutedRef.current) {
      return;
    }
    const Ctor = getAudioContextConstructor();
    if (!Ctor) {
      return;
    }
    try {
      if (!audioContextRef.current) {
        audioContextRef.current = new Ctor();
      }
      const ctx = audioContextRef.current;
      if (ctx.state === "suspended" && typeof ctx.resume === "function") {
        void ctx.resume().catch(() => {});
      }
      const now = ctx.currentTime;
      [660, 880].forEach((freq, idx) => {
        const osc = ctx.createOscillator();
        const gain = ctx.createGain();
        osc.type = "sine";
        osc.frequency.setValueAtTime(freq, now + idx * 0.16);
        gain.gain.setValueAtTime(0.08, now + idx * 0.16);
        gain.gain.exponentialRampToValueAtTime(0.001, now + idx * 0.16 + 0.28);
        osc.connect(gain);
        gain.connect(ctx.destination);
        osc.start(now + idx * 0.16);
        osc.stop(now + idx * 0.16 + 0.3);
      });
    } catch {
      // Audio playback must never break timer transitions on restricted browsers.
    }
  }, []);

  const notifyCompletions = useCallback(
    (completedTimers: readonly CookingTimerItem[]) => {
      if (completedTimers.length === 0) {
        return;
      }
      playCompletionChime();
      const latest = completedTimers[completedTimers.length - 1];
      if (typeof document !== "undefined") {
        if (baseTitleRef.current === null) {
          baseTitleRef.current = document.title;
        }
        document.title = `Xong: ${latest.label} — Cookly`;
      }
      for (const completed of completedTimers) {
        onTimerCompletedRef.current?.(completed);
      }
    },
    [playCompletionChime],
  );

  const syncNow = useCallback(() => {
    const nowMs = Date.now();
    const { timers: updated, newlyCompleted, hasChanged } = syncCookingTimers(
      timersRef.current,
      nowMs,
    );
    if (hasChanged) {
      commitTimers(updated);
    }
    if (newlyCompleted.length > 0) {
      notifyCompletions(newlyCompleted);
    }
  }, [commitTimers, notifyCompletions]);

  const hasRunningTimers = useMemo(
    () => timers.some((t) => t.status === "RUNNING"),
    [timers],
  );

  useEffect(() => {
    if (!hasRunningTimers) {
      return;
    }

    const intervalId = setInterval(() => {
      syncNow();
    }, TIMER_TICK_INTERVAL_MS);

    const handleVisibilityChange = () => {
      if (typeof document !== "undefined" && document.visibilityState === "visible") {
        syncNow();
      }
    };
    const handleFocus = () => {
      syncNow();
    };

    if (typeof document !== "undefined") {
      document.addEventListener("visibilitychange", handleVisibilityChange);
    }
    if (typeof window !== "undefined") {
      window.addEventListener("focus", handleFocus);
    }

    return () => {
      clearInterval(intervalId);
      if (typeof document !== "undefined") {
        document.removeEventListener("visibilitychange", handleVisibilityChange);
      }
      if (typeof window !== "undefined") {
        window.removeEventListener("focus", handleFocus);
      }
    };
  }, [hasRunningTimers, syncNow]);

  useEffect(() => {
    return () => {
      if (typeof document !== "undefined" && baseTitleRef.current !== null) {
        document.title = baseTitleRef.current;
        baseTitleRef.current = null;
      }
      const ctx = audioContextRef.current;
      audioContextRef.current = null;
      if (ctx && typeof ctx.close === "function") {
        void ctx.close().catch(() => {});
      }
    };
  }, []);

  const addTimer = useCallback(
    (params: AddTimerParams): { ok: true; timer: CookingTimerItem } | { ok: false; reason: string } => {
      if (timersRef.current.length >= MAX_CONCURRENT_TIMERS) {
        return {
          ok: false,
          reason: `Chỉ hỗ trợ tối đa ${MAX_CONCURRENT_TIMERS} bộ đếm cùng lúc để tránh rối màn hình bếp.`,
        };
      }
      counterRef.current += 1;
      const timer = createCookingTimer({
        id: `cooking-timer-${counterRef.current}`,
        label: params.label,
        durationSeconds: params.durationSeconds,
        stepNumber: params.stepNumber,
        autoStart: params.autoStart,
        nowMs: Date.now(),
      });
      const next = [...timersRef.current, timer];
      commitTimers(next);
      return { ok: true, timer };
    },
    [commitTimers],
  );

  const addQuickTimer = useCallback(
    (durationSeconds: number = DEFAULT_QUICK_TIMER_SECONDS, label = "Hẹn giờ nhanh 5 phút") =>
      addTimer({
        label,
        durationSeconds,
        stepNumber: null,
        autoStart: false,
      }),
    [addTimer],
  );

  const startTimerById = useCallback(
    (id: string) => {
      const nowMs = Date.now();
      const next = timersRef.current.map((t) =>
        t.id === id ? startOrResumeTimer(t, nowMs) : t,
      );
      commitTimers(next);
      restoreDocumentTitleIfIdle(next);
    },
    [commitTimers, restoreDocumentTitleIfIdle],
  );

  const pauseTimerById = useCallback(
    (id: string) => {
      const nowMs = Date.now();
      let pausedToDone: CookingTimerItem | null = null;
      const next = timersRef.current.map((t) => {
        if (t.id !== id) {
          return t;
        }
        const updated = pauseTimer(t, nowMs);
        if (updated.status === "DONE" && !updated.completedAnnounced) {
          pausedToDone = { ...updated, completedAnnounced: true };
          return pausedToDone;
        }
        return updated;
      });
      commitTimers(next);
      if (pausedToDone) {
        notifyCompletions([pausedToDone]);
      }
    },
    [commitTimers, notifyCompletions],
  );

  const resetTimerById = useCallback(
    (id: string) => {
      const next = timersRef.current.map((t) =>
        t.id === id ? resetTimer(t) : t,
      );
      commitTimers(next);
      restoreDocumentTitleIfIdle(next);
    },
    [commitTimers, restoreDocumentTitleIfIdle],
  );

  const addMinuteById = useCallback(
    (id: string, deltaSeconds: number = TIMER_INCREMENT_SECONDS) => {
      const nowMs = Date.now();
      const next = timersRef.current.map((t) =>
        t.id === id ? addTimeToTimer(t, deltaSeconds * 1_000, nowMs) : t,
      );
      commitTimers(next);
      restoreDocumentTitleIfIdle(next);
    },
    [commitTimers, restoreDocumentTitleIfIdle],
  );

  const deleteTimerById = useCallback(
    (id: string) => {
      const next = timersRef.current.filter((t) => t.id !== id);
      commitTimers(next);
      restoreDocumentTitleIfIdle(next);
    },
    [commitTimers, restoreDocumentTitleIfIdle],
  );

  const toggleSoundMuted = useCallback(() => {
    setSoundMuted((prev) => !prev);
  }, []);

  return {
    timers,
    soundMuted,
    hasRunningTimers,
    addTimer,
    addQuickTimer,
    startTimerById,
    pauseTimerById,
    resetTimerById,
    addMinuteById,
    deleteTimerById,
    toggleSoundMuted,
    syncNow,
  };
}
