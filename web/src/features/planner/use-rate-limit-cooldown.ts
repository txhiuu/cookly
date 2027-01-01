"use client";

import { useCallback, useEffect, useState } from "react";

/**
 * Enforces client-side Retry-After cooldowns after HTTP 429 RATE_LIMIT_EXCEEDED responses
 * to prevent repeated submissions while keeping user inputs intact.
 */
export function useRateLimitCooldown() {
  const [secondsRemaining, setSecondsRemaining] = useState(0);

  useEffect(() => {
    if (secondsRemaining <= 0) {
      return;
    }
    const timer = window.setInterval(() => {
      setSecondsRemaining((prev) => (prev <= 1 ? 0 : prev - 1));
    }, 1000);
    return () => window.clearInterval(timer);
  }, [secondsRemaining]);

  const startCooldown = useCallback((retryAfterSeconds: number | null) => {
    const safeSeconds =
      typeof retryAfterSeconds === "number" && Number.isFinite(retryAfterSeconds)
        ? Math.max(1, Math.min(300, Math.ceil(retryAfterSeconds)))
        : 5;
    setSecondsRemaining(safeSeconds);
  }, []);

  const resetCooldown = useCallback(() => {
    setSecondsRemaining(0);
  }, []);

  return {
    secondsRemaining,
    isCoolingDown: secondsRemaining > 0,
    startCooldown,
    resetCooldown,
  };
}
