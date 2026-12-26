import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  clearSession,
  getAccessToken,
  getCsrfContext,
  getCsrfHeaderName,
  getCsrfToken,
  getServerSnapshot,
  getSnapshot,
  resetAuthStoreForTesting,
  setAccessToken,
  setCsrfToken,
  setHydrating,
  setSession,
  subscribe,
} from "./token-store";
import type { UserResponse } from "./types";

const SAMPLE_USER: UserResponse = {
  id: "11111111-1111-1111-1111-111111111111",
  email: "chef@cookly.vn",
  username: "chef_cookly",
  fullName: "Đầu Bếp Cookly",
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

describe("In-memory auth token store", () => {
  beforeEach(() => {
    resetAuthStoreForTesting();
    window.localStorage.clear();
    window.sessionStorage.clear();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it("starts cleanly in hydrating guest state without storage entries", () => {
    expect(getAccessToken()).toBeNull();
    expect(getCsrfToken()).toBeNull();
    expect(getCsrfContext()).toBeNull();
    expect(getCsrfHeaderName()).toBe("X-CSRF-TOKEN");
    expect(getSnapshot()).toEqual({
      user: null,
      isAuthenticated: false,
      isHydrating: true,
    });
    expect(window.localStorage.length).toBe(0);
    expect(window.sessionStorage.length).toBe(0);
  });

  it("stores tokens strictly in memory and notifies subscribers on state transitions", () => {
    const listener = vi.fn();
    const unsubscribe = subscribe(listener);

    setCsrfToken("v1.pre.token", "X-CSRF-TOKEN", "PRE_AUTH");
    expect(getCsrfToken()).toBe("v1.pre.token");
    expect(getCsrfContext()).toBe("PRE_AUTH");

    setSession({
      accessToken: "jwt-access-123",
      user: SAMPLE_USER,
      csrfToken: "v1.auth.token",
      csrfContext: "AUTH_SESSION",
    });

    expect(getAccessToken()).toBe("jwt-access-123");
    expect(getCsrfToken()).toBe("v1.auth.token");
    expect(getCsrfContext()).toBe("AUTH_SESSION");
    expect(getSnapshot()).toEqual({
      user: SAMPLE_USER,
      isAuthenticated: true,
      isHydrating: true,
    });
    expect(listener).toHaveBeenCalledTimes(1);

    // Refresh response with csrfToken=null must preserve current AUTH_SESSION CSRF token.
    setSession({
      accessToken: "jwt-access-456",
      user: SAMPLE_USER,
      csrfToken: null,
      csrfContext: "AUTH_SESSION",
    });
    expect(getAccessToken()).toBe("jwt-access-456");
    expect(getCsrfToken()).toBe("v1.auth.token");

    setHydrating(false);
    expect(getSnapshot().isHydrating).toBe(false);

    // Never writes tokens to browser storage or document.cookie.
    expect(window.localStorage.length).toBe(0);
    expect(window.sessionStorage.length).toBe(0);
    expect(document.cookie).toBe("");

    clearSession();
    expect(getAccessToken()).toBeNull();
    expect(getCsrfToken()).toBeNull();
    expect(getSnapshot()).toEqual({
      user: null,
      isAuthenticated: false,
      isHydrating: false,
    });

    unsubscribe();
  });

  it("guards against server-side token mutations or SSR leakage", () => {
    setAccessToken("browser-only-jwt");
    vi.stubGlobal("window", undefined);

    expect(getAccessToken()).toBeNull();
    expect(getCsrfToken()).toBeNull();
    expect(getServerSnapshot()).toEqual({
      user: null,
      isAuthenticated: false,
      isHydrating: true,
    });
    expect(() => setAccessToken("leaked")).toThrow(/browser runtime/i);
    expect(() => setCsrfToken("leaked")).toThrow(/browser runtime/i);
  });
});
