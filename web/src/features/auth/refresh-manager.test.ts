import { QueryClient } from "@tanstack/react-query";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { apiClient } from "@/lib/api-client";
import { ApiError } from "@/lib/errors";
import { queryKeys } from "@/lib/query-keys";
import {
  buildAxiosHttpError,
  buildAxiosNetworkError,
  buildAxiosResponse,
  installMockAdapters,
} from "@/test/mock-axios-transport";
import { logout, logoutAll, resetAuthServiceForTesting } from "./auth-service";
import { resetCsrfManagerForTesting } from "./csrf-service";
import {
  refreshAccessToken,
  resetRefreshManagerForTesting,
  setRefreshConflictRetryDelayForTesting,
} from "./refresh-manager";
import {
  getAccessToken,
  getCsrfToken,
  getSnapshot,
  resetAuthStoreForTesting,
  setSession,
} from "./token-store";
import type { UserResponse } from "./types";

const MOCK_USER: UserResponse = {
  id: "33333333-3333-3333-3333-333333333333",
  email: "cook@cookly.vn",
  username: "cook_pro",
  fullName: "Cook Pro",
  avatarUrl: null,
  bio: null,
  status: "ACTIVE",
  emailVerified: true,
  emailVerifiedAt: "2026-12-25T10:00:00Z",
  lastLoginAt: "2026-12-25T12:00:00Z",
  roles: ["USER"],
  createdAt: "2026-12-20T10:00:00Z",
  updatedAt: "2026-12-25T12:00:00Z",
};

describe("Single-flight refresh, 409 conflict handling & logout", () => {
  let restoreAdapter: (() => void) | null = null;

  beforeEach(() => {
    resetAuthStoreForTesting();
    resetCsrfManagerForTesting();
    resetRefreshManagerForTesting();
    resetAuthServiceForTesting();
    setRefreshConflictRetryDelayForTesting(5);
  });

  afterEach(() => {
    restoreAdapter?.();
    restoreAdapter = null;
  });

  it("coalesces N concurrent 401 responses into a single refresh request, retries originals once, and resets mutex afterward", async () => {
    setSession({
      accessToken: "expired-jwt-1",
      user: MOCK_USER,
      csrfToken: "v1.auth.csrf1",
      csrfContext: "AUTH_SESSION",
    });

    let refreshCount = 0;
    let currentValidToken = "fresh-jwt-2";

    restoreAdapter = installMockAdapters(async (config) => {
      if (config.url === "/auth/refresh") {
        refreshCount += 1;
        await new Promise((r) => setTimeout(r, 10));
        return buildAxiosResponse(config, 200, {
          success: true,
          timestamp: "2026-12-25T15:00:00Z",
          message: "OK",
          data: {
            accessToken: currentValidToken,
            tokenType: "Bearer",
            expiresIn: 900,
            refreshToken: null,
            csrfToken: null,
            user: MOCK_USER,
            emailVerificationRequired: false,
          },
        });
      }

      const authHeader = config.headers["Authorization"];
      if (authHeader !== `Bearer ${currentValidToken}`) {
        throw buildAxiosHttpError(config, 401, {
          status: 401,
          errorCode: "INVALID_ACCESS_TOKEN",
          message: "Expired",
        });
      }

      return buildAxiosResponse(config, 200, {
        success: true,
        data: { endpoint: config.url },
      });
    });

    const responses = await Promise.all([
      apiClient.get("/recipes/one"),
      apiClient.get("/recipes/two"),
      apiClient.get("/recipes/three"),
      apiClient.get("/recipes/four"),
    ]);

    expect(refreshCount).toBe(1);
    expect(responses.map((r) => r.data.data.endpoint)).toEqual([
      "/recipes/one",
      "/recipes/two",
      "/recipes/three",
      "/recipes/four",
    ]);

    // After refreshPromise resolves and resets, a subsequent 401 runs a fresh refresh.
    currentValidToken = "fresh-jwt-3";
    const secondCycle = await apiClient.get("/recipes/five");
    expect(refreshCount).toBe(2);
    expect(secondCycle.data.data.endpoint).toBe("/recipes/five");
    expect(getAccessToken()).toBe("fresh-jwt-3");
  });

  it("caps original request retry to 1 attempt and prevents refresh recursion on refresh 401", async () => {
    setSession({
      accessToken: "expired-jwt",
      user: MOCK_USER,
      csrfToken: "v1.auth.csrf",
      csrfContext: "AUTH_SESSION",
    });

    let resourceAttempts = 0;
    let refreshAttempts = 0;

    restoreAdapter = installMockAdapters((config) => {
      if (config.url === "/auth/refresh") {
        refreshAttempts += 1;
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            accessToken: "still-rejected-jwt",
            tokenType: "Bearer",
            expiresIn: 900,
            refreshToken: null,
            csrfToken: null,
            user: MOCK_USER,
            emailVerificationRequired: false,
          },
        });
      }
      resourceAttempts += 1;
      throw buildAxiosHttpError(config, 401, {
        status: 401,
        errorCode: "INVALID_ACCESS_TOKEN",
        message: "Still invalid",
      });
    });

    await expect(apiClient.get("/recipes/protected")).rejects.toMatchObject({
      status: 401,
      errorCode: "INVALID_ACCESS_TOKEN",
    });
    expect(refreshAttempts).toBe(1);
    expect(resourceAttempts).toBe(2);

    // Refresh endpoint itself returning 401 REFRESH_TOKEN_REUSED must clear session without looping.
    let reusedRefreshCalls = 0;
    restoreAdapter();
    restoreAdapter = installMockAdapters((config) => {
      reusedRefreshCalls += 1;
      throw buildAxiosHttpError(config, 401, {
        status: 401,
        errorCode: "REFRESH_TOKEN_REUSED",
        message: "Refresh token reuse detected; session family revoked",
      });
    });

    await expect(refreshAccessToken()).rejects.toMatchObject({
      status: 401,
      errorCode: "REFRESH_TOKEN_REUSED",
    });
    expect(reusedRefreshCalls).toBe(1);
    expect(getAccessToken()).toBeNull();
    expect(getSnapshot().isAuthenticated).toBe(false);
  });

  it("handles 409 REFRESH_CONCURRENT_CONFLICT with bounded 1 retry before succeeding or failing cleanly", async () => {
    setSession({
      accessToken: "old-jwt",
      user: MOCK_USER,
      csrfToken: "v1.auth.csrf",
      csrfContext: "AUTH_SESSION",
    });

    let conflictCalls = 0;
    restoreAdapter = installMockAdapters((config) => {
      if (config.url === "/auth/refresh") {
        conflictCalls += 1;
        if (conflictCalls === 1) {
          throw buildAxiosHttpError(config, 409, {
            status: 409,
            errorCode: "REFRESH_CONCURRENT_CONFLICT",
            message: "Concurrently rotated",
          });
        }
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            accessToken: "recovered-after-409",
            tokenType: "Bearer",
            expiresIn: 900,
            refreshToken: null,
            csrfToken: null,
            user: MOCK_USER,
            emailVerificationRequired: false,
          },
        });
      }
      throw new Error("Unexpected URL");
    });

    const recovered = await refreshAccessToken({ retryDelayMs: 1 });
    expect(conflictCalls).toBe(2);
    expect(recovered.accessToken).toBe("recovered-after-409");
    expect(getAccessToken()).toBe("recovered-after-409");

    // Persistent 409 must cap at 1 retry and never loop infinitely.
    let persistentCalls = 0;
    restoreAdapter();
    restoreAdapter = installMockAdapters((config) => {
      persistentCalls += 1;
      throw buildAxiosHttpError(config, 409, {
        status: 409,
        errorCode: "REFRESH_CONCURRENT_CONFLICT",
        message: "Still conflicting",
      });
    });

    await expect(refreshAccessToken({ retryDelayMs: 1 })).rejects.toMatchObject({
      status: 409,
      errorCode: "REFRESH_CONCURRENT_CONFLICT",
    });
    expect(persistentCalls).toBe(2);
  });

  it("clears in-memory session & query cache on logout and reports honest serverRevoked=false on network error", async () => {
    const queryClient = new QueryClient();
    queryClient.setQueryData(queryKeys.auth.currentUser(), MOCK_USER);
    queryClient.setQueryData(queryKeys.recipes.detail("my-draft"), { title: "Secret draft" });

    setSession({
      accessToken: "active-jwt",
      user: MOCK_USER,
      csrfToken: "v1.auth.csrf",
      csrfContext: "AUTH_SESSION",
    });

    restoreAdapter = installMockAdapters((config) => {
      if (config.url === "/auth/logout") {
        throw buildAxiosNetworkError(config);
      }
      throw new Error(`Unexpected: ${config.url}`);
    });

    const failedLogout = await logout(queryClient);
    expect(failedLogout.serverRevoked).toBe(false);
    expect(failedLogout.error).toBeInstanceOf(ApiError);
    expect(failedLogout.error?.errorCode).toBe("NETWORK_ERROR");
    expect(getAccessToken()).toBeNull();
    expect(getCsrfToken()).toBeNull();
    expect(getSnapshot().isAuthenticated).toBe(false);
    expect(queryClient.getQueryData(queryKeys.auth.currentUser())).toBeUndefined();
    expect(queryClient.getQueryData(queryKeys.recipes.detail("my-draft"))).toBeUndefined();

    // Verify logoutAll matches Backend LogoutAllResponse.revokedSessions cleanly.
    setSession({
      accessToken: "active-jwt-2",
      user: MOCK_USER,
      csrfToken: "v1.auth.csrf2",
      csrfContext: "AUTH_SESSION",
    });
    restoreAdapter();
    restoreAdapter = installMockAdapters((config) => {
      expect(config.url).toBe("/auth/logout-all");
      return buildAxiosResponse(config, 200, {
        success: true,
        message: "Logged out from all devices",
        data: { revokedSessions: 3 },
      });
    });

    const allRes = await logoutAll(queryClient);
    expect(allRes).toEqual({ serverRevoked: true, revokedSessions: 3 });
    expect(getAccessToken()).toBeNull();
  });
});
