"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useEffect, useRef, useSyncExternalStore } from "react";
import { useAuth } from "@/components/providers/AuthProvider";
import { ApiError, normalizeApiError } from "@/lib/errors";
import { queryKeys } from "@/lib/query-keys";
import {
  fetchNotifications,
  fetchUnreadNotificationCount,
  markAllNotificationsAsRead,
  markNotificationAsRead,
} from "./notifications-api";
import type {
  NotificationListResponse,
  NotificationsListQueryParams,
  NotificationResponse,
  UnreadNotificationCountResponse,
} from "./types";

/** Official Batch 05 Phase 5.4 Web polling interval (30s within approved 30–45s plan). */
export const NOTIFICATION_POLL_INTERVAL_MS = 30_000;
export const MAX_NOTIFICATION_BACKOFF_MS = 240_000;

export function calculateNotificationPollIntervalMs(
  error: unknown,
  failureCount: number,
): number | false {
  if (!error) {
    return NOTIFICATION_POLL_INTERVAL_MS;
  }
  const normalized = normalizeApiError(error);
  if (normalized.isAborted) {
    return false;
  }
  if (normalized.status === 401 || normalized.status === 403) {
    return false;
  }
  if (normalized.status === 429 || normalized.status >= 500) {
    if (
      typeof normalized.retryAfter === "number" &&
      Number.isFinite(normalized.retryAfter) &&
      normalized.retryAfter > 0
    ) {
      return Math.min(
        MAX_NOTIFICATION_BACKOFF_MS,
        Math.max(NOTIFICATION_POLL_INTERVAL_MS, normalized.retryAfter * 1_000),
      );
    }
    const power = Math.min(3, Math.max(1, failureCount));
    return Math.min(
      MAX_NOTIFICATION_BACKOFF_MS,
      NOTIFICATION_POLL_INTERVAL_MS * Math.pow(2, power),
    );
  }
  return NOTIFICATION_POLL_INTERVAL_MS;
}

function subscribeDocumentVisibility(onStoreChange: () => void): () => void {
  if (typeof document === "undefined") {
    return () => {};
  }
  document.addEventListener("visibilitychange", onStoreChange);
  return () => {
    document.removeEventListener("visibilitychange", onStoreChange);
  };
}

function getDocumentVisibilitySnapshot(): boolean {
  return typeof document === "undefined"
    ? true
    : document.visibilityState !== "hidden";
}

function getDocumentVisibilityServerSnapshot(): boolean {
  return true;
}

/**
 * Tracks whether the browser tab is currently visible so background tabs suspend notification polling.
 */
export function useDocumentVisible(): boolean {
  return useSyncExternalStore(
    subscribeDocumentVisibility,
    getDocumentVisibilitySnapshot,
    getDocumentVisibilityServerSnapshot,
  );
}

export function useUnreadNotificationsCountQuery(enabledOverride = true) {
  const { user, isAuthenticated, isHydrating } = useAuth();
  const userId = isAuthenticated && user?.id ? user.id : null;
  const isPageVisible = useDocumentVisible();
  const latestUserIdRef = useRef<string | null>(userId);

  useEffect(() => {
    latestUserIdRef.current = userId;
  }, [userId]);

  const queryEnabled = Boolean(
    enabledOverride && !isHydrating && isAuthenticated && userId,
  );

  const query = useQuery({
    queryKey: queryKeys.notifications.unreadCount(userId ?? "anonymous"),
    queryFn: async ({ signal }) => {
      const capturedUserId = userId;
      const result = await fetchUnreadNotificationCount({
        signal,
        expectedUserId: capturedUserId,
      });
      if (!capturedUserId || latestUserIdRef.current !== capturedUserId) {
        throw new ApiError({
          status: 0,
          errorCode: "REQUEST_ABORTED",
          message: "Phiên đăng nhập đã thay đổi tài khoản.",
          isAborted: true,
        });
      }
      return result;
    },
    enabled: queryEnabled,
    retry: false,
    staleTime: 10_000,
    refetchOnWindowFocus: (q) => {
      if (!queryEnabled || !isPageVisible) {
        return false;
      }
      const err = q.state.error ? normalizeApiError(q.state.error) : null;
      return !(err && (err.status === 429 || err.status === 401 || err.status === 403));
    },
    refetchInterval: (q) => {
      if (!queryEnabled || !isPageVisible) {
        return false;
      }
      if (q.state.status === "error" && q.state.error) {
        return calculateNotificationPollIntervalMs(
          q.state.error,
          q.state.errorUpdateCount,
        );
      }
      return NOTIFICATION_POLL_INTERVAL_MS;
    },
  });

  // Trigger an immediate refresh when returning to a visible tab if not in cooldown.
  const { refetch: refetchUnreadCount, error: unreadError } = query;
  const unreadErrorRef = useRef(unreadError);
  useEffect(() => {
    unreadErrorRef.current = unreadError;
  }, [unreadError]);

  const prevVisibleRef = useRef(isPageVisible);
  useEffect(() => {
    const wasVisible = prevVisibleRef.current;
    prevVisibleRef.current = isPageVisible;
    if (!wasVisible && isPageVisible && queryEnabled) {
      const err = unreadErrorRef.current
        ? normalizeApiError(unreadErrorRef.current)
        : null;
      if (!err || (err.status !== 429 && err.status !== 401 && err.status !== 403)) {
        void refetchUnreadCount();
      }
    }
  }, [isPageVisible, queryEnabled, refetchUnreadCount]);

  return query;
}

export function useNotificationsListQuery(
  params: NotificationsListQueryParams = {},
  enabledOverride = true,
) {
  const { user, isAuthenticated, isHydrating } = useAuth();
  const userId = isAuthenticated && user?.id ? user.id : null;
  const latestUserIdRef = useRef<string | null>(userId);

  useEffect(() => {
    latestUserIdRef.current = userId;
  }, [userId]);

  const queryEnabled = Boolean(
    enabledOverride && !isHydrating && isAuthenticated && userId,
  );

  return useQuery({
    queryKey: queryKeys.notifications.list(userId ?? "anonymous", params),
    queryFn: async ({ signal }) => {
      const capturedUserId = userId;
      const result = await fetchNotifications(params, {
        signal,
        expectedUserId: capturedUserId,
      });
      if (!capturedUserId || latestUserIdRef.current !== capturedUserId) {
        throw new ApiError({
          status: 0,
          errorCode: "REQUEST_ABORTED",
          message: "Phiên đăng nhập đã thay đổi tài khoản.",
          isAborted: true,
        });
      }
      return result;
    },
    enabled: queryEnabled,
    retry: false,
    staleTime: 10_000,
    refetchOnWindowFocus: false,
  });
}

export function useMarkNotificationReadMutation() {
  const queryClient = useQueryClient();
  const { user, isAuthenticated } = useAuth();
  const userId = isAuthenticated && user?.id ? user.id : null;
  const latestUserIdRef = useRef<string | null>(userId);

  useEffect(() => {
    latestUserIdRef.current = userId;
  }, [userId]);

  return useMutation({
    mutationFn: async (notificationId: string): Promise<{
      capturedUserId: string | null;
      item: NotificationResponse;
    }> => {
      const capturedUserId = userId;
      const item = await markNotificationAsRead(notificationId, capturedUserId);
      return { capturedUserId, item };
    },
    onSuccess: ({ capturedUserId, item }) => {
      if (!capturedUserId || latestUserIdRef.current !== capturedUserId) {
        return;
      }

      let decremented = false;
      queryClient.setQueriesData<NotificationListResponse>(
        { queryKey: queryKeys.notifications.all(capturedUserId) },
        (existing) => {
          if (!existing || !Array.isArray(existing.items)) {
            return existing;
          }
          const matched = existing.items.find((entry) => entry.id === item.id);
          if (matched && !matched.isRead && item.isRead) {
            decremented = true;
          }
          const nextItems = existing.items.map((entry) =>
            entry.id === item.id ? item : entry,
          );
          return {
            ...existing,
            unreadCount: decremented
              ? Math.max(0, existing.unreadCount - 1)
              : existing.unreadCount,
            items: nextItems,
          };
        },
      );

      queryClient.setQueryData<UnreadNotificationCountResponse>(
        queryKeys.notifications.unreadCount(capturedUserId),
        (prev) => {
          if (!prev) {
            return prev;
          }
          return {
            unreadCount: decremented
              ? Math.max(0, prev.unreadCount - 1)
              : prev.unreadCount,
          };
        },
      );

      void queryClient.invalidateQueries({
        queryKey: queryKeys.notifications.all(capturedUserId),
      });
    },
  });
}

export function useMarkAllNotificationsReadMutation() {
  const queryClient = useQueryClient();
  const { user, isAuthenticated } = useAuth();
  const userId = isAuthenticated && user?.id ? user.id : null;
  const latestUserIdRef = useRef<string | null>(userId);

  useEffect(() => {
    latestUserIdRef.current = userId;
  }, [userId]);

  return useMutation({
    mutationFn: async () => {
      const capturedUserId = userId;
      const res = await markAllNotificationsAsRead(capturedUserId);
      return { capturedUserId, res };
    },
    onSuccess: ({ capturedUserId, res }) => {
      if (!capturedUserId || latestUserIdRef.current !== capturedUserId) {
        return;
      }

      const nowIso = new Date().toISOString();
      queryClient.setQueriesData<NotificationListResponse>(
        { queryKey: queryKeys.notifications.all(capturedUserId) },
        (existing) => {
          if (!existing || !Array.isArray(existing.items)) {
            return existing;
          }
          return {
            ...existing,
            unreadCount: res.unreadCount,
            items: existing.items.map((entry) =>
              entry.isRead
                ? entry
                : { ...entry, isRead: true, readAt: entry.readAt ?? nowIso },
            ),
          };
        },
      );

      queryClient.setQueryData<UnreadNotificationCountResponse>(
        queryKeys.notifications.unreadCount(capturedUserId),
        { unreadCount: res.unreadCount },
      );

      void queryClient.invalidateQueries({
        queryKey: queryKeys.notifications.all(capturedUserId),
      });
    },
  });
}
