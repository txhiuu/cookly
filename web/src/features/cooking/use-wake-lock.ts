"use client";

import { useCallback, useEffect, useRef, useState, useSyncExternalStore } from "react";

export type ScreenWakeLockStatus =
  | "UNSUPPORTED"
  | "INACTIVE"
  | "REQUESTING"
  | "ACTIVE"
  | "DENIED";

interface WakeLockSentinelLike {
  released?: boolean;
  release: () => Promise<void>;
  addEventListener?: (type: "release", listener: () => void) => void;
  removeEventListener?: (type: "release", listener: () => void) => void;
}

interface NavigatorWithWakeLock {
  wakeLock?: {
    request: (type: "screen") => Promise<WakeLockSentinelLike>;
  };
}

function getWakeLockApi(): NavigatorWithWakeLock["wakeLock"] | null {
  if (typeof navigator === "undefined") {
    return null;
  }
  const nav = navigator as Navigator & NavigatorWithWakeLock;
  if (!nav.wakeLock || typeof nav.wakeLock.request !== "function") {
    return null;
  }
  return nav.wakeLock;
}

const emptySubscribe = () => () => {};
const getWakeLockSupportedClientSnapshot = () => Boolean(getWakeLockApi());
const getWakeLockSupportedServerSnapshot = () => false;

export interface UseScreenWakeLockOptions {
  /** Wake Lock is only active while Cooking Mode itself is mounted/open. */
  active: boolean;
  /** Initial user preference when entering Cooking Mode (gracefully falls back if denied/unsupported). */
  defaultEnabled?: boolean;
}

export function useScreenWakeLock({
  active,
  defaultEnabled = true,
}: UseScreenWakeLockOptions) {
  const isSupported = useSyncExternalStore(
    emptySubscribe,
    getWakeLockSupportedClientSnapshot,
    getWakeLockSupportedServerSnapshot,
  );
  const [isPreferredOn, setIsPreferredOn] = useState(defaultEnabled);
  const [status, setStatus] = useState<ScreenWakeLockStatus>("INACTIVE");
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  const sentinelRef = useRef<WakeLockSentinelLike | null>(null);
  const releaseListenerRef = useRef<(() => void) | null>(null);
  const mountedRef = useRef(true);
  const activeDesiredRef = useRef(false);
  const requestSeqRef = useRef(0);

  const detachAndReleaseSentinel = useCallback(async () => {
    const sentinel = sentinelRef.current;
    sentinelRef.current = null;
    const listener = releaseListenerRef.current;
    releaseListenerRef.current = null;

    if (sentinel) {
      if (listener && typeof sentinel.removeEventListener === "function") {
        sentinel.removeEventListener("release", listener);
      }
      if (!sentinel.released) {
        try {
          await sentinel.release();
        } catch {
          // Sentinel may already be released by browser lifecycle.
        }
      }
    }
  }, []);

  const acquireWakeLock = useCallback(async () => {
    const wakeLockApi = getWakeLockApi();
    if (!wakeLockApi) {
      if (mountedRef.current) {
        setStatus("UNSUPPORTED");
        setErrorMessage(null);
      }
      return;
    }

    if (!activeDesiredRef.current) {
      return;
    }

    if (sentinelRef.current && !sentinelRef.current.released) {
      if (mountedRef.current) {
        setStatus("ACTIVE");
        setErrorMessage(null);
      }
      return;
    }

    const requestSeq = ++requestSeqRef.current;
    if (mountedRef.current) {
      setStatus("REQUESTING");
      setErrorMessage(null);
    }

    try {
      const sentinel = await wakeLockApi.request("screen");
      if (!mountedRef.current || !activeDesiredRef.current || requestSeq !== requestSeqRef.current) {
        if (!sentinel.released) {
          await sentinel.release().catch(() => {});
        }
        return;
      }

      const handleSentinelRelease = () => {
        if (sentinelRef.current === sentinel) {
          sentinelRef.current = null;
          releaseListenerRef.current = null;
        }
        if (mountedRef.current) {
          setStatus((current) => (current === "DENIED" ? "DENIED" : "INACTIVE"));
        }
      };

      sentinelRef.current = sentinel;
      releaseListenerRef.current = handleSentinelRelease;
      if (typeof sentinel.addEventListener === "function") {
        sentinel.addEventListener("release", handleSentinelRelease);
      }

      setStatus("ACTIVE");
      setErrorMessage(null);
    } catch {
      if (!mountedRef.current || requestSeq !== requestSeqRef.current) {
        return;
      }
      setStatus("DENIED");
      setErrorMessage(
        "Trình duyệt hoặc thiết bị không cho phép giữ sáng màn hình tự động; bạn vẫn có thể nấu ăn bình thường.",
      );
    }
  }, []);

  useEffect(() => {
    mountedRef.current = true;
    return () => {
      mountedRef.current = false;
      activeDesiredRef.current = false;
      requestSeqRef.current += 1;
      void detachAndReleaseSentinel();
    };
  }, [detachAndReleaseSentinel]);

  useEffect(() => {
    const shouldHoldLock = active && isPreferredOn;
    activeDesiredRef.current = shouldHoldLock;

    const wakeLockApi = getWakeLockApi();
    if (!wakeLockApi) {
      return;
    }

    if (!shouldHoldLock) {
      requestSeqRef.current += 1;
      void detachAndReleaseSentinel().then(() => {
        if (mountedRef.current && !activeDesiredRef.current) {
          setStatus("INACTIVE");
          setErrorMessage(null);
        }
      });
      return;
    }

    if (typeof document === "undefined" || document.visibilityState === "visible") {
      Promise.resolve().then(() => {
        if (mountedRef.current && activeDesiredRef.current) {
          void acquireWakeLock();
        }
      });
    }

    const handleVisibilityChange = () => {
      if (
        typeof document !== "undefined" &&
        document.visibilityState === "visible" &&
        activeDesiredRef.current
      ) {
        void acquireWakeLock();
      }
    };

    if (typeof document !== "undefined") {
      document.addEventListener("visibilitychange", handleVisibilityChange);
    }
    return () => {
      if (typeof document !== "undefined") {
        document.removeEventListener("visibilitychange", handleVisibilityChange);
      }
    };
  }, [active, isPreferredOn, acquireWakeLock, detachAndReleaseSentinel]);

  const toggleWakeLock = useCallback(() => {
    if (!getWakeLockApi()) {
      return;
    }
    setIsPreferredOn((prev) => !prev);
  }, []);

  const effectiveStatus: ScreenWakeLockStatus = !isSupported
    ? "UNSUPPORTED"
    : status;

  return {
    isSupported,
    isPreferredOn,
    isActive: effectiveStatus === "ACTIVE",
    status: effectiveStatus,
    errorMessage,
    toggleWakeLock,
  };
}
