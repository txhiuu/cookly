"use client";

import { useQueryClient } from "@tanstack/react-query";
import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useState,
  useSyncExternalStore,
  type ReactNode,
} from "react";
import {
  bootstrapSession,
  login as loginRequest,
  loginWithGoogle as loginWithGoogleRequest,
  logout as logoutRequest,
  logoutAll as logoutAllRequest,
  refresh as refreshRequest,
  register as registerRequest,
} from "@/features/auth/auth-service";
import { subscribeCrossTabAuthEvents } from "@/features/auth/refresh-manager";
import {
  clearSession,
  getServerSnapshot,
  getSnapshot,
  setHydrating,
  subscribe,
} from "@/features/auth/token-store";
import type {
  AuthSessionResult,
  BootstrapSessionResult,
  GoogleLoginPayload,
  LoginPayload,
  LogoutAllResult,
  LogoutResult,
  RegisterPayload,
  UserResponse,
} from "@/features/auth/types";
import type { ApiError } from "@/lib/errors";

export interface AuthContextValue {
  user: UserResponse | null;
  isAuthenticated: boolean;
  isHydrating: boolean;
  authError: ApiError | null;
  login: (payload: LoginPayload) => Promise<AuthSessionResult>;
  register: (payload: RegisterPayload) => Promise<AuthSessionResult>;
  loginWithGoogle: (payload: GoogleLoginPayload) => Promise<AuthSessionResult>;
  logout: () => Promise<LogoutResult>;
  logoutAll: () => Promise<LogoutAllResult>;
  refreshSession: () => Promise<AuthSessionResult>;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export interface AuthSessionBootstrapProps {
  onBootstrapResult?: (result: BootstrapSessionResult) => void;
}

/**
 * Triggers non-blocking client session recovery on mount via GET /auth/csrf + POST /auth/refresh
 * and synchronizes cross-tab SESSION_CHANGED / SESSION_CLEARED events without blocking public SSR output.
 */
export function AuthSessionBootstrap({
  onBootstrapResult,
}: AuthSessionBootstrapProps) {
  const queryClient = useQueryClient();

  useEffect(() => {
    let active = true;

    const handleExternalSessionChange = () => {
      // Clear stale tokens & previous user's personal queries immediately, then re-bootstrap from Backend.
      clearSession();
      queryClient.clear();
      setHydrating(true);
      onBootstrapResult?.({ isAuthenticated: false, user: null });

      void bootstrapSession(queryClient, { forceRestart: true }).then(
        (result) => {
          if (active) {
            onBootstrapResult?.(result);
          }
        },
      );
    };

    void bootstrapSession(queryClient).then((result) => {
      if (active) {
        onBootstrapResult?.(result);
      }
    });

    const unsubscribeEvents = subscribeCrossTabAuthEvents({
      onSessionCleared: () => {
        clearSession();
        setHydrating(false);
        queryClient.clear();
        if (active) {
          onBootstrapResult?.({ isAuthenticated: false, user: null });
        }
      },
      onSessionChanged: () => {
        handleExternalSessionChange();
      },
      onSessionRefreshed: (event) => {
        const currentUserId = getSnapshot().user?.id ?? null;
        if (event.userId && currentUserId && event.userId !== currentUserId) {
          handleExternalSessionChange();
        }
      },
    });

    return () => {
      active = false;
      unsubscribeEvents();
    };
  }, [queryClient, onBootstrapResult]);

  return null;
}

export function AuthProvider({ children }: { children: ReactNode }) {
  const queryClient = useQueryClient();
  const snapshot = useSyncExternalStore(
    subscribe,
    getSnapshot,
    getServerSnapshot,
  );
  const [authError, setAuthError] = useState<ApiError | null>(null);

  const handleBootstrapResult = useCallback(
    (result: BootstrapSessionResult) => {
      setAuthError(result.error ?? null);
    },
    [],
  );

  const login = useCallback(
    async (payload: LoginPayload): Promise<AuthSessionResult> => {
      setAuthError(null);
      return loginRequest(payload, queryClient);
    },
    [queryClient],
  );

  const register = useCallback(
    async (payload: RegisterPayload): Promise<AuthSessionResult> => {
      setAuthError(null);
      return registerRequest(payload, queryClient);
    },
    [queryClient],
  );

  const loginWithGoogle = useCallback(
    async (payload: GoogleLoginPayload): Promise<AuthSessionResult> => {
      setAuthError(null);
      return loginWithGoogleRequest(payload, queryClient);
    },
    [queryClient],
  );

  const logout = useCallback(async (): Promise<LogoutResult> => {
    const result = await logoutRequest(queryClient);
    setAuthError(result.error ?? null);
    return result;
  }, [queryClient]);

  const logoutAll = useCallback(async (): Promise<LogoutAllResult> => {
    const result = await logoutAllRequest(queryClient);
    setAuthError(result.error ?? null);
    return result;
  }, [queryClient]);

  const refreshSession = useCallback(async (): Promise<AuthSessionResult> => {
    setAuthError(null);
    return refreshRequest(queryClient);
  }, [queryClient]);

  const contextValue = useMemo<AuthContextValue>(
    () => ({
      user: snapshot.user,
      isAuthenticated: snapshot.isAuthenticated,
      isHydrating: snapshot.isHydrating,
      authError,
      login,
      register,
      loginWithGoogle,
      logout,
      logoutAll,
      refreshSession,
    }),
    [
      snapshot.user,
      snapshot.isAuthenticated,
      snapshot.isHydrating,
      authError,
      login,
      register,
      loginWithGoogle,
      logout,
      logoutAll,
      refreshSession,
    ],
  );

  return (
    <AuthContext.Provider value={contextValue}>
      <AuthSessionBootstrap onBootstrapResult={handleBootstrapResult} />
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) {
    throw new Error("useAuth must be used within an AuthProvider");
  }
  return ctx;
}

export function useOptionalAuth(): AuthContextValue | null {
  return useContext(AuthContext);
}
