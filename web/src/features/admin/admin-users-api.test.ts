import { afterEach, describe, expect, it } from "vitest";
import {
  buildAdminUsersQueryString,
  fetchAdminUserById,
  fetchAdminUsers,
  mapAdminUserError,
  normalizeAdminUserResponse,
  replaceAdminUserRoles,
  updateAdminUserStatus,
} from "@/features/admin/admin-users-api";
import type { AdminUserResponse } from "@/features/admin/types";
import { BACKEND_ERROR_CODES } from "@/lib/errors";
import {
  buildAxiosHttpError,
  buildAxiosResponse,
  installMockAdapters,
} from "@/test/mock-axios-transport";

const SAMPLE_USER: AdminUserResponse = {
  id: "11111111-1111-1111-1111-111111111111",
  email: "chef.an@cookly.vn",
  username: "chef_an",
  fullName: "Nguyễn Văn An",
  avatarUrl: null,
  bio: "Đam mê món Việt",
  status: "ACTIVE",
  emailVerified: true,
  emailVerifiedAt: "2026-12-20T08:00:00Z",
  lastLoginAt: "2026-12-29T09:15:00Z",
  roles: ["USER"],
  createdAt: "2026-12-01T08:00:00Z",
  updatedAt: "2026-12-29T09:15:00Z",
  adminVersion: 3,
};

describe("admin-users-api", () => {
  let restoreAdapter: (() => void) | null = null;

  afterEach(() => {
    restoreAdapter?.();
    restoreAdapter = null;
  });

  it("serializes supported Admin User list query parameters and whitelisted sort", () => {
    const qs = buildAdminUsersQueryString({
      q: "  nguyen   an ",
      status: "LOCKED",
      role: "ADMIN",
      emailVerified: false,
      page: 2,
      size: 20,
      sort: "lastLoginAt,desc",
    });

    const params = new URLSearchParams(qs);
    expect(params.get("q")).toBe("nguyen an");
    expect(params.get("status")).toBe("LOCKED");
    expect(params.get("role")).toBe("ADMIN");
    expect(params.get("emailVerified")).toBe("false");
    expect(params.get("page")).toBe("2");
    expect(params.get("size")).toBe("20");
    expect(params.getAll("sort")).toEqual(["lastLoginAt,desc", "id,asc"]);

    const unsafeSortQs = buildAdminUsersQueryString({
      sort: "passwordHash,asc",
    });
    const unsafeParams = new URLSearchParams(unsafeSortQs);
    expect(unsafeParams.getAll("sort")).toEqual(["createdAt,desc", "id,asc"]);
  });

  it("normalizes UserResponse allowlist strictly and rejects missing adminVersion", () => {
    const dirtyServerPayload = {
      ...SAMPLE_USER,
      passwordHash: "$2a$10$secretHashShouldNeverStay",
      authVersion: 99,
      refreshToken: "raw-refresh-secret",
      tokenHash: "sha256-secret",
      deletedAt: null,
    } as unknown as AdminUserResponse;

    const normalized = normalizeAdminUserResponse(dirtyServerPayload);
    expect(normalized.adminVersion).toBe(3);
    expect(Object.keys(normalized)).not.toContain("passwordHash");
    expect(Object.keys(normalized)).not.toContain("authVersion");
    expect(Object.keys(normalized)).not.toContain("refreshToken");
    expect(Object.keys(normalized)).not.toContain("tokenHash");
    expect(Object.keys(normalized)).not.toContain("deletedAt");

    const missingVersionPayload = {
      ...SAMPLE_USER,
      adminVersion: undefined,
    } as unknown as AdminUserResponse;
    expect(() => normalizeAdminUserResponse(missingVersionPayload)).toThrow(
      /adminVersion/i,
    );
  });

  it("fetches Admin User list and detail using exact Backend paths and preserves adminVersion", async () => {
    restoreAdapter = installMockAdapters((config) => {
      if (config.method === "get" && config.url?.startsWith("/admin/users?")) {
        return buildAxiosResponse(config, 200, {
          success: true,
          message: "Users retrieved successfully",
          data: [SAMPLE_USER],
          meta: {
            page: 0,
            size: 10,
            totalElements: 1,
            totalPages: 1,
            hasNext: false,
          },
        });
      }
      if (config.method === "get" && config.url === `/admin/users/${SAMPLE_USER.id}`) {
        return buildAxiosResponse(config, 200, {
          success: true,
          message: "User retrieved successfully",
          data: SAMPLE_USER,
        });
      }
      throw new Error(`Unexpected request: ${config.method} ${config.url}`);
    });

    const list = await fetchAdminUsers({ q: "chef_an" });
    expect(list.items).toHaveLength(1);
    expect(list.items[0].adminVersion).toBe(3);

    const detail = await fetchAdminUserById(SAMPLE_USER.id);
    expect(detail.id).toBe(SAMPLE_USER.id);
    expect(detail.adminVersion).toBe(3);
  });

  it("sends exact expectedAdminVersion for PATCH /status and PUT /roles and rejects invalid client payloads", async () => {
    const calls: { method?: string; url?: string; data: unknown }[] = [];

    restoreAdapter = installMockAdapters((config) => {
      calls.push({
        method: config.method,
        url: config.url,
        data: JSON.parse(String(config.data ?? "{}")),
      });
      if (
        config.method === "patch" &&
        config.url === `/admin/users/${SAMPLE_USER.id}/status`
      ) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: { ...SAMPLE_USER, status: "LOCKED", adminVersion: 4 },
        });
      }
      if (
        config.method === "put" &&
        config.url === `/admin/users/${SAMPLE_USER.id}/roles`
      ) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: { ...SAMPLE_USER, roles: ["USER", "ADMIN"], adminVersion: 5 },
        });
      }
      throw new Error(`Unexpected request: ${config.method} ${config.url}`);
    });

    const locked = await updateAdminUserStatus(SAMPLE_USER.id, {
      status: "LOCKED",
      expectedAdminVersion: 3,
    });
    expect(locked.status).toBe("LOCKED");
    expect(locked.adminVersion).toBe(4);

    const promoted = await replaceAdminUserRoles(SAMPLE_USER.id, {
      roles: ["ADMIN", "USER"],
      expectedAdminVersion: 4,
    });
    expect(promoted.roles).toEqual(["USER", "ADMIN"]);
    expect(promoted.adminVersion).toBe(5);

    expect(calls[0]).toEqual({
      method: "patch",
      url: `/admin/users/${SAMPLE_USER.id}/status`,
      data: { status: "LOCKED", expectedAdminVersion: 3 },
    });
    expect(calls[1]).toEqual({
      method: "put",
      url: `/admin/users/${SAMPLE_USER.id}/roles`,
      data: { roles: ["USER", "ADMIN"], expectedAdminVersion: 4 },
    });

    // Reject missing or negative expectedAdminVersion locally without network call
    await expect(
      updateAdminUserStatus(SAMPLE_USER.id, {
        status: "DISABLED",
        expectedAdminVersion: -1,
      }),
    ).rejects.toThrow();
    await expect(
      replaceAdminUserRoles(SAMPLE_USER.id, {
        roles: [],
        expectedAdminVersion: 0,
      }),
    ).rejects.toThrow();
    expect(calls).toHaveLength(2);
  });

  it("maps 409 USER_VERSION_CONFLICT, 409 LAST_ACTIVE_ADMIN_REQUIRED, 422 SELF_ADMIN_ACTION_NOT_ALLOWED, validation, and 429 cleanly", () => {
    const dummyConfig = { headers: {} } as never;

    const versionConflict = mapAdminUserError(
      buildAxiosHttpError(dummyConfig, 409, {
        errorCode: BACKEND_ERROR_CODES.USER_VERSION_CONFLICT,
        message: "Stale adminVersion",
      }),
    );
    expect(versionConflict.kind).toBe("USER_VERSION_CONFLICT");
    expect(versionConflict.errorCode).toBe("USER_VERSION_CONFLICT");
    expect(versionConflict.title).toContain("409 USER_VERSION_CONFLICT");

    const lastAdmin = mapAdminUserError(
      buildAxiosHttpError(dummyConfig, 409, {
        errorCode: BACKEND_ERROR_CODES.LAST_ACTIVE_ADMIN_REQUIRED,
        message: "At least one active admin required",
      }),
    );
    expect(lastAdmin.kind).toBe("LAST_ACTIVE_ADMIN_REQUIRED");
    expect(lastAdmin.errorCode).toBe("LAST_ACTIVE_ADMIN_REQUIRED");

    const selfAction = mapAdminUserError(
      buildAxiosHttpError(dummyConfig, 422, {
        errorCode: BACKEND_ERROR_CODES.SELF_ADMIN_ACTION_NOT_ALLOWED,
        message: "Cannot lock self",
      }),
    );
    expect(selfAction.kind).toBe("SELF_ADMIN_ACTION_NOT_ALLOWED");
    expect(selfAction.status).toBe(422);

    const validation = mapAdminUserError(
      buildAxiosHttpError(dummyConfig, 400, {
        errorCode: BACKEND_ERROR_CODES.VALIDATION_ERROR,
        message: "Request validation failed",
        fieldErrors: [
          {
            field: "expectedAdminVersion",
            message: "Expected admin version must not be null",
          },
        ],
      }),
    );
    expect(validation.kind).toBe("VALIDATION");
    expect(validation.fieldErrors.expectedAdminVersion).toContain("must not be null");

    const rateLimit = mapAdminUserError(
      buildAxiosHttpError(
        dummyConfig,
        429,
        { errorCode: BACKEND_ERROR_CODES.RATE_LIMIT_EXCEEDED },
        { "retry-after": "30" },
      ),
    );
    expect(rateLimit.kind).toBe("RATE_LIMITED");
    expect(rateLimit.retryAfterSeconds).toBe(30);
  });
});
