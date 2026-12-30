import { afterEach, describe, expect, it } from "vitest";
import {
  fetchAdminDashboardSummary,
  mapAdminDashboardError,
  normalizeAdminDashboardSummary,
  sanitizeAdminQueueLimit,
} from "@/features/admin/admin-dashboard-api";
import {
  buildAxiosHttpError,
  buildAxiosResponse,
  installMockAdapters,
} from "@/test/mock-axios-transport";

describe("admin-dashboard-api", () => {
  let restoreAdapter: (() => void) | null = null;

  afterEach(() => {
    restoreAdapter?.();
    restoreAdapter = null;
  });

  it("sanitizes queueLimit strictly to allowlisted Backend bounds (5, 10, 20)", () => {
    expect(sanitizeAdminQueueLimit(5)).toBe(5);
    expect(sanitizeAdminQueueLimit(10)).toBe(10);
    expect(sanitizeAdminQueueLimit(20)).toBe(20);
    expect(sanitizeAdminQueueLimit(0)).toBe(5);
    expect(sanitizeAdminQueueLimit(21)).toBe(5);
    expect(sanitizeAdminQueueLimit("10")).toBe(5);
    expect(sanitizeAdminQueueLimit(Number.NaN)).toBe(5);
  });

  it("calls GET /admin/dashboard/summary with queueLimit and preserves missing fields as null instead of fabricating 0", async () => {
    const requestedUrls: Array<{ url?: string; params?: unknown }> = [];
    restoreAdapter = installMockAdapters((config) => {
      requestedUrls.push({ url: config.url, params: config.params });
      return buildAxiosResponse(config, 200, {
        success: true,
        timestamp: "2026-12-27T05:00:00Z",
        message: "ok",
        data: {
          recipes: {
            totalNonDeleted: 0,
            draft: 0,
            pendingReview: 0,
            published: 0,
            rejected: 0,
            archived: 0,
            softDeleted: 0,
            bySource: { manual: 0, imported: 0, userSubmission: 0 },
          },
          users: null,
          catalog: {
            totalCategories: 4,
            activeCategories: 3,
            inactiveCategories: 1,
          },
          media: undefined,
          pendingReviewQueue: [],
        },
      });
    });

    const summary = await fetchAdminDashboardSummary(20);
    expect(requestedUrls).toEqual([
      { url: "/admin/dashboard/summary", params: { queueLimit: 20 } },
    ]);
    expect(summary.recipes?.totalNonDeleted).toBe(0);
    expect(summary.users).toBeNull();
    expect(summary.catalog?.totalCategories).toBe(4);
    expect(summary.catalog?.totalIngredients).toBeNull();
    expect(summary.media).toBeNull();
    expect(summary.pendingReviewQueue).toEqual([]);
  });

  it("handles non-object dashboard payloads safely", () => {
    const normalized = normalizeAdminDashboardSummary(undefined);
    expect(normalized).toEqual({
      recipes: null,
      users: null,
      catalog: null,
      media: null,
      pendingReviewQueue: null,
    });
  });

  it("maps 401, 403, 429 (with Retry-After), 500, and network/timeout errors safely without leaking internals", () => {
    const dummyConfig = { headers: {} } as Parameters<typeof buildAxiosHttpError>[0];

    const forbidden = mapAdminDashboardError(
      buildAxiosHttpError(dummyConfig, 403, {
        status: 403,
        errorCode: "FORBIDDEN",
        message: "Access Denied stack com.cookly.Secret",
      }),
    );
    expect(forbidden.kind).toBe("FORBIDDEN");
    expect(forbidden.message).not.toContain("com.cookly.Secret");

    const unauthorized = mapAdminDashboardError(
      buildAxiosHttpError(dummyConfig, 401, {
        status: 401,
        errorCode: "UNAUTHORIZED",
        message: "Bad JWT",
      }),
    );
    expect(unauthorized.kind).toBe("UNAUTHORIZED");

    const rateLimited = mapAdminDashboardError(
      buildAxiosHttpError(
        dummyConfig,
        429,
        {
          status: 429,
          errorCode: "RATE_LIMIT_EXCEEDED",
          message: "Too many",
        },
        { "retry-after": "30" },
      ),
    );
    expect(rateLimited.kind).toBe("RATE_LIMITED");
    expect(rateLimited.retryAfterSeconds).toBe(30);
    expect(rateLimited.message).toContain("30 giây");

    const serverErr = mapAdminDashboardError(
      buildAxiosHttpError(dummyConfig, 500, {
        status: 500,
        errorCode: "INTERNAL_SERVER_ERROR",
        message: "NullPointerException at Dao.java:42",
      }),
    );
    expect(serverErr.kind).toBe("SERVER");
    expect(serverErr.message).not.toContain("Dao.java");

    const timeoutErr = mapAdminDashboardError({
      isAxiosError: true,
      code: "ECONNABORTED",
      message: "timeout of 10000ms exceeded",
    });
    expect(timeoutErr.kind).toBe("NETWORK");
  });
});
