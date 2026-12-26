"use client";

import { useEffect, useRef, type ReactNode } from "react";
import { AuthProvider, useAuth } from "@/components/providers/AuthProvider";
import { QueryProvider } from "@/components/providers/QueryProvider";
import { ToastProvider, useToast } from "@/components/ui/toast";
import { installEarlyPopStateGuardSlot } from "@/lib/history-navigation-guard";

/**
 * Clears transient UI toasts whenever the authenticated user changes or logs out
 * so notifications from a previous account never leak across sessions.
 */
export function AuthSessionToastSync() {
  const { user } = useAuth();
  const { clearToasts } = useToast();
  const previousUserIdRef = useRef<string | null>(null);

  useEffect(() => installEarlyPopStateGuardSlot(), []);

  useEffect(() => {
    const currentUserId = user?.id ?? null;
    const previousUserId = previousUserIdRef.current;
    if (previousUserId !== null && previousUserId !== currentUserId) {
      clearToasts();
    }
    previousUserIdRef.current = currentUserId;
  }, [user?.id, clearToasts]);

  return null;
}

export function AppProviders({ children }: { children: ReactNode }) {
  return (
    <QueryProvider>
      <AuthProvider>
        <ToastProvider>
          <AuthSessionToastSync />
          {children}
        </ToastProvider>
      </AuthProvider>
    </QueryProvider>
  );
}
