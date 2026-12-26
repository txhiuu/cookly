import type { QueryClient } from "@tanstack/react-query";
import { apiClient } from "@/lib/api-client";
import { normalizeApiError } from "@/lib/errors";
import { queryKeys } from "@/lib/query-keys";
import type { ApiResponse } from "@/types/api";
import type { SessionChangeReason } from "./cross-tab-sync";
import { ensureCsrfToken, inferCsrfContextFromToken } from "./csrf-service";
import {
  emitCrossTabSessionChanged,
  emitCrossTabSessionCleared,
  refreshAccessToken,
} from "./refresh-manager";
import {
  clearSession,
  getCsrfContext,
  getCsrfToken,
  getSessionEpoch,
  getSnapshot,
  setAccessToken,
  setHydrating,
  setSession,
  setSessionUser,
} from "./token-store";
import type {
  AuthResponse,
  AuthSessionResult,
  BootstrapSessionResult,
  GoogleLoginPayload,
  LoginPayload,
  LogoutAllResponse,
  LogoutAllResult,
  LogoutResult,
  RegisterPayload,
  UserResponse,
} from "./types";

let bootstrapInFlight: Promise<BootstrapSessionResult> | null = null;
let bootstrapEpoch = -1;

async function ensurePreAuthCsrfReady(): Promise<void> {
  const current = getCsrfToken();
  const context = getCsrfContext();
  if (!current || context === "AUTH_SESSION") {
    await ensureCsrfToken({ forceRefresh: true });
  }
}

function commitAuthenticatedSession(
  authData: AuthResponse,
  queryClient?: QueryClient,
  options?: { broadcastChangeReason?: SessionChangeReason },
): AuthSessionResult {
  const previousUserId = getSnapshot().user?.id;
  if (previousUserId && previousUserId !== authData.user.id) {
    queryClient?.clear();
  }

  setSession({
    accessToken: authData.accessToken,
    user: authData.user,
    csrfToken: authData.csrfToken,
    csrfContext: "AUTH_SESSION",
  });

  queryClient?.setQueryData(queryKeys.auth.currentUser(), authData.user);

  if (options?.broadcastChangeReason) {
    const reason: SessionChangeReason =
      previousUserId && previousUserId !== authData.user.id
        ? "ACCOUNT_SWITCH"
        : options.broadcastChangeReason;
    emitCrossTabSessionChanged({
      reason,
      userId: authData.user.id,
    });
  }

  return {
    user: authData.user,
    emailVerificationRequired: authData.emailVerificationRequired,
    expiresIn: authData.expiresIn,
  };
}

export async function login(
  payload: LoginPayload,
  queryClient?: QueryClient,
): Promise<AuthSessionResult> {
  await ensurePreAuthCsrfReady();

  const response = await apiClient.post<ApiResponse<AuthResponse>>(
    "/auth/login",
    {
      email: payload.email,
      password: payload.password,
      devicePlatform: "WEB",
    },
  );
  return commitAuthenticatedSession(response.data.data, queryClient, {
    broadcastChangeReason: "LOGIN",
  });
}

export async function register(
  payload: RegisterPayload,
  queryClient?: QueryClient,
): Promise<AuthSessionResult> {
  await ensurePreAuthCsrfReady();

  const response = await apiClient.post<ApiResponse<AuthResponse>>(
    "/auth/register",
    {
      email: payload.email,
      username: payload.username,
      password: payload.password,
      fullName: payload.fullName,
      devicePlatform: "WEB",
    },
  );
  return commitAuthenticatedSession(response.data.data, queryClient, {
    broadcastChangeReason: "REGISTER",
  });
}

export async function loginWithGoogle(
  payload: GoogleLoginPayload,
  queryClient?: QueryClient,
): Promise<AuthSessionResult> {
  await ensurePreAuthCsrfReady();

  const response = await apiClient.post<ApiResponse<AuthResponse>>(
    "/auth/oauth/google",
    {
      idToken: payload.idToken,
      devicePlatform: "WEB",
    },
  );
  return commitAuthenticatedSession(response.data.data, queryClient, {
    broadcastChangeReason: "GOOGLE_OAUTH",
  });
}

export async function refresh(
  queryClient?: QueryClient,
): Promise<AuthSessionResult> {
  const authData = await refreshAccessToken();
  return commitAuthenticatedSession(authData, queryClient);
}

export async function fetchCurrentUser(
  signal?: AbortSignal,
): Promise<UserResponse> {
  const response = await apiClient.get<ApiResponse<UserResponse>>("/auth/me", {
    signal,
  });
  const profile = response.data.data;
  if (getSnapshot().isAuthenticated) {
    setSessionUser(profile);
  }
  return profile;
}

export async function logout(
  queryClient?: QueryClient,
): Promise<LogoutResult> {
  let serverRevoked = false;
  let logoutError;

  try {
    await apiClient.post<ApiResponse<void>>("/auth/logout", {});
    serverRevoked = true;
  } catch (error) {
    logoutError = normalizeApiError(error);
  } finally {
    clearSession();
    queryClient?.clear();
    emitCrossTabSessionCleared("LOGOUT");
  }

  return serverRevoked
    ? { serverRevoked: true }
    : { serverRevoked: false, error: logoutError };
}

export async function logoutAll(
  queryClient?: QueryClient,
): Promise<LogoutAllResult> {
  let serverRevoked = false;
  let revokedSessions: number | undefined;
  let logoutError;

  try {
    const response =
      await apiClient.post<ApiResponse<LogoutAllResponse>>(
        "/auth/logout-all",
        {},
      );
    serverRevoked = true;
    revokedSessions = response.data?.data?.revokedSessions;
  } catch (error) {
    logoutError = normalizeApiError(error);
  } finally {
    clearSession();
    queryClient?.clear();
    emitCrossTabSessionCleared("LOGOUT_ALL");
  }

  return serverRevoked
    ? { serverRevoked: true, revokedSessions }
    : { serverRevoked: false, error: logoutError };
}

export async function bootstrapSession(
  queryClient?: QueryClient,
  options?: { forceRestart?: boolean },
): Promise<BootstrapSessionResult> {
  const currentEpoch = getSessionEpoch();
  if (
    !options?.forceRestart &&
    bootstrapInFlight &&
    bootstrapEpoch === currentEpoch
  ) {
    return bootstrapInFlight;
  }

  bootstrapEpoch = currentEpoch;
  const runEpoch = currentEpoch;

  let currentRun: Promise<BootstrapSessionResult> | null = null;

  currentRun = (async (): Promise<BootstrapSessionResult> => {
    setHydrating(true);
    try {
      const csrf = await ensureCsrfToken({
        forceRefresh: true,
        forceRestart: options?.forceRestart,
      });
      if (runEpoch !== getSessionEpoch()) {
        return { isAuthenticated: false, user: null };
      }

      const inferredContext = inferCsrfContextFromToken(csrf.token);

      if (inferredContext === "PRE_AUTH") {
        // Anonymous guest without an active HttpOnly refresh cookie; keep PRE_AUTH CSRF token ready.
        setAccessToken(null);
        setSessionUser(null);
        return { isAuthenticated: false, user: null };
      }

      const authData = await refreshAccessToken();
      if (runEpoch !== getSessionEpoch()) {
        return { isAuthenticated: false, user: null };
      }

      // Refresh response contains the authoritative UserResponse from PostgreSQL; commit locally
      // without re-broadcasting SESSION_CHANGED so tabs never enter a broadcast feedback loop.
      const session = commitAuthenticatedSession(authData, queryClient);
      return { isAuthenticated: true, user: session.user };
    } catch (error) {
      const apiError = normalizeApiError(error);
      if (runEpoch === getSessionEpoch()) {
        clearSession();
        queryClient?.clear();
      } else if (
        bootstrapInFlight === currentRun &&
        !getSnapshot().isAuthenticated
      ) {
        // Terminal refresh failures clear tokens & bump epoch inside refresh-manager;
        // ensure stale cached queries are cleared when this run is still active.
        queryClient?.clear();
      }
      return {
        isAuthenticated: false,
        user: null,
        error: apiError,
      };
    } finally {
      const stillActiveRun = bootstrapInFlight === currentRun;
      if (stillActiveRun) {
        bootstrapInFlight = null;
        setHydrating(false);
      }
    }
  })();

  bootstrapInFlight = currentRun;
  return currentRun;
}

export function resetAuthServiceForTesting(): void {
  bootstrapInFlight = null;
  bootstrapEpoch = -1;
}
