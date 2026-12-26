import { QueryClient } from "@tanstack/react-query";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { apiClient } from "@/lib/api-client";
import {
  buildAxiosHttpError,
  buildAxiosResponse,
  installMockAdapters,
} from "@/test/mock-axios-transport";
import {
  bootstrapSession,
  login,
  resetAuthServiceForTesting,
} from "./auth-service";
import { ensureCsrfToken, resetCsrfManagerForTesting } from "./csrf-service";
import { resetRefreshManagerForTesting } from "./refresh-manager";
import {
  getAccessToken,
  getCsrfContext,
  getCsrfToken,
  resetAuthStoreForTesting,
  setSession,
} from "./token-store";
import type { UserResponse } from "./types";

const MOCK_USER: UserResponse = {
  id: "22222222-2222-2222-2222-222222222222",
  email: "web@cookly.vn",
  username: "web_user",
  fullName: "Web User",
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

describe("CSRF lifecycle & Axios request/response interceptors", () => {
  let restoreAdapter: (() => void) | null = null;

  beforeEach(() => {
    resetAuthStoreForTesting();
    resetCsrfManagerForTesting();
    resetRefreshManagerForTesting();
    resetAuthServiceForTesting();
  });

  afterEach(() => {
    restoreAdapter?.();
    restoreAdapter = null;
  });

  it("bootstraps PRE_AUTH CSRF once for concurrent calls and updates to AUTH_SESSION on login", async () => {
    let csrfCalls = 0;
    const seenHeaders: Array<Record<string, unknown>> = [];

    restoreAdapter = installMockAdapters((config) => {
      seenHeaders.push({
        url: config.url,
        platform: config.headers["X-Client-Platform"],
        csrf: config.headers["X-CSRF-TOKEN"],
        auth: config.headers["Authorization"],
        withCredentials: config.withCredentials,
      });

      if (config.url === "/auth/csrf") {
        csrfCalls += 1;
        return buildAxiosResponse(config, 200, {
          success: true,
          timestamp: "2026-12-25T15:00:00Z",
          message: "CSRF token issued",
          data: {
            token: "v1.pre.1700.1800.nonce.sig",
            headerName: "X-CSRF-TOKEN",
          },
        });
      }

      if (config.url === "/auth/login") {
        return buildAxiosResponse(config, 200, {
          success: true,
          timestamp: "2026-12-25T15:00:01Z",
          message: "Logged in",
          data: {
            accessToken: "jwt-access-login",
            tokenType: "Bearer",
            expiresIn: 900,
            refreshToken: null,
            csrfToken: "v1.auth.1700.1800.nonce2.sig2",
            user: MOCK_USER,
            emailVerificationRequired: false,
          },
        });
      }

      throw new Error(`Unexpected call: ${config.url}`);
    });

    // Single-flight concurrent PRE_AUTH CSRF calls.
    const [c1, c2] = await Promise.all([
      ensureCsrfToken({ forceRefresh: true }),
      ensureCsrfToken({ forceRefresh: true }),
    ]);
    expect(csrfCalls).toBe(1);
    expect(c1.token).toBe("v1.pre.1700.1800.nonce.sig");
    expect(c2.token).toBe("v1.pre.1700.1800.nonce.sig");
    expect(getCsrfContext()).toBe("PRE_AUTH");

    const session = await login({
      email: "web@cookly.vn",
      password: "Password!123",
    });

    expect(session.user.email).toBe("web@cookly.vn");
    expect(getAccessToken()).toBe("jwt-access-login");
    expect(getCsrfToken()).toBe("v1.auth.1700.1800.nonce2.sig2");
    expect(getCsrfContext()).toBe("AUTH_SESSION");

    const loginCall = seenHeaders.find((h) => h.url === "/auth/login");
    expect(loginCall).toMatchObject({
      platform: "WEB",
      csrf: "v1.pre.1700.1800.nonce.sig",
      auth: undefined,
      withCredentials: true,
    });
  });

  it("restores session on reload keeping CSRF token when refresh response sets csrfToken=null", async () => {
    const queryClient = new QueryClient();
    const refreshHeaders: Array<string | undefined> = [];

    restoreAdapter = installMockAdapters((config) => {
      if (config.url === "/auth/csrf") {
        return buildAxiosResponse(config, 200, {
          success: true,
          timestamp: "2026-12-25T15:00:00Z",
          message: "OK",
          data: {
            token: "v1.auth.reloaded.csrf.nonce.sig",
            headerName: "X-CSRF-TOKEN",
          },
        });
      }

      if (config.url === "/auth/refresh") {
        refreshHeaders.push(config.headers["X-CSRF-TOKEN"] as string | undefined);
        return buildAxiosResponse(config, 200, {
          success: true,
          timestamp: "2026-12-25T15:00:01Z",
          message: "Refreshed",
          data: {
            accessToken: "jwt-reloaded-access",
            tokenType: "Bearer",
            expiresIn: 900,
            refreshToken: null,
            csrfToken: null,
            user: MOCK_USER,
            emailVerificationRequired: false,
          },
        });
      }

      throw new Error(`Unexpected URL: ${config.url}`);
    });

    const result = await bootstrapSession(queryClient);
    expect(result.isAuthenticated).toBe(true);
    expect(result.user?.id).toBe(MOCK_USER.id);
    expect(refreshHeaders).toEqual(["v1.auth.reloaded.csrf.nonce.sig"]);
    // Kept CSRF token obtained from /auth/csrf despite refresh returning csrfToken=null.
    expect(getCsrfToken()).toBe("v1.auth.reloaded.csrf.nonce.sig");
    expect(getAccessToken()).toBe("jwt-reloaded-access");
  });

  it("sets Web headers, prepares FormData for multipart boundary, preserves manual Authorization, and retries once on CSRF_TOKEN_INVALID", async () => {
    setSession({
      accessToken: "jwt-123",
      user: MOCK_USER,
      csrfToken: "stale-csrf",
      csrfContext: "AUTH_SESSION",
    });

    const seenRequests: Array<{
      url?: string;
      auth?: unknown;
      platform?: unknown;
      contentType?: unknown;
      csrf?: unknown;
      isFormData?: boolean;
    }> = [];
    let logoutAttempts = 0;

    restoreAdapter = installMockAdapters((config) => {
      seenRequests.push({
        url: config.url,
        auth: config.headers["Authorization"],
        platform: config.headers["X-Client-Platform"],
        contentType: config.headers.get("Content-Type"),
        csrf: config.headers["X-CSRF-TOKEN"],
        isFormData: typeof FormData !== "undefined" && config.data instanceof FormData,
      });

      if (config.url === "/media/images") {
        return buildAxiosResponse(config, 201, { success: true, data: {} });
      }
      if (config.url === "/recipes/custom") {
        return buildAxiosResponse(config, 200, { success: true, data: {} });
      }
      if (config.url === "/auth/csrf") {
        return buildAxiosResponse(config, 200, {
          success: true,
          timestamp: "2026-12-25T15:00:00Z",
          message: "OK",
          data: {
            token: "v1.auth.fresh.csrf.nonce.sig",
            headerName: "X-CSRF-TOKEN",
          },
        });
      }
      if (config.url === "/auth/logout") {
        logoutAttempts += 1;
        if (logoutAttempts === 1) {
          throw buildAxiosHttpError(config, 403, {
            status: 403,
            errorCode: "CSRF_TOKEN_INVALID",
            message: "Invalid CSRF token",
          });
        }
        return buildAxiosResponse(config, 200, {
          success: true,
          message: "Logged out",
        });
      }
      throw new Error(`Unexpected: ${config.url}`);
    });

    const formData = new FormData();
    formData.append("scope", "RECIPE_IMAGE");
    await apiClient.post("/media/images", formData, {
      headers: { "Content-Type": "application/json" },
    });

    const mediaReq = seenRequests[0];
    expect(mediaReq.platform).toBe("WEB");
    expect(mediaReq.auth).toBe("Bearer jwt-123");
    expect(mediaReq.isFormData).toBe(true);
    expect(mediaReq.contentType).toBe("multipart/form-data");
    expect(mediaReq.csrf).toBeUndefined();

    // Respects explicit caller Authorization override.
    await apiClient.get("/recipes/custom", {
      headers: { Authorization: "Bearer custom-override" },
    });
    expect(seenRequests[1].auth).toBe("Bearer custom-override");

    // Re-bootstraps CSRF once on 403 CSRF_TOKEN_INVALID and retries once cleanly.
    const logoutResp = await apiClient.post("/auth/logout", {});
    expect(logoutResp.status).toBe(200);
    expect(logoutAttempts).toBe(2);
    expect(seenRequests.at(-1)?.csrf).toBe("v1.auth.fresh.csrf.nonce.sig");
  });

  it("does not clear session on generic 403 FORBIDDEN error", async () => {
    setSession({
      accessToken: "jwt-user",
      user: MOCK_USER,
      csrfToken: "v1.auth.x",
      csrfContext: "AUTH_SESSION",
    });

    restoreAdapter = installMockAdapters((config) => {
      throw buildAxiosHttpError(config, 403, {
        status: 403,
        errorCode: "FORBIDDEN",
        message: "Admin permission required",
      });
    });

    await expect(apiClient.get("/admin/recipes")).rejects.toMatchObject({
      status: 403,
      errorCode: "FORBIDDEN",
    });
    expect(getAccessToken()).toBe("jwt-user");
  });
});
